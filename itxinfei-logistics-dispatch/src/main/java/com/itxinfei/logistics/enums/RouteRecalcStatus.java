package com.itxinfei.logistics.enums;

/**
 * 路径重算结果状态（M3，《113》§SPEC-2/§SPEC-3）
 *
 * <p>用于回答「这次触发到底发生了什么」，也是调度端与运维排查的口径：
 * 触发量、采纳量、驳回量、频控拦截量都按本枚举统计（对应《113》§5.1 指标）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public enum RouteRecalcStatus {

    /** 已生成更优建议，写入排线 pending_*，等调度确认（确认窗口内可驳回，超时自动生效） */
    PENDING,

    /** 告警关联不到在途排线（任务/车辆都没有匹配），跳过 */
    NO_PLAN,

    /** 手动触发时排线不在「已指派」态（未上路，不需要重算） */
    NOT_ASSIGNED,

    /** 同一排线在频控窗口内已重算过，本次丢弃 */
    RATE_LIMITED,

    /** 有候选线路但都不优于当前线路（未达接受阈值），放弃 */
    NOT_IMPROVED,

    /** 起终点机构下没有别的可选直达线路 */
    NO_CANDIDATE,

    /** 数据不足（排线缺起终点/当前线路不存在），无法比较 */
    INVALID
}
