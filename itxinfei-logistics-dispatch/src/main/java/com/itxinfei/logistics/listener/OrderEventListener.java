package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.event.OrderConfirmedEvent;
import com.itxinfei.logistics.event.OrderDeliveredEvent;
import com.itxinfei.logistics.event.PickupCompletedEvent;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.service.SmsNotificationService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 订单事件监听器
 *
 * 监听订单相关的领域事件，实现业务解耦
 *
 * 监听的事件:
 * 1. OrderConfirmedEvent - 订单确认事件
 * 2. PickupCompletedEvent - 揽收完成事件
 * 3. OrderDeliveredEvent - 订单交付事件
 *
 * @author itxinfei
 * @since 2026-07-01
 */
@Slf4j
@Component
public class OrderEventListener {

    @Autowired
    private OrderFeign orderFeign;

    @Autowired
    private TransportOrderFeign transportOrderFeign;

    @Autowired
    private SmsNotificationService smsNotificationService;

    @Autowired
    private com.itxinfei.logistics.service.MessageTemplateService messageTemplateService;

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    /**
     * 监听订单确认事件
     *
     * 异步处理，不阻塞下单流程
     * 处理逻辑:
     * 1. 记录订单确认日志
     * 2. 可以在这里添加额外的业务逻辑，比如:
     *    - 发送短信通知客户
     *    - 推送消息到消息队列
     *    - 触发预调度计算
     *
     * 注意: 由于P0优化中已经在MailingController.save()中同步创建了运单
     * 这里主要处理额外的异步业务逻辑
     *
     * @param event 订单确认事件
     */
    // P1 #6：显式指定通知专用池，避免与调度池互相拖垮（裸 @Async 会落到 AsyncTaskConfig#getAsyncExecutor）
    @Async("notificationExecutor")
    @EventListener
    public void handleOrderConfirmed(OrderConfirmedEvent event) {
        log.info("[事件监听] 订单确认事件触发: orderId={}, needPreSchedule={}",
            event.getOrderId(), event.isNeedPreSchedule());

        // 1. 记录订单确认日志
        log.info("[事件处理] 订单[{}]已确认，客户ID: {}，金额: {}",
            event.getOrderId(),
            event.getMemberId(),
            event.getAmount());

        // 2. 发送短信通知客户（文案取后台模板 order.confirmed）
        sendOrderSms(event.getOrderId(), "order.confirmed", null,
            "您的寄件订单[" + event.getOrderNo() + "]已确认，快递员将尽快上门取件。");

        // 3. 推送消息到消息队列，供其他服务消费
        // eventPublisher.publishEvent(new OrderMessageEvent(this, event.getOrderId()));

        // 4. 触发预调度计算（如果需要）
        // if (event.isNeedPreSchedule()) {
        //     dispatchService.preSchedule(event.getOrderId());
        // }

        log.info("[事件处理] 订单确认事件处理完成: orderId={}", event.getOrderId());
    }

    /**
     * 监听揽收完成事件
     *
     * 异步处理，不阻塞揽收流程
     * 处理逻辑:
     * 1. 更新运单状态为"已装车"（P0优化已在CourierController中同步处理）
     * 2. 触发智能调度(执行调度)
     * 3. 发送通知给客户
     *
     * @param event 揽收完成事件
     */
    @Async("notificationExecutor")
    @EventListener
    public void handlePickupCompleted(PickupCompletedEvent event) {
        log.info("[事件监听] 揽收完成事件触发: orderId={}, transportOrderId={}, courierId={}",
            event.getOrderId(), event.getTransportOrderId(), event.getCourierId());

        // 1. 记录揽收完成日志
        log.info("[事件处理] 订单[{}]已揽收，运单[{}]，快递员[{}]",
            event.getOrderId(), event.getTransportOrderId(), event.getCourierId());

        // 2. 发送短信通知客户（文案取后台模板 order.picked）
        sendOrderSms(event.getOrderId(), "order.picked", null, "您的快件已被快递员揽收，正在运送途中。");

        // 3. 触发智能调度(执行调度)
        // 注意: P0优化中，揽收时已更新运单状态为"已装车"
        // 如果需要立即触发调度，可以在这里调用:
        // if (event.isNeedSchedule()) {
        //     dispatchService.executeSchedule(event.getOrderId());
        // }

        // 4. 推送消息到消息队列
        // eventPublisher.publishEvent(new PickupMessageEvent(this, event.getOrderId()));

        log.info("[事件处理] 揽收完成事件处理完成: orderId={}", event.getOrderId());
    }

