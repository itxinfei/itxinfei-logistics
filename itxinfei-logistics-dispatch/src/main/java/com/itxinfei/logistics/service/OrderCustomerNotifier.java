package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 客户触达统一出口（MSG-02）：订单节点的「客户站内信 + 短信」两条通道只在这里实现一份。
 *
 * <p>为什么单独抽出来：触达点原先散落在 {@code OrderEventMQListener}（MQ 事件驱动），
 * 2026-12-31 MSG-02 扩面又要在扫描 Job（{@code OrderNodeNotifyTask}，覆盖事件到不了的
 * 「已取消 / 派送中 / 到达终端网点」三个节点）里复用同一套口径。两处各写一份必然分叉
 * （去重键、模板回落、降级策略都会漂移），故收敛为本组件，两条链路共用。</p>
 *
 * <p><b>共同纪律</b>（两条链路一致，改动需同时评估）：</p>
 * <ul>
 *   <li>站内信按 uk_biz_node 幂等（同租户 + receiver_type=2 + businessType=ORDER + 订单id + node）；
 *       订单无下单会员（后台代下单/散客）时静默跳过，这类单据只有短信通道。</li>
 *   <li>短信按「订单 + 模板」Redis 去重 30 分钟（MQ at-least-once 崩溃重投会重复发）；
 *       Redis 不可用时降级为不去重直接发送并告警。</li>
 *   <li>两条通道都是旁挂动作：任何异常只记日志，绝不抛给调用方（MQ 消费线程抛异常会进死信重试，
 *       扫描 Job 抛异常会中断整轮其它订单）。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Slf4j
@Service
public class OrderCustomerNotifier {

    /** 站内信接收人类型：会员（member_info，客户 H5 登录身份），见 NotifyFeign#push */
    private static final int RECEIVER_TYPE_MEMBER = 2;
    /** 站内信消息类别：订单节点（NotifyService.TYPE_ORDER_NODE） */
    private static final int NOTICE_TYPE_ORDER_NODE = 1;
    /** 站内信业务类型 */
    private static final String BUSINESS_TYPE_ORDER = "ORDER";
    /** 短信去重窗口（分钟）：与 MQ 重投的时间尺度匹配 */
    private static final Duration SMS_DEDUPE_WINDOW = Duration.ofMinutes(30);

    @Autowired
    private OrderFeign orderFeign;

    /** 站内信投递（《79》卡 C / MSG-02）：失败只降级告警，不阻断调用方主流程 */
    @Autowired
    private NotifyFeign notifyFeign;

    @Autowired
    private MessageTemplateService messageTemplateService;

    @Autowired
    private SmsNotificationService smsNotificationService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    /**
     * 投一条客户站内信（MSG-02）。
     *
     * <p>客户端登录身份是 member_info 的雪花 ID，与 sys_user 不同域，故 receiverType=2；
     * 会员 ID 不在事件体里，需反查订单（OrderDTO.memberId）。订单无会员（后台代下单/散客）时静默跳过，
     * 这类单据只有短信通道。</p>
     *
     * @param orderId 订单ID
     * @param node    节点标识（CONFIRMED/PICKED/DELIVERED/REJECTED/PICKUP_ARRIVED/CANCELLED/DISPATCHING/ARRIVED_END），与订单号一起构成幂等键
     * @param title   消息标题
     * @param content 消息正文
     */
    public void pushCustomerNotify(String orderId, String node, String title, String content) {
        try {
            if (org.apache.commons.lang3.StringUtils.isBlank(orderId)) {
                return;
            }
            OrderDTO orderDTO = orderFeign.findById(orderId);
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
            Boolean delivered = notifyFeign.push(RECEIVER_TYPE_MEMBER, memberId, NOTICE_TYPE_ORDER_NODE,
                    BUSINESS_TYPE_ORDER, bizId, node, title, content, false);
            log.info("[站内信] 客户通知投递: orderId={}, memberId={}, node={}, 新投递={}",
                    orderId, memberId, node, delivered);
        } catch (Exception e) {
            log.error("[站内信] 订单[{}]客户站内信投递异常（不影响主流程）: node={}", orderId, node, e);
        }
    }

    /**
     * 根据订单号查询收件人手机号并发送短信通知。
     *
     * @param orderId  订单ID
     * @param tplCode  后台模板编码（未配置/停用时回落 fallback）
     * @param fallback 内置兜底文案
     */
    public void sendOrderSms(String orderId, String tplCode, String fallback) {
        try {
            if (org.apache.commons.lang3.StringUtils.isBlank(orderId)) {
                log.warn("[短信通知] 订单ID为空，跳过短信发送");
                return;
            }
            OrderDTO orderDTO = orderFeign.findById(orderId);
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
                                SMS_DEDUPE_WINDOW);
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
