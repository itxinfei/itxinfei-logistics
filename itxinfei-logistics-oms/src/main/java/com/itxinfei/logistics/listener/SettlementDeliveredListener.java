package com.itxinfei.logistics.listener;

import tools.jackson.databind.ObjectMapper;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.utils.IdConverter;
import com.itxinfei.logistics.event.OrderDeliveredEvent;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ISettlementOutboxService;
import com.itxinfei.logistics.service.SettlementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * 订单交付事件结算监听器
 *
 * <p>消费 itxinfei-logistics-web-courier 在签收时发布的 ORDER_DELIVERED 事件，
 * 触发运费明细与结算单生成。itxinfei-logistics-dispatch 中原有 {@code OrderEventListener#handleOrderDelivered}
 * 的结算调用（settlementService.settle）被注释且结算服务缺失，
 * 因边界约定不改动 itxinfei-logistics-dispatch，故在 itxinfei-logistics-oms 以独立队列消费同一事件，语义等价。</p>
 *
 * <p>队列/绑定由注解在 itxinfei-logistics-oms 启动时经 RabbitAdmin 自动声明，
 * 不依赖额外 yml 配置，也不影响 itxinfei-logistics-dispatch 既有队列（消息按队列各存一份）。</p>
 */
@Slf4j
@Component
public class SettlementDeliveredListener {

    /**
     * itxinfei-logistics-oms 专属交付事件队列
     */
    public static final String OMS_ORDER_DELIVERED_QUEUE = "xinfei.oms.queue.order.delivered";

    /**
     * 领域事件交换机（与 EventPublisher / itxinfei-logistics-dispatch RabbitMQConfig 一致）
     */
    public static final String DOMAIN_EVENT_EXCHANGE = "xinfei.domain.event.exchange";

    /**
     * 交付事件路由键
     */
    public static final String ROUTING_KEY_ORDER_DELIVERED = "ORDER_DELIVERED";

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private ISettlementOutboxService settlementOutboxService;

    @Autowired
    private OrderMapper orderMapper;

    /**
     * 处理交付事件
     *
     * <p>消息为 JSON 字符串，自行反序列化。处理失败仅记录日志、不抛出：
     * 避免默认容器 requeue 导致消息无限重投；settle 返回 false 时登记结算待发箱，
     * 由 XXL-Job 补偿重试（B-1），不再出现「结算失败但消息已 ack」的静默丢失。</p>
     *
     * <p><b>多租户</b>：MQ 消费线程没有请求头，必须先建立租户上下文再查询订单/落结算单，
     * 否则租户插件拼 tenant_id=0 → 查不到订单 → 应收结算单静默不生成（D1）。
     * 取值顺序：① 事件体 tenantId（EventPublisher 发布时自动补齐）；
     * ② 事件无租户时按订单ID跨租户反查兜底（历史消息）。finally 清理防线程复用串租户。</p>
     */
    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(value = OMS_ORDER_DELIVERED_QUEUE, durable = "true"),
            exchange = @Exchange(value = DOMAIN_EVENT_EXCHANGE, type = "topic", durable = "true"),
            key = ROUTING_KEY_ORDER_DELIVERED))
    public void onOrderDelivered(String message) {
        log.info("[结算-MQ] 收到订单交付事件: {}", message);
        boolean systemContext = false;
        try {
            OrderDeliveredEvent event = objectMapper.readValue(message, OrderDeliveredEvent.class);
            Long tenantId = resolveTenantId(event);
            if (tenantId != null) {
                TenantContextHolder.setTenantId(tenantId);
                systemContext = true;
            } else {
                log.warn("[结算-MQ] 事件未携带租户且反查不到，本条将按租户0处理: orderId={}", event.getOrderId());
            }
            // 拒收不产生应收结算
            if (!event.isSigned()) {
                log.info("[结算-MQ] 订单[{}]为拒收，不生成结算单", event.getOrderId());
                return;
            }
            if (!event.isNeedSettlement()) {
                log.info("[结算-MQ] 订单[{}]标记无需结算，跳过", event.getOrderId());
                return;
            }
            // settle 失败不再静默：登记待发箱由 XXL-Job 补偿重试（B-1）；
            // 仍不外抛异常，避免默认容器 requeue 导致消息无限重投。
            // R-oms-arch-002：settle 自身抛异常（事务回滚、依赖故障）同样要登记补偿，
            // 否则异常被外层 catch 吞掉后消息已 ack，结算单永久丢失。
            boolean settled;
            try {
                settled = settlementService.settle(event.getOrderId(), event.getTransportOrderId());
            } catch (Exception ex) {
                log.error("[结算-MQ] 结算调用异常，按未结算处理并登记补偿: orderId={}", event.getOrderId(), ex);
                settled = false;
            }
            if (!settled) {
                try {
                    settlementOutboxService.publish(IdConverter.toLong(event.getOrderId()), event.getTransportOrderId());
                } catch (Exception ex) {
                    log.error("[结算-MQ] 结算失败且补偿登记未成功，需人工核查: orderId={}", event.getOrderId(), ex);
                }
            }
        } catch (Exception e) {
            // 不外抛：防止消息无限重入队；靠幂等的 settle 与同步触发点补偿
            log.error("[结算-MQ] 交付事件处理异常（已记录，可人工/重放补偿）: message={}", message, e);
        } finally {
            if (systemContext) {
                TenantContextHolder.clear();
            }
        }
    }

    /**
     * 解析事件租户：事件体优先（发布端已自动补齐），缺失时按订单ID跨租户反查兜底。
     */
    private Long resolveTenantId(OrderDeliveredEvent event) {
        if (event.getTenantId() != null) {
            return event.getTenantId();
        }
        Long orderIdValue = IdConverter.toLong(event.getOrderId());
        if (orderIdValue == null) {
            return null;
        }
        try {
            Long tenantId = orderMapper.selectTenantIdById(orderIdValue);
            if (tenantId != null && tenantId > 0) {
                log.info("[结算-MQ] 事件无租户，按订单[{}]反查得租户[{}]", event.getOrderId(), tenantId);
                return tenantId;
            }
        } catch (Exception e) {
            log.error("[结算-MQ] 按订单[{}]反查租户失败", event.getOrderId(), e);
        }
        return null;
    }
}
