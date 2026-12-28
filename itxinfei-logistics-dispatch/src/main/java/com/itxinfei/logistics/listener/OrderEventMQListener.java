package com.itxinfei.logistics.listener;

import tools.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.event.OrderConfirmedEvent;
import com.itxinfei.logistics.event.OrderDeliveredEvent;
import com.itxinfei.logistics.event.OrderPickupArrivedEvent;
import com.itxinfei.logistics.event.PickupCompletedEvent;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.config.rabbitmq.RabbitMQConfig;
import com.itxinfei.logistics.service.MessageTemplateService;
import com.itxinfei.logistics.service.SmsNotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 订单领域事件MQ监听器
 *
 * 监听RabbitMQ中的订单相关事件
 * 异步处理事件，实现业务解耦
 *
 * 监听的事件队列:
 * 1. QUEUE_ORDER_CONFIRMED - 订单确认事件
 * 2. QUEUE_PICKUP_COMPLETED - 揽收完成事件
 * 3. QUEUE_ORDER_DELIVERED - 订单交付事件
 * 4. QUEUE_ORDER_PICKUP_ARRIVED - 到自提点事件（A-6 /《108》§3.1）
 *
 * <p><b>多租户</b>：MQ 消费线程没有请求头，事件体 tenantId 由发布端自动补齐；
 * 监听器入口建立 {@link TenantContextHolder} 系统态上下文，线程内 Feign 调用
 * （orderFeign/transportOrderFeign）经 RequestHeaderInterceptor 透传 tenantId 头，
 * 下游多租户插件才能命中数据（D4：此前恒回落租户0，三端短信永不发送）。
 * finally 清理防线程复用串租户。</p>
 *
 * @author itxinfei
 * @since 2026-07-01
 */
@Slf4j
@Component
public class OrderEventMQListener {

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private OrderFeign orderFeign;

    @Autowired
    private TransportOrderFeign transportOrderFeign;

    @Autowired
    private SmsNotificationService smsNotificationService;

    @Autowired
    private MessageTemplateService messageTemplateService;

    /** 站内信投递（《79》卡 C / MSG-02）：失败只降级告警，不阻断事件处理 */
    @Autowired
    private NotifyFeign notifyFeign;

    /** 组织反查（A-6 /《108》§3.1：到件通知需带自提点名） */
    @Autowired
    private com.itxinfei.logistics.feign.OrgFeign orgFeign;

    /** 短信去重（B-2）：MQ at-least-once，崩溃重投会重复发短信；按订单+模板去重 */
    @Autowired
    private StringRedisTemplate redisTemplate;

