package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.config.rabbitmq.RabbitMQConfig;
import com.itxinfei.logistics.event.DomainEvent;
import com.itxinfei.logistics.event.RouteRecalcRequiredEvent;
import com.itxinfei.logistics.service.IRouteRecalculationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 路径重算触发事件监听器（M3，《113》§SPEC-2 / §SPEC-3）
 *
 * <p>消费 netty 发出的 {@code ROUTE_RECALC_REQUIRED}（偏离/ETA 两类触发源），
 * 交给 {@link IRouteRecalculationService} 做机构级线路重选并落待确认建议。</p>
 *
 * <p>多租户：与 OrderEventMQListener 同口径——入口建立 TenantContextHolder，finally 清理防串租户；
 * 本服务内的 Feign 调用（查线路）经请求头拦截器透传 tenantId。</p>
 *
 * <p>失败策略：整体异常抛出让消息进死信队列，不静默丢触发（重算建议可人工补，丢失则告警价值归零）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class RouteRecalcMQListener {

    @Autowired
    @Qualifier("jacksonJsonMapper")
    private ObjectMapper objectMapper;

    @Autowired
    private IRouteRecalculationService routeRecalculationService;

    /**
     * 处理路径重算触发事件
     *
     * @param message 事件 JSON（{@link RouteRecalcRequiredEvent}）
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_ROUTE_RECALC_REQUIRED)
    public void handleRouteRecalcRequired(String message) {
        log.info("[MQ监听] 收到路径重算触发事件: {}", message);
        try {
            RouteRecalcRequiredEvent event = objectMapper.readValue(message, RouteRecalcRequiredEvent.class);
            runWithTenant(event, () -> {
                var result = routeRecalculationService.recalculate(
                        event.getTransportTaskId(), event.getTruckId(),
                        event.getReason(), event.getMessage());
                log.info("[路径重算] 事件处理完成: eventId={}, status={}, planId={}",
                        event.getEventId(), result.getStatus(), result.getPlanId());
            });
        } catch (Exception e) {
            log.error("[MQ监听] 路径重算事件处理失败: message={}", message, e);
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
            log.warn("[MQ监听] 路径重算事件未携带租户，本条按租户0处理: type={}, eventId={}",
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
