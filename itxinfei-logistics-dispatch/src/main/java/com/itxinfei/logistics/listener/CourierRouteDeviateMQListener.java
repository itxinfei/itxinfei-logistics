package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.rabbitmq.RabbitMQConfig;
import com.itxinfei.logistics.event.CourierRouteDeviateEvent;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.service.ITerminalRouteService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 快递员偏离计划路线事件监听器（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>消费 netty 发出的 {@code COURIER_ROUTE_DEVIATE}，交给 {@link ITerminalRouteService}
 * 重排该快递员的剩余停靠点并直接回写 route_seq（末端顺序无需人工确认，与干线重算不同）。</p>
 *
 * <p>多租户：与 {@link RouteRecalcMQListener} 同口径——入口建立 TenantContextHolder，finally 清理。</p>
 *
 * <p>失败策略：{@code recalculate} 自身吞掉所有异常并返回 FAILED 结论，正常不会抛；
 * 真抛出时（如反序列化失败）进死信队列，不静默丢触发。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class CourierRouteDeviateMQListener {

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private ITerminalRouteService terminalRouteService;

    /**
     * 处理快递员偏离事件
     *
     * @param message 事件 JSON（{@link CourierRouteDeviateEvent}）
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_COURIER_ROUTE_DEVIATE)
    public void handleCourierRouteDeviate(String message) {
        log.info("[MQ监听] 收到快递员偏离计划路线事件: {}", message);
        try {
            CourierRouteDeviateEvent event = objectMapper.readValue(message, CourierRouteDeviateEvent.class);
            runWithTenant(event, () -> {
                var result = terminalRouteService.recalculate(
                        event.getCourierId(), event.getReason());
                log.info("[末端路线] 偏离事件处理完成: eventId={}, status={}, message={}",
                        event.getEventId(), result.getStatus(), result.getMessage());
            });
        } catch (Exception e) {
            log.error("[MQ监听] 快递员偏离事件处理失败: message={}", message, e);
            throw new RuntimeException(e);
        }
    }

    /**
     * 在事件租户上下文中执行：事件体 tenantId 优先；缺失时告警并按租户0执行，finally 清理。
     */
    private void runWithTenant(DomainEvent event, Runnable action) {
        boolean systemContext = false;
        if (event.getTenantId() != null) {
            TenantContextHolder.setTenantId(event.getTenantId());
            systemContext = true;
        } else {
            log.warn("[MQ监听] 快递员偏离事件未携带租户，本条按租户0处理: type={}, eventId={}",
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
}
