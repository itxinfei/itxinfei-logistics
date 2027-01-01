package com.itxinfei.logistics.event;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 快递员偏离计划路线事件（《109》§SPEC-3 / M3 缺口 6）。
 *
 * <p>触发时机：netty 判定某快递员连续 N 个轨迹点到「当前末端计划走廊」的最短距离
 * 超过阈值（默认 500m），说明手上这单的执行顺序已不可信，需要重排剩余停靠点。</p>
 *
 * <p>与干线 {@link RouteRecalcRequiredEvent} 的区别：本事件只带 {@code courierId}，
 * 消费结果直接改 {@code work_pickup_dispatch_task.route_seq}（末端执行顺序，立即生效）；
 * 干线事件带 taskId/truckId，结果是机构级线路重选并等调度确认。两者不共用队列。</p>
 *
 * <p>事件标识：COURIER_ROUTE_DEVIATE；routingKey = eventType。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourierRouteDeviateEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /** 触发原因码（与 {@code ITerminalRouteService.REASON_DEVIATE} 同串） */
    public static final String REASON_COURIER_ROUTE_DEVIATE = "COURIER_ROUTE_DEVIATE";

    /** 快递员id（sys_user.id，即 work_pickup_dispatch_task.courier_id） */
    private Long courierId;

    /** 关联运输任务id（快递员轨迹可能不带，可空） */
    private Long transportTaskId;

    /** 触发原因，固定 {@link #REASON_COURIER_ROUTE_DEVIATE} */
    private String reason;

    /** 触发文案（含连续次数、距离、阈值，供排查直接看） */
    private String message;

    /** 最近一次偏离距离（米） */
    private Double deviateMeters;

    public CourierRouteDeviateEvent() {
        super("COURIER_ROUTE_DEVIATE");
    }

    public CourierRouteDeviateEvent(Long courierId, Long transportTaskId, String reason,
                                    String message, Double deviateMeters) {
        super("COURIER_ROUTE_DEVIATE");
        this.courierId = courierId;
        this.transportTaskId = transportTaskId;
        this.reason = reason;
        this.message = message;
        this.deviateMeters = deviateMeters;
    }
}
