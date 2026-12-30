package com.itxinfei.logistics.event;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 路径重算触发事件（M3 智能路径重算，《113》§SPEC-2）
 *
 * <p>触发时机：netty 判定 {@code DEVIATE_ROUTE}（空间偏离）或 {@code ETA_DEVIATION}（时间偏离）
 * 且本次告警是新落库（幂等去重后 inserted=true）时发布。</p>
 *
 * <p>为什么用「机构级线路重选」而不是几何投影重算：项目里干线路线的真实载体是
 * disp_route_plan.line_id（base_transport_line，机构到机构），不存轨迹点串；GPS 偏离只有坐标没有
 * 几何可比对。所以本事件的消费结果是「同一对起终点机构下重选一条更优直达线路」，
 * 口径见 dispatch RouteRecalculationService。</p>
 *
 * <p>事件标识：ROUTE_RECALC_REQUIRED；routingKey = eventType，dispatch 侧按队列绑定消费。</p>
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RouteRecalcRequiredEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /** 触发原因：DEVIATE_ROUTE / ETA_DEVIATION（对应 iot_alarm_record.alarm_type 3 / 5） */
    public static final String REASON_DEVIATE = "DEVIATE_ROUTE";
    public static final String REASON_ETA = "ETA_DEVIATION";

    /** 运输任务id（iot_alarm_record.transport_task_id；ETA 告警一定有值） */
    private Long transportTaskId;

    /** 车辆id（可空：ETA 告警在任务未派车时只有任务维度） */
    private Long truckId;

    /** 触发原因（{@link #REASON_DEVIATE} / {@link #REASON_ETA}） */
    private String reason;

    /** 告警文案（原样带出，供调度端直接展示，不再反查） */
    private String message;

    /** 偏离里程（km，仅 DEVIATE_ROUTE 有值） */
    private Double deviateKm;

    public RouteRecalcRequiredEvent() {
        super("ROUTE_RECALC_REQUIRED");
    }

    public RouteRecalcRequiredEvent(Long transportTaskId, Long truckId, String reason,
                                    String message, Double deviateKm) {
        super("ROUTE_RECALC_REQUIRED");
        this.transportTaskId = transportTaskId;
        this.truckId = truckId;
        this.reason = reason;
        this.message = message;
        this.deviateKm = deviateKm;
    }
}
