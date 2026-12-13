package com.itxinfei.logistics.common.loadplan.constant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P2-⑤ 货物类别硬约束判定（唯一真源 CategoryRule）单测。
 */
@DisplayName("货物类别硬约束判定")
class CategoryRuleTest {

    @Test
    @DisplayName("车辆未配置约束（null/空集合）→ 放行所有")
    void testVehicleUnconfiguredAllowed() {
        assertTrue(CategoryRule.isAllowed(null, GoodsCategoryCode.HAZARDOUS));
        assertTrue(CategoryRule.isAllowed(Set.of(), GoodsCategoryCode.HAZARDOUS));
    }

    @Test
    @DisplayName("货物 categoryCode 为 null / GENERAL → 通配所有车")
    void testGeneralCargoWildcard() {
        Set<String> onlyHazmat = Set.of(GoodsCategoryCode.HAZARDOUS);
        assertTrue(CategoryRule.isAllowed(onlyHazmat, null));
        assertTrue(CategoryRule.isAllowed(onlyHazmat, GoodsCategoryCode.GENERAL));
    }

    @Test
    @DisplayName("配置精确匹配：包含放行、不包含拒绝")
    void testExactMatch() {
        Set<String> allowed = Set.of(GoodsCategoryCode.HAZARDOUS, GoodsCategoryCode.REFRIGERATED);
        assertTrue(CategoryRule.isAllowed(allowed, GoodsCategoryCode.HAZARDOUS));
        assertTrue(CategoryRule.isAllowed(allowed, GoodsCategoryCode.REFRIGERATED));
        assertFalse(CategoryRule.isAllowed(allowed, GoodsCategoryCode.FRESH));
    }
}