    /**
     * 监听订单确认事件
     *
     * 处理逻辑:
     * 1. 记录订单确认日志
     * 2. 触发智能调度
     * 3. 发送消息通知
     *
     * @param message 消息内容
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_ORDER_CONFIRMED)
    public void handleOrderConfirmed(String message) {
        log.info("[MQ监听] 收到订单确认事件: {}", message);
        try {
            OrderConfirmedEvent event = objectMapper.readValue(message, OrderConfirmedEvent.class);
            runWithTenant(event, () -> {
                log.info("[事件处理] 订单[{}]已确认，客户ID: {}，金额: {}",
                    event.getOrderId(), event.getMemberId(), event.getAmount());

                // 发送订单确认短信通知（文案取后台模板 order.confirmed）
                sendOrderSms(event.getOrderId(), "order.confirmed", "您的寄件订单[" + event.getOrderNo() + "]已确认，快递员将尽快上门取件。");

                log.info("[事件处理] 订单确认事件处理完成: orderId={}", event.getOrderId());
            });
        } catch (Exception e) {
            log.error("[MQ监听] 订单确认事件处理失败: message={}", message, e);
            throw new RuntimeException(e); // 抛出异常，消息进入死信队列，避免数据丢失
        }
    }

    /**
     * 监听揽收完成事件
     *
     * 处理逻辑:
     * 1. 更新运单状态为"已装车"（P0优化已在CourierController中同步处理）
     * 2. 触发智能调度
     * 3. 发送消息通知客户
     *
     * @param message 消息内容
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_PICKUP_COMPLETED)
    public void handlePickupCompleted(String message) {
        log.info("[MQ监听] 收到揽收完成事件: {}", message);

        try {
            // 1. 解析消息
            PickupCompletedEvent event = objectMapper.readValue(message, PickupCompletedEvent.class);

            runWithTenant(event, () -> {
                // 2. 记录日志
                log.info("[事件处理] 订单[{}]已揽收，运单[{}]，快递员[{}]",
                    event.getOrderId(), event.getTransportOrderId(), event.getCourierId());

                // 3. 更新运单状态（如果CourierController中未同步处理）
                // if (StringUtils.isNotBlank(event.getTransportOrderId())) {
                //     TransportOrderDTO update = new TransportOrderDTO();
                //     update.setId(event.getTransportOrderId());
                //     update.setStatus(TransportOrderStatus.LOADED.getCode());
                //     transportOrderFeign.updateById(update);
                // }

                // 4. 触发智能调度（如果需要立即调度）
                // if (event.isNeedSchedule()) {
                //     dispatchService.executeSchedule(event.getOrderId());
                // }

                // 5. 发送揽收完成短信通知（文案取后台模板 order.picked）
                sendOrderSms(event.getOrderId(), "order.picked", "您的快件已被快递员揽收，正在运送途中。");

                // 6. 站内信（MSG-02）：揽收节点投寄件人收件箱
                pushCustomerNotify(event.getOrderId(), "PICKED", "快件已揽收",
                        "您的快件已被快递员揽收" +
                                (org.apache.commons.lang3.StringUtils.isNotBlank(event.getTransportOrderId())
                                        ? "，运单号 " + event.getTransportOrderId() : "") +
                                "，正在运往目的地。");

                log.info("[事件处理] 揽收完成事件处理完成: orderId={}", event.getOrderId());
            });

        } catch (Exception e) {
            log.error("[MQ监听] 揽收完成事件处理失败: message={}", message, e);
            throw new RuntimeException(e); // 抛出异常，消息进入死信队列，避免数据丢失
        }
    }

    /**
     * 监听订单交付事件
     *
     * 处理逻辑:
     * 1. 更新订单状态为"已签收"或"拒收"
     * 2. 更新运单状态
     * 3. 触发结算流程
     * 4. 发送通知
     *
     * @param message 消息内容
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_ORDER_DELIVERED)
    public void handleOrderDelivered(String message) {
        log.info("[MQ监听] 收到订单交付事件: {}", message);

        try {
            // 1. 解析消息
            OrderDeliveredEvent event = objectMapper.readValue(message, OrderDeliveredEvent.class);

            runWithTenant(event, () -> {
                // 2. 记录日志
                log.info("[事件处理] 订单[{}]已交付，签收状态: {}, 快递员: {}",
                    event.getOrderId(),
                    event.isSigned() ? "已签收" : "拒收",
                    event.getCourierId());

                // 3. 更新订单状态（如果CourierController.delivered()中未同步处理）
                // OrderDTO update = new OrderDTO();
                // update.setId(event.getOrderId());
                // update.setStatus(event.isSigned() ?
                //     OrderStatus.RECEIVED.getCode() :
                //     OrderStatus.REJECTION.getCode());
                // orderFeign.updateById(update);

                // 4. 更新运单状态
                // if (StringUtils.isNotBlank(event.getTransportOrderId())) {
                //     TransportOrderDTO transportOrderUpdate = new TransportOrderDTO();
                //     transportOrderUpdate.setId(event.getTransportOrderId());
                //     transportOrderUpdate.setStatus(event.isSigned() ?
                //         TransportOrderStatus.RECEIVED.getCode() :
                //         TransportOrderStatus.REJECTED.getCode());
                //     transportOrderFeign.updateById(transportOrderUpdate);
                // }

                // 5. 触发结算流程
                // if (event.isNeedSettlement()) {
                //     settlementService.settle(event.getOrderId());
                // }

                // 6. 发送妥投/拒收短信通知（文案取后台模板 order.signed / order.rejected）
                if (event.isSigned()) {
                    sendOrderSms(event.getOrderId(), "order.signed", "您的快件已被签收，感谢使用心飞物流。");
                } else {
                    sendOrderSms(event.getOrderId(), "order.rejected", "您的快件因未能送达，如有疑问请联系客服。");
                }

                // 7. 站内信（MSG-02）：签收/拒收节点投寄件人收件箱
                if (event.isSigned()) {
                    pushCustomerNotify(event.getOrderId(), "DELIVERED", "快件已签收",
                            "您的快件已完成签收，感谢使用心飞物流。");
                } else {
                    pushCustomerNotify(event.getOrderId(), "REJECTED", "快件派送未成功",
                            "您的快件未完成派送，客服将与您联系确认后续处理。");
                }

                log.info("[事件处理] 订单交付事件处理完成: orderId={}", event.getOrderId());
            });

        } catch (Exception e) {
            log.error("[MQ监听] 订单交付事件处理失败: message={}", message, e);
            throw new RuntimeException(e); // 抛出异常，消息进入死信队列，避免数据丢失
        }
    }

    /**
     * 监听到自提点事件（A-6 /《108》§3.1 到件通知）。
     *
     * <p>处理逻辑：① 反查订单取订单号/取件码；② 反查自提点组织名（失败回落「自提点」）；
     * ③ 发客户短信（模板 {@code order.pickup.arrived}，未配置用内置文案）；④ 投客户站内信。</p>
     *
     * <p>触发源：oms {@code markPickupArrive} 事务提交后发 {@code ORDER_PICKUP_ARRIVED}。
     * 与既有三条监听一致：整体异常抛出让消息进死信，通知内部失败由 sendOrderSms /
     * pushCustomerNotify 各自降级，不拖累业务重试。</p>
     *
     * @param message 消息内容
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_ORDER_PICKUP_ARRIVED)
    public void handleOrderPickupArrived(String message) {
        log.info("[MQ监听] 收到到自提点事件: {}", message);
        try {
            OrderPickupArrivedEvent event = objectMapper.readValue(message, OrderPickupArrivedEvent.class);
            runWithTenant(event, () -> {
                String orderId = event.getOrderId();
                log.info("[事件处理] 订单[{}]已入自提点: pickupOrgId={}, arriveTime={}",
                        orderId, event.getPickupOrgId(), event.getArriveTime());

                com.itxinfei.logistics.DTO.OrderDTO orderDTO =
                        org.apache.commons.lang3.StringUtils.isBlank(orderId) ? null : orderFeign.findById(orderId);
                if (orderDTO == null) {
                    log.warn("[到件通知] 订单[{}]不存在，跳过通知", orderId);
                    return;
                }
                String orgName = resolvePickupOrgName(event.getPickupOrgId());
                String orderNo = org.apache.commons.lang3.StringUtils.isNotBlank(orderDTO.getOrderNo())
                        ? orderDTO.getOrderNo() : orderId;
                String pickupCode = org.apache.commons.lang3.StringUtils.defaultIfBlank(
                        orderDTO.getPickupCode(), "无");
                String sms = "您的订单" + orderNo + "已到[" + orgName + "]，取件码 "
                        + pickupCode + "，请 7 天内取走。";
                sendOrderSms(orderId, "order.pickup.arrived", sms);
                pushCustomerNotify(orderId, "PICKUP_ARRIVED", "快件已到自提点",
                        "您的快件已到" + orgName + "，取件码 " + pickupCode + "，请 7 天内取走。");
                log.info("[事件处理] 到自提点事件处理完成: orderId={}, orgName={}", orderId, orgName);
            });
        } catch (Exception e) {
            log.error("[MQ监听] 到自提点事件处理失败: message={}", message, e);
            throw new RuntimeException(e); // 抛出异常，消息进入死信队列，避免数据丢失
        }
    }

    /**
     * 反查自提点组织名（A-6 /《108》§3.1）：查询失败不阻塞通知，回落「自提点」。
     *
     * @param pickupOrgId 自提点组织ID（sys_org.id）
     * @return 组织名；为空或查询异常时返回「自提点」
     */
    private String resolvePickupOrgName(Long pickupOrgId) {
        if (pickupOrgId == null) {
            return "自提点";
        }
        try {
            com.itxinfei.logistics.DTO.OrgDTO orgDto = orgFeign.get(pickupOrgId);
            if (orgDto != null && org.apache.commons.lang3.StringUtils.isNotBlank(orgDto.getName())) {
                return orgDto.getName().trim();
            }
        } catch (Exception e) {
            log.warn("[到件通知] 反查自提点名称失败，回落通用措辞: pickupOrgId={}", pickupOrgId, e);
        }
        return "自提点";
    }

