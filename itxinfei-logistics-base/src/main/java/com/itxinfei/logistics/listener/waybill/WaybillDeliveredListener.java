package com.itxinfei.logistics.listener.waybill;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.event.OrderDeliveredEvent;
import com.itxinfei.logistics.service.waybill.IWaybillService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 订单交付事件 → 自动生成电子面单（A-5 /《104》§3.3：签收时自动创建 UNPRINTED）。
 *
 * <p>消费 web-courier 在签收成功后发布的 {@code ORDER_DELIVERED}（exchange
 * {@code xinfei.domain.event.exchange}，路由键同名），为本服务专属队列，不影响
 * oms / dispatch 的既有队列（同 exchange 多队列各存一份）。</p>
 *
 * <p><b>为什么是 MQ 而不是签收链路里直接调 base 内部接口</b>：{@code CourierController}
 * 的交付分支同时覆盖「work 补偿编排」与「BFF 本地三连写」两条路径，且补偿成功但响应为
 * 「已登记补偿」时不补发事件；用事件驱动可保证两条路径口径一致、主流程零改动、失败由 MQ 重投 +
 * 补偿任务兜底（《104》§4.1 所述内部接口保留给管理端主动重生成用）。</p>
 *
 * <p>处理失败不外抛：本监听器不允许因面单故障让消息无限重投；记录缺失会由
 * {@code POST /api/base/waybill/generate/{orderId}} 主动重生成为兜底。</p>
 */
@Slf4j
@Component
public class WaybillDeliveredListener {

    /** base 专属交付事件队列（与 oms 的 xinfei.oms.queue.order.delivered 平行） */
    public static final String BASE_ORDER_DELIVERED_QUEUE = "xinfei.base.queue.order.delivered";
    public static final String DOMAIN_EVENT_EXCHANGE = "xinfei.domain.event.exchange";
    public static final String ROUTING_KEY_ORDER_DELIVERED = "ORDER_DELIVERED";

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private IWaybillService waybillService;

    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(value = BASE_ORDER_DELIVERED_QUEUE, durable = "true"),
            exchange = @Exchange(value = DOMAIN_EVENT_EXCHANGE, type = "topic", durable = "true"),
            key = ROUTING_KEY_ORDER_DELIVERED))
    public void onOrderDelivered(String message) {
        log.info("[面单-MQ] 收到订单交付事件: {}", message);
        boolean systemContext = false;
        try {
            OrderDeliveredEvent event = objectMapper.readValue(message, OrderDeliveredEvent.class);
            Long tenantId = event.getTenantId();
            if (tenantId == null || tenantId <= 0) {
                // 历史消息无租户：无法安全建立上下文，交给主动重生成接口（按订单号可跨租户反查）
                log.warn("[面单-MQ] 事件未携带租户，跳过自动生成: orderId={}", event.getOrderId());
                return;
            }
            TenantContextHolder.setTenantId(tenantId);
            systemContext = true;
            if (!event.isSigned()) {
                log.info("[面单-MQ] 拒收不生成面单: orderId={}", event.getOrderId());
                return;
            }
            Long orderId = parseId(event.getOrderId());
            if (orderId == null) {
                log.warn("[面单-MQ] 订单ID非法: {}", event.getOrderId());
                return;
            }
            Long taskId = parseId(event.getDispatchTaskId());
            waybillService.generateOnDispatch(orderId, event.getTransportOrderId(), taskId, parseId(event.getCourierId()));
        } catch (Exception e) {
            log.error("[面单-MQ] 交付事件处理异常（已记录，可经主动重生成接口补面单）: message={}", message, e);
        } finally {
            if (systemContext) {
                TenantContextHolder.clear();
            }
        }
    }

    private Long parseId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
