package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 自提点核销统计（A-6 /《108》§3.4）
 *
 * <p>口径：周期内按 {@code pickup_arrive_time} 归入到件；核销以 {@code pickup_verify_time} 非空为准，
 * 代取以 {@code pickup_verify_method='PROXY'} 为准。比率分母为 0 时返回 0，不抛异常。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-28
 */
@Data
public class OutletStatsDTO {

    /**
     * 自提点组织ID（String 遗留口径）
     */
    private String orgId;

    /**
     * 统计周期起（含）
     */
    private LocalDateTime startTime;

    /**
     * 统计周期止（不含）
     */
    private LocalDateTime endTime;

    /**
     * 到件数
     */
    private Long arrivedCount;

    /**
     * 已核销数
     */
    private Long verifiedCount;

    /**
     * 网点核销率（0~1）
     */
    private Double verifyRate;

    /**
     * 代取核销数
     */
    private Long proxyVerifiedCount;

    /**
     * 代取占比（0~1）
     */
    private Double proxyRatio;

    /**
     * 平均取件时长（分钟，入库→核销；无核销样本时为 0）
     */
    private Double avgPickupMinutes;

    /**
     * 7 天未取数
     */
    private Long overdue7dCount;

    /**
     * 未取件预警占比（0~1）
     */
    private Double overdue7dRatio;
}
