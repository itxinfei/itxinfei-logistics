package com.itxinfei.logistics.event;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * 路线重算已生效事件（M3《113》§SPEC-3 / §SPEC-3.2.1 Step 5）
 *
 * <p>触发时机：排线的路线建议被确认（调度手动确认或超过确认窗口自动生效），
 * line_id 已切换、route_version 已递增。</p>
 *
 * <p>用途：web-manager 消费后向管理端 SSE 推 {@code route_updated} 帧，
 * 调度大屏上提示「该排线已改道，新线路版本 N」。</p>
 *
 * <p>发布走 dispatch outbox（D13 口径）：{@code eventId} 用于幂等，
 * {@code eventType} = {@code ROUTE_RECALCULATED} = MQ routingKey。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RouteRecalculatedEvent extends DomainEvent {

    private static final long serialVersionUID = 1L;

    /** 事件标识（= MQ routingKey） */
    public static final String EVENT_TYPE = "ROUTE_RECALCULATED";

    /** 排线id */
    private Long routePlanId;

    /** 排线编号（展示用） */
    private String planNo;

    /** 生效后的路线版本号 */
    private Integer routeVersion;

    /** 原线路id */
    private Long oldLineId;

    /** 新生效线路id */
    private Long newLineId;

    /** 原线路里程(km) */
    private BigDecimal oldDistance;

    /** 新线路里程(km) */
    private BigDecimal newDistance;

    /** 触发原因 DEVIATE_ROUTE / ETA_DEVIATION / MANUAL */
    private String reason;

    /** 触发方 SYSTEM / DISPATCHER */
    private String triggeredBy;

    public RouteRecalculatedEvent() {
        super(EVENT_TYPE);
    }
}
