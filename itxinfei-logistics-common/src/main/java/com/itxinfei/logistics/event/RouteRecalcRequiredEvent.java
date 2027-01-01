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
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RouteRecalcRequiredEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /**
     * 触发原因码全集（《113》§SPEC-2.1 T1/T2/T3 + 手动）：
     * <ul>
     *   <li>{@link #REASON_DEVIATE} DEVIATE_ROUTE —— T1 GPS 偏离告警（iot_alarm_record.alarm_type=3）；</li>
     *   <li>{@link #REASON_ETA} ETA_DEVIATION —— 时间偏离告警（alarm_type=5）；</li>
     *   <li>{@link #REASON_TIME_WINDOW} TIME_WINDOW —— T2 时间窗口（XXL-Job {@code routeProgressMonitorTask}
     *       扫描在途排线：已耗时 / 预计总耗时 &ge; 阈值即等价「剩余时间 &lt; (1-阈值) × 总时长」）；</li>
     *   <li>{@link #REASON_ROAD_CONDITION} ROAD_CONDITION —— T3 路网变更（占位：百度 drivingRoute
     *       未解析 roadCondition/trafficEvent，M1 调用未扩展，暂不接线，开关默认关）；</li>
     *   <li>调度手动触发不使用本事件，原因码 MANUAL 见 RouteRecalculationServiceImpl。</li>
     * </ul>
     */
    public static final String REASON_DEVIATE = "DEVIATE_ROUTE";
    public static final String REASON_ETA = "ETA_DEVIATION";
    public static final String REASON_TIME_WINDOW = "TIME_WINDOW";
    public static final String REASON_ROAD_CONDITION = "ROAD_CONDITION";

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