    /**
     * 在事件租户上下文中执行消费逻辑：事件体 tenantId 优先；
     * 缺失（历史消息）时告警并按租户0执行，finally 清理防线程复用串租户。
     */
    private void runWithTenant(DomainEvent event, Runnable action) {
        boolean systemContext = false;
        if (event.getTenantId() != null) {
            TenantContextHolder.setTenantId(event.getTenantId());
            systemContext = true;
        } else {
            log.warn("[MQ监听] 事件未携带租户，本条按租户0处理: type={}, eventId={}",
                    event.getEventType(), event.getEventId());
        }
        try {
            action.run();
        } finally {
            if (systemContext) {
                TenantContextHolder.clear();
            }
        }
    }

    /**
     * 投客户站内信（《79》卡 C / MSG-02）。
     *
     * <p>客户端登录身份是 member_info 的雪花 ID，与 sys_user 不同域，故 receiverType=2；
     * 会员 ID 不在事件体里，需反查订单（OrderDTO.memberId）。订单无会员（后台代下单/散客）时静默跳过，
     * 这类单据只有短信通道。</p>
     *
     * <p>站内信属辅助通道：任何异常只告警，不抛给 MQ 消费线程，避免因通知失败让业务消息进死信队列重试。</p>
     *
     * @param orderId 订单ID
     * @param node    节点标识（PICKED/DELIVERED/REJECTED），与订单号一起构成幂等键
     * @param title   消息标题
     * @param content 消息正文
     */
    private void pushCustomerNotify(String orderId, String node, String title, String content) {
        try {
            if (org.apache.commons.lang3.StringUtils.isBlank(orderId)) {
                return;
            }
            com.itxinfei.logistics.DTO.OrderDTO orderDTO = orderFeign.findById(orderId);
            if (orderDTO == null
                    || org.apache.commons.lang3.StringUtils.isBlank(orderDTO.getMemberId())) {
                log.debug("[站内信] 订单[{}]无下单会员，跳过客户站内信: node={}", orderId, node);
                return;
            }
            Long memberId;
            Long bizId;
            try {
                memberId = Long.valueOf(orderDTO.getMemberId().trim());
                bizId = Long.valueOf(orderId.trim());
            } catch (NumberFormatException nfe) {
                log.warn("[站内信] 订单[{}]的 memberId/orderId 非数字，跳过客户站内信: memberId={}",
                        orderId, orderDTO.getMemberId());
                return;
            }
            Boolean delivered = notifyFeign.push(2, memberId, 1, "ORDER", bizId, node, title, content, false);
            log.info("[站内信] 客户通知投递: orderId={}, memberId={}, node={}, 新投递={}",
                    orderId, memberId, node, delivered);
        } catch (Exception e) {
            log.error("[站内信] 订单[{}]客户站内信投递异常（不影响主流程）: node={}", orderId, node, e);
        }
    }

