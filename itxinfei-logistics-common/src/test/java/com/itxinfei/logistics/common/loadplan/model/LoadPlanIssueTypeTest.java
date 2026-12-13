package com.itxinfei.logistics.common.loadplan.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配载异常原因码单测：每个枚举都带非空人工提示，关键映射与设计文档一致。
 */
@DisplayName("配载异常原因码")
class LoadPlanIssueTypeTest {

    @Test
    @DisplayName("全部枚举的 guidance 非空白")
    void testAllHaveGuidance() {
        for (LoadPlanIssueType type : LoadPlanIssueType.values()) {
            assertNotNull(type.getGuidance(), type.name() + " 缺少人工提示");
            assertTrue(type.getGuidance() != null && !type.getGuidance().isBlank(),
                    type.name() + " 提示为空白");
        }
    }

    @Test
    @DisplayName("关键原因码提示与设计文档一致")
    void testKeyMappings() {
        assertEquals("补录货量后重新配载", LoadPlanIssueType.MISSING_CARGO_MEASURE.getGuidance());
        assertEquals("证件过期，禁止派单", LoadPlanIssueType.LICENSE_EXPIRED.getGuidance());
        assertEquals("待人工配载", LoadPlanIssueType.NO_FEASIBLE_VEHICLE.getGuidance());
    }

    @Test
    @DisplayName("valueOf 名称往返")
    void testValueOfRoundTrip() {
        for (LoadPlanIssueType type : LoadPlanIssueType.values()) {
            assertEquals(type, LoadPlanIssueType.valueOf(type.name()));
        }
    }
}
