package com.itxinfei.logistics.common.loadplan.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 配载硬约束配置单测：defaults() 与 builder 的《77》§5.2 默认值。
 */
@DisplayName("配载硬约束配置")
class LoadPlanRuleConfigTest {

    @Test
    @DisplayName("defaults() 取规定默认值")
    void defaults() {
        LoadPlanRuleConfig config = LoadPlanRuleConfig.defaults();

        assertEquals(new BigDecimal("0.98"), config.getWeightSafetyFactor());
        assertEquals(new BigDecimal("0.85"), config.getVolumeFillFactor());
        assertEquals(90, config.getFullThresholdPercent());
        assertEquals(30, config.getMinDepartureLeadMinutes());
        assertEquals(Boolean.TRUE, config.getAutoConfirm());
        assertEquals(60, config.getTimeWindowSoftBufferMinutes());
    }

    @Test
    @DisplayName("builder 不丢 @Builder.Default 默认值")
    void builderKeepsDefaults() {
        LoadPlanRuleConfig config = LoadPlanRuleConfig.builder().build();
        assertEquals(new BigDecimal("0.98"), config.getWeightSafetyFactor());
        assertEquals(new BigDecimal("0.85"), config.getVolumeFillFactor());
        assertEquals(90, config.getFullThresholdPercent());
    }

    @Test
    @DisplayName("setter/构造覆盖默认值")
    void overrideDefaults() {
        LoadPlanRuleConfig config = LoadPlanRuleConfig.builder()
                .weightSafetyFactor(new BigDecimal("0.9"))
                .fullThresholdPercent(80)
                .autoConfirm(Boolean.FALSE)
                .build();

        assertEquals(new BigDecimal("0.9"), config.getWeightSafetyFactor());
        assertEquals(80, config.getFullThresholdPercent());
        assertEquals(Boolean.FALSE, config.getAutoConfirm());
        // 未覆盖项保持默认
        assertNotEquals(0, config.getMinDepartureLeadMinutes());
    }
}