    /**
     * 根据订单号查询收件人手机号并发送短信通知
     *
     * @param orderId  订单ID
     * @param tplCode  后台模板编码（未配置/停用时回落 fallback）
     * @param fallback 内置兜底文案
     */
    private void sendOrderSms(String orderId, String tplCode, String fallback) {
        try {
            if (org.apache.commons.lang3.StringUtils.isBlank(orderId)) {
                log.warn("[短信通知] 订单ID为空，跳过短信发送");
                return;
            }
            com.itxinfei.logistics.DTO.OrderDTO orderDTO = orderFeign.findById(orderId);
            if (orderDTO == null) {
                log.warn("[短信通知] 订单[{}]不存在，跳过短信发送", orderId);
                return;
            }
            String mobile = org.apache.commons.lang3.StringUtils.isNotBlank(orderDTO.getReceiverPhone())
                ? orderDTO.getReceiverPhone() : orderDTO.getSenderPhone();
            if (org.apache.commons.lang3.StringUtils.isBlank(mobile)) {
                log.warn("[短信通知] 订单[{}]无收件人/发件人手机号，跳过短信发送", orderId);
                return;
            }
            String content = messageTemplateService.renderOrDefault(
                    tplCode, messageTemplateService.buildOrderVars(orderDTO), fallback);

            // B-2 短信去重：MQ 是 at-least-once，消费过程中崩溃重投会重复给客户发短信。
            // 以「订单+模板」为幂等键，30 分钟窗口内只发一次；orderId 是全局唯一雪花 ID，
            // 天然区分租户，无需再拼 tenantId。
            String dedupeKey = "sms:order:" + orderId + ":" + tplCode;
            boolean firstDelivery;
            try {
                Boolean acquired = redisTemplate.opsForValue()
                        .setIfAbsent(dedupeKey, String.valueOf(System.currentTimeMillis()),
                                Duration.ofMinutes(30));
                firstDelivery = Boolean.TRUE.equals(acquired);
            } catch (Exception re) {
                // Redis 不可用不能把短信通道一起拖垮：降级为不去重，直接发送并告警
                log.warn("[短信通知] Redis 去重不可用，本次降级直接发送: orderId={}, tplCode={}",
                        orderId, tplCode, re);
                smsNotificationService.sendSms(mobile, content);
                return;
            }
            if (!firstDelivery) {
                log.info("[短信通知] 订单[{}]模板[{}]在去重窗口内已发送过，跳过重复投递",
                        orderId, tplCode);
                return;
            }
            try {
                smsNotificationService.sendSms(mobile, content);
            } catch (Exception se) {
                // 真发送异常才回退去重键，让 MQ 重投后还有机会补发；
                // 注意 SmsNotificationService 对「渠道未配/未成功」只告警不抛异常，
                // 这类「尝试过但没成功」仍占用窗口，由窗口到期后的事件再触发。
                try {
                    redisTemplate.delete(dedupeKey);
                } catch (Exception de) {
                    log.warn("[短信通知] 回退去重键失败: key={}", dedupeKey, de);
                }
                throw se;
            }
        } catch (Exception e) {
            // 通知失败不影响业务主流程
            log.error("[短信通知] 订单[{}]短信发送异常", orderId, e);
        }
    }
}
