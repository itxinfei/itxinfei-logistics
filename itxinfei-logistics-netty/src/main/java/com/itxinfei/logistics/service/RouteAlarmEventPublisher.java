package com.itxinfei.logistics.service;

import com.itxinfei.logistics.event.RouteRecalcRequiredEvent;
import com.itxinfei.logistics.mq.EventPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 路径重算触发事件发布器（M3，《113》§SPEC-2 / T1、T2）
 *
 * <p>把「已经新落库的」偏离/ETA 告警转成领域事件丢给 dispatch，由后者做机构级线路重选。
 * 为什么在 netty 侧过滤 {@code inserted}：{@code iot_alarm_record} 的幂等口径是
 * 「同类型 + 未处理」，同一次偏航可能反复命中阈值，若每条都发事件会让 dispatch 频控形同虚设。</p>
 *
 * <p>发送失败只记日志不抛：GPS 主消费链路不能被重算这种增值能力拖垮（与 Webhook 同口径，R-netty-002）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
public class RouteAlarmEventPublisher {

    /** 触发原因白名单：只有空间偏离与时间偏离需要重算，超速/停留/围栏进出不触发 */
    private static final java.util.Set<String> RECALC_REASONS = java.util.Set.of(
            RouteRecalcRequiredEvent.REASON_DEVIATE,
            RouteRecalcRequiredEvent.REASON_ETA);

    @Autowired
    private EventPublisher eventPublisher;

    /**
     * 是否需要为重算发布事件
     *
     * @param alertType netty 侧告警语义码（DEVIATE_ROUTE / ETA_DEVIATION）
     * @return true=该告警类型会触发路径重算
     */
    public boolean supportsRecalc(String alertType) {
        return RECALC_REASONS.contains(alertType);
    }

    /**
     * 发布路径重算触发事件（best effort）
     *
     * @param transportTaskId 运输任务id（可空）
     * @param truckId         车辆id（可空）
     * @param reason          触发原因（DEVIATE_ROUTE / ETA_DEVIATION）
     * @param message         告警文案
     * @param deviateKm       偏离里程（km，仅偏航有值）
     */
    public void publishRequired(Long transportTaskId, Long truckId, String reason,
                                String message, Double deviateKm) {
        if (!supportsRecalc(reason)) {
            return;
        }
        if (transportTaskId == null && truckId == null) {
            log.warn("[路径重算] 告警缺少任务/车辆标识，跳过事件发布: reason={}", reason);
            return;
        }
        try {
            RouteRecalcRequiredEvent event = new RouteRecalcRequiredEvent(
                    transportTaskId, truckId, reason, message, deviateKm);
            eventPublisher.publish(event);
            log.info("[路径重算] 已发布触发事件: reason={}, taskId={}, truckId={}, eventId={}",
                    reason, transportTaskId, truckId, event.getEventId());
        } catch (Exception e) {
            // 事件发布失败不影响 GPS 主链路，也不影响告警已落库的事实
            log.error("[路径重算] 触发事件发布失败（已降级）: reason={}, taskId={}, truckId={}",
                    reason, transportTaskId, truckId, e);
        }
    }
}
