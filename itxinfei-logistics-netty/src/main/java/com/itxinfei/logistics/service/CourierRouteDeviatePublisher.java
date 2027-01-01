package com.itxinfei.logistics.service;

import com.itxinfei.logistics.event.CourierRouteDeviateEvent;
import com.itxinfei.logistics.mq.EventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 快递员偏离计划路线事件发布器（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>与 {@link RouteAlarmEventPublisher} 同口径：发送失败只记日志不抛，
 * GPS 主消费链路不能被末端重排这种增值能力拖垮。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class CourierRouteDeviatePublisher {

    @Autowired
    private EventPublisher eventPublisher;

    /**
     * 发布快递员偏离事件（best effort）
     *
     * @param courierId       快递员id（sys_user.id）
     * @param transportTaskId 关联运输任务id（可空）
     * @param deviateMeters   最近一次偏离距离（米）
     * @param message         触发文案
     */
    public void publishDeviation(Long courierId, Long transportTaskId,
                                 Double deviateMeters, String message) {
        if (courierId == null) {
            log.warn("[末端偏离] 缺少快递员id，跳过事件发布");
            return;
        }
        try {
            CourierRouteDeviateEvent event = new CourierRouteDeviateEvent(
                    courierId, transportTaskId,
                    CourierRouteDeviateEvent.REASON_COURIER_ROUTE_DEVIATE,
                    message, deviateMeters);
            eventPublisher.publish(event);
            log.info("[末端偏离] 已发布重排事件: courierId={}, deviateMeters={}, eventId={}",
                    courierId, deviateMeters, event.getEventId());
        } catch (Exception e) {
            // 事件发布失败不影响轨迹落库与其余检测
            log.error("[末端偏离] 重排事件发布失败（已降级）: courierId={}", courierId, e);
        }
    }
}
