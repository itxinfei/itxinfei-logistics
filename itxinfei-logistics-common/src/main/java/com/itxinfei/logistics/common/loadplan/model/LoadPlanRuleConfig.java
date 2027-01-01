package com.itxinfei.logistics.common.loadplan.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * 配载硬约束配置（《77》§5.2）
 *
 * <p>默认值即《77》§5.2 指定值；生产由动态配置覆盖，禁止在调用处写死字面量。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadPlanRuleConfig {

    /**
     * 重量安全系数，申报重量不得超过准载重量 × 系数
     */
    @Builder.Default
    private BigDecimal weightSafetyFactor = new BigDecimal("0.98");

    /**
     * 零担异形货可装载体积系数，预留操作空间
     */
    @Builder.Default
    private BigDecimal volumeFillFactor = new BigDecimal("0.85");

    /**
     * 重量或体积利用率达到该值显示满载（%）
     */
    @Builder.Default
    private Integer fullThresholdPercent = 90;

    /**
     * 确认配载时距计划发车的最小准备时间（分钟）
     */
    @Builder.Default
    private Integer minDepartureLeadMinutes = 30;

    /**
     * 自动调度中是否自动确认可行方案
     */
    @Builder.Default
    private Boolean autoConfirm = Boolean.TRUE;

    /**
     * P2-⑧ 时间窗软约束缓冲（分钟）：maxArrival = departure + estimatedTravel + softBuffer。
     * <p>默认 60 分钟（同城物流常见容忍窗口）；0 表示"准点到达"，负数表示硬 deadline（不可迟到）。</p>
     */
    @Builder.Default
    private Integer timeWindowSoftBufferMinutes = 60;

    /**
     * 取《77》§5.2 默认配置
     */
    public static LoadPlanRuleConfig defaults() {
        return LoadPlanRuleConfig.builder().build();
    }
}
