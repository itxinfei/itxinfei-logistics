package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.event.RouteRecalculatedEvent;
import com.itxinfei.logistics.service.GpsSseBroadcaster;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 路线重算生效帧的进程内接收端（单体版，M3《113》§SPEC-3.2.1 Step 5）。
 *
 * <p>微服务版由 {@link RouteRecalcRabbitListener} 消费 outbox 经 RabbitMQ 发出的
 * {@code ROUTE_RECALCULATED}；单体版同进程没有跨进程链路，{@code xinfei.gps.realtime.rabbit.enabled=false}
 * 时 Rabbit 监听整体关闭，改收 dispatch 侧 {@code ApplicationEventPublisher} 发出的本地事件，
 * 直接交 {@link GpsSseBroadcaster#broadcastRouteUpdated} 推 {@code route_updated} 帧。</p>
 *
 * <p>可靠性口径与 Rabbit 版一致：本帧是提示性推送，丢失时调度刷新排线列表仍能看到已生效的新线路；
 * 因此异常只记 warn 丢弃，不进死信、不影响别的事件。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "xinfei.gps.realtime.rabbit.enabled", havingValue = "false")
public class RouteRecalcLocalListener {

    private final GpsSseBroadcaster gpsSseBroadcaster;

    @EventListener
    public void onRouteRecalculated(RouteRecalculatedEvent event) {
        if (event == null || event.getRoutePlanId() == null) {
            return;
        }
        log.info("[路线变更帧] 收到重算生效事件(本地): planId={}, version={}, line {} -> {}",
                event.getRoutePlanId(), event.getRouteVersion(),
                event.getOldLineId(), event.getNewLineId());
        try {
            gpsSseBroadcaster.broadcastRouteUpdated(event);
        } catch (Exception e) {
            log.warn("[路线变更帧] 本地处理失败，丢弃本帧: {}", e.getMessage());
        }
    }
}