    /**
     * 监听订单交付完成事件
     *
     * 异步处理，不阻塞交付流程
     * 处理逻辑:
     * 1. 更新订单状态为"已签收"或"拒收"
     * 2. 更新运单状态
     * 3. 触发结算流程
     * 4. 发送通知
     *
     * @param event 订单交付事件
     */
    @Async("notificationExecutor")
    @EventListener
    public void handleOrderDelivered(OrderDeliveredEvent event) {
        log.info("[事件监听] 订单交付事件触发: orderId={}, signed={}, courierId={}",
            event.getOrderId(), event.isSigned(), event.getCourierId());

        // 1. 更新订单状态
        // 注意: P0优化中，CourierController.delivered()已同步更新订单状态
        // 这里主要处理额外的业务逻辑
        log.info("[事件处理] 订单[{}]已交付，签收状态: {}, 备注: {}",
            event.getOrderId(),
            event.isSigned() ? "已签收" : "拒收",
            event.getSignRemark());

        // 2. 更新运单状态
        // if (StringUtils.isNotBlank(event.getTransportOrderId())) {
        //     TransportOrderDTO update = new TransportOrderDTO();
        //     update.setId(event.getTransportOrderId());
        //     update.setStatus(event.isSigned() ?
        //         TransportOrderStatus.RECEIVED.getCode() :
        //         TransportOrderStatus.REJECTED.getCode());
        //     transportOrderFeign.updateById(update);
        // }

        // 3. 触发结算流程
        // if (event.isNeedSettlement()) {
        //     settlementService.settle(event.getOrderId());
        // }

        // 4. 发送妥投/拒收短信通知（文案取后台模板 order.signed / order.rejected）
        if (event.isSigned()) {
            sendOrderSms(event.getOrderId(), "order.signed", null, "您的快件已被签收，感谢使用心飞物流。");
        } else {
            String reason = StringUtils.defaultIfBlank(event.getSignRemark(), "收件人拒收");
            sendOrderSms(event.getOrderId(), "order.rejected", java.util.Map.of("reason", reason),
                "您的快件因[" + reason + "]未能送达，如有疑问请联系客服。");
        }

        // 5. 推送消息到消息队列
        // eventPublisher.publishEvent(new DeliveryMessageEvent(this, event.getOrderId()));

        log.info("[事件处理] 订单交付事件处理完成: orderId={}", event.getOrderId());
    }

    /**
     * 根据订单号查询收件人手机号并发送短信通知
     *
     * @param orderId   订单ID
     * @param tplCode   后台模板编码（未配置/停用时回落 fallback）
     * @param extraVars 额外模板变量（可空，如拒收原因 reason）
     * @param fallback  内置兜底文案
     */
    /**
     * 短信通知有限次重试：渠道偶发抖动时自愈，同时避免无限重试放大故障
     */
    private static final int SMS_MAX_ATTEMPTS = 3;
    private static final long SMS_RETRY_BACKOFF_MS = 300L;

    private void sendOrderSms(String orderId, String tplCode, java.util.Map<String, String> extraVars,
                              String fallback) {
        for (int attempt = 1; attempt <= SMS_MAX_ATTEMPTS; attempt++) {
            try {
                doSendOrderSms(orderId, tplCode, extraVars, fallback);
                return;
            } catch (Exception e) {
                // 通知失败不影响业务主流程；但记到最后一刻，便于人工核查漏发
                log.error("[短信通知] 订单[{}]短信发送异常（第{}/{}次）", orderId, attempt, SMS_MAX_ATTEMPTS, e);
                if (attempt < SMS_MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(SMS_RETRY_BACKOFF_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
        }
        log.error("[短信通知] 订单[{}]短信重试 {} 次仍失败，需人工核查漏发", orderId, SMS_MAX_ATTEMPTS);
    }

    private void doSendOrderSms(String orderId, String tplCode, java.util.Map<String, String> extraVars,
                                String fallback) {
        if (StringUtils.isBlank(orderId)) {
            log.warn("[短信通知] 订单ID为空，跳过短信发送");
            return;
        }
        OrderDTO orderDTO = orderFeign.findById(orderId);
        if (orderDTO == null) {
            log.warn("[短信通知] 订单[{}]不存在，跳过短信发送", orderId);
            return;
        }
        String mobile = StringUtils.isNotBlank(orderDTO.getReceiverPhone())
            ? orderDTO.getReceiverPhone() : orderDTO.getSenderPhone();
        if (StringUtils.isBlank(mobile)) {
            log.warn("[短信通知] 订单[{}]无收件人/发件人手机号，跳过短信发送", orderId);
            return;
        }
        java.util.Map<String, String> vars = messageTemplateService.buildOrderVars(orderDTO);
        if (extraVars != null) {
            vars.putAll(extraVars);
        }
        String content = messageTemplateService.renderOrDefault(tplCode, vars, fallback);
        smsNotificationService.sendSms(mobile, content);
    }
}
