package com.itxinfei.logistics.enums;

/**
 * 末端路线重算结论（《109》§SPEC-3 / M3 缺口 6）
 *
 * <p>与干线重算 {@link RouteRecalcStatus} 是两套口径：干线重算的产物是「待调度确认的建议」，
 * 末端重算直接改快递员手上的执行顺序，没有确认闭环（快递员可在 App 内查看，调度可手动重排）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public enum TerminalRouteStatus {

    /** 已求解并回写 route_seq/planned_arrive_time */
    SOLVED,

    /** 剩余点里带坐标的不足 2 个，无法排序（保持原顺序，不回写） */
    NOT_ENOUGH_POINTS,

    /** 求解或回写过程出错（异常已被吞并记录，不影响快递员既有顺序） */
    FAILED
}
