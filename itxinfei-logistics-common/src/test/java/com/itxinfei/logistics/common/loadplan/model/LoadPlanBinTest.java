package com.itxinfei.logistics.common.loadplan.model;

import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配载箱单测：canFit 三重硬约束（容量 / 车辆类别资格 / 同车混装兼容）、
 * add + recalculate 的件数/重量/体积/利用率/装载状态重算。
 *
 * <p>容量口径：有效载重 = 准载 × 0.98，有效容积 = 准载 × 0.85（默认配置）。</p>
 */
@DisplayName("配载箱")
class LoadPlanBinTest {

    private static LoadVehicleCandidate vehicle() {
        return LoadVehicleCandidate.builder()
                .truckId(1L)
                .allowableLoad(new BigDecimal("1000"))
                .allowableVolume(new BigDecimal("10"))
                .build();
    }

    private static LoadCargoItem item(String orderId, int qty, String weight, String volume, String category) {
        return LoadCargoItem.builder()
                .orderId(orderId)
                .quantity(qty)
                .weight(new BigDecimal(weight))
                .volume(new BigDecimal(volume))
                .categoryCode(category)
                .build();
    }

    @Test
    @DisplayName("有效载重 = 准载×0.98，超重即不可装")
    void canFitRejectsByEffectiveWeight() {
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(vehicle()).build();

        // 980 = 1000×0.98，981 越界
        assertTrue(bin.canFit(item("A", 1, "980", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
        assertFalse(bin.canFit(item("B", 1, "981", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("有效容积 = 准载×0.85，超体积即不可装")
    void canFitRejectsByEffectiveVolume() {
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(vehicle()).build();

        // 8.5 = 10×0.85，8.51 越界
        assertTrue(bin.canFit(item("A", 1, "1", "8.5", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
        assertFalse(bin.canFit(item("B", 1, "1", "8.51", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("车辆未配置类别约束时放行；配置后特殊类别必须被包含")
    void canFitByVehicleCategoryAllowance() {
        LoadVehicleCandidate unrestricted = LoadVehicleCandidate.builder()
                .truckId(2L).allowableLoad(new BigDecimal("1000")).allowableVolume(new BigDecimal("10")).build();
        assertTrue(LoadPlanBin.builder().vehicle(unrestricted).build()
                .canFit(item("A", 1, "1", "1", GoodsCategoryCode.HAZARDOUS), LoadPlanRuleConfig.defaults()));

        LoadVehicleCandidate refrigeratedOnly = LoadVehicleCandidate.builder()
                .truckId(3L).allowableLoad(new BigDecimal("1000")).allowableVolume(new BigDecimal("10"))
                .allowedCategories(Set.of(GoodsCategoryCode.REFRIGERATED))
                .build();
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(refrigeratedOnly).build();

        assertTrue(bin.canFit(item("B", 1, "1", "1", GoodsCategoryCode.REFRIGERATED), LoadPlanRuleConfig.defaults()));
        assertFalse(bin.canFit(item("C", 1, "1", "1", GoodsCategoryCode.HAZARDOUS), LoadPlanRuleConfig.defaults()));
        // 通用货通配所有车
        assertTrue(bin.canFit(item("D", 1, "1", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("剩余容量随已装货递减")
    void canFitConsumesRemainingCapacity() {
        LoadPlanBin bin = LoadPlanBin.builder()
                .vehicle(LoadVehicleCandidate.builder()
                        .truckId(4L)
                        .allowableLoad(new BigDecimal("1000"))
                        .allowableVolume(new BigDecimal("100"))
                        .build())
                .plannedWeight(new BigDecimal("900"))
                .plannedVolume(new BigDecimal("1"))
                .build();

        // 剩余有效载重 980-900=80
        assertTrue(bin.canFit(item("A", 1, "80", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
        assertFalse(bin.canFit(item("B", 1, "80.01", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("同车混装：特殊类别互斥、同类可叠装、GENERAL/null 通配")
    void mixedCategoryCompatibility() {
        LoadVehicleCandidate vehicle = LoadVehicleCandidate.builder()
                .truckId(5L)
                .allowableLoad(new BigDecimal("10000"))
                .allowableVolume(new BigDecimal("100"))
                .allowedCategories(Set.of(GoodsCategoryCode.REFRIGERATED, GoodsCategoryCode.FRESH))
                .build();
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(vehicle).build();

        bin.add(item("R1", 1, "10", "1", GoodsCategoryCode.REFRIGERATED), LoadPlanRuleConfig.defaults());

        // 不同特殊类别 → 互斥
        assertFalse(bin.canFit(item("F1", 1, "10", "1", GoodsCategoryCode.FRESH), LoadPlanRuleConfig.defaults()));
        // 同类别 → 允许
        assertTrue(bin.canFit(item("R2", 1, "10", "1", GoodsCategoryCode.REFRIGERATED), LoadPlanRuleConfig.defaults()));
        // 通用货 → 通配
        assertTrue(bin.canFit(item("G1", 1, "10", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults()));
        assertTrue(bin.canFit(item("N1", 1, "10", "1", null), LoadPlanRuleConfig.defaults()));
    }

    @Test
    @DisplayName("recalculate 汇总件数/重量/体积并按原始准载算利用率与装载状态")
    void recalculateAggregatesAndLoadingStatus() {
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(vehicle()).build();
        bin.add(item("A", 2, "300", "2", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults());
        bin.add(item("B", 3, "200", "1", GoodsCategoryCode.GENERAL), LoadPlanRuleConfig.defaults());

        assertEquals(5, bin.getPlannedQuantity());
        assertEquals(new BigDecimal("500"), bin.getPlannedWeight());
        assertEquals(new BigDecimal("3"), bin.getPlannedVolume());
        // 利用率按原始准载（非安全系数折算值）：50%
        assertEquals(new BigDecimal("50.00"), bin.getWeightUtilization());
        assertEquals(new BigDecimal("30.00"), bin.getVolumeUtilization());
        // 50 < 阈值 90 → 半载
        assertEquals(2, bin.getLoadingStatus());
    }

    @Test
    @DisplayName("达到满载阈值记 3，空箱记 1")
    void loadingStatusThresholdAndEmpty() {
        LoadPlanRuleConfig strict = LoadPlanRuleConfig.builder().fullThresholdPercent(40).build();
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(vehicle()).build();
        bin.add(item("A", 1, "500", "1", GoodsCategoryCode.GENERAL), strict);
        // 50% ≥ 40% → 满载
        assertEquals(3, bin.getLoadingStatus());

        LoadPlanBin empty = LoadPlanBin.builder().vehicle(vehicle()).build();
        empty.recalculate(LoadPlanRuleConfig.defaults());
        assertEquals(0, empty.getPlannedQuantity());
        assertEquals(1, empty.getLoadingStatus());
    }

    @Test
    @DisplayName("builder 不丢空 orders 列表（@Builder.Default）")
    void builderKeepsEmptyOrders() {
        LoadPlanBin bin = LoadPlanBin.builder().vehicle(vehicle()).build();
        assertEquals(List.of(), bin.getOrders());
    }
}
