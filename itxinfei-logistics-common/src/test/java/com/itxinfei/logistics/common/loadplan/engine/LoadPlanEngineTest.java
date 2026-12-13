package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanResult;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 确定性配载规则引擎（BFD）单测：货量完整性校验、车辆资格过滤与去重记录、
 * 超容/类别不符/车辆耗尽三类根因、最小容量选车、优先级排序、空车合并联动。
 */
@DisplayName("配载求解引擎")
class LoadPlanEngineTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 13, 10, 0);
    private static final LoadPlanRuleConfig CFG = LoadPlanRuleConfig.defaults();

    private LoadVehicleCandidate vehicle(long truckId, String load, String volume) {
        return LoadVehicleCandidate.builder()
                .truckId(truckId)
                .truckStatus(1)
                .onlineStatus(1)
                .driverId(10L)
                .driverStatus(1)
                .occupied(false)
                .allowableLoad(new BigDecimal(load))
                .allowableVolume(new BigDecimal(volume))
                .departureTime(NOW.plusHours(2))
                .build();
    }

    /** 普通货、优先级 0、同时效。 */
    private LoadCargoItem item(String orderId, String weight, String volume) {
        return LoadCargoItem.builder()
                .orderId(orderId).quantity(1)
                .weight(new BigDecimal(weight)).volume(new BigDecimal(volume))
                .categoryCode(GoodsCategoryCode.GENERAL).priority(0)
                .estimatedArrivalTime(NOW.plusHours(1))
                .build();
    }

    /** 可指定优先级（用于验证排序）。 */
    private LoadCargoItem itemWithPriority(String orderId, String weight, String volume, int priority) {
        LoadCargoItem it = item(orderId, weight, volume);
        it.setPriority(priority);
        return it;
    }

    @Test
    @DisplayName("空输入：方案为空且可行；LoadPlanResult.empty() 可行")
    void testEmptyInput() {
        LoadPlanResult result = new LoadPlanEngine().solve(List.of(), List.of(), CFG, NOW);
        assertTrue(result.getBins().isEmpty());
        assertTrue(result.getIssues().isEmpty());
        assertEquals(0, result.getUnassignedCount());
        assertTrue(result.isFeasible());

        assertTrue(LoadPlanResult.empty().isFeasible());
    }

    @Test
    @DisplayName("货量缺失/不合法：记 MISSING_CARGO_MEASURE，不参与配载且方案不可行")
    void testMeasureIncomplete() {
        LoadCargoItem noQty = LoadCargoItem.builder().orderId("Q1").weight(new BigDecimal("10"))
                .volume(new BigDecimal("1")).build();
        LoadCargoItem zeroWeight = LoadCargoItem.builder().orderId("Q2").quantity(1)
                .weight(BigDecimal.ZERO).volume(new BigDecimal("1")).build();
        LoadCargoItem negativeVolume = LoadCargoItem.builder().orderId("Q3").quantity(1)
                .weight(new BigDecimal("10")).volume(new BigDecimal("-1")).build();
        LoadCargoItem good = item("OK1", "100", "1");

        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(noQty, zeroWeight, negativeVolume, good),
                List.of(vehicle(1L, "1000", "10")), CFG, NOW);

        assertEquals(3, result.getIssues().stream()
                .filter(i -> i.getType() == LoadPlanIssueType.MISSING_CARGO_MEASURE).count());
        assertEquals(1, result.getBins().size());
        assertEquals(0, result.getUnassignedCount());
        assertFalse(result.isFeasible());
    }

    @Test
    @DisplayName("不合格车辆：同 truckId 只记一次；无合格车时订单记 NO_FEASIBLE_VEHICLE")
    void testIneligibleVehicleDedupAndNoFeasible() {
        LoadVehicleCandidate v1 = vehicle(1L, "1000", "10");
        v1.setTruckStatus(0);
        LoadVehicleCandidate v2 = vehicle(1L, "1000", "10");
        v2.setTruckStatus(0);

        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(item("O1", "10", "1")), List.of(v1, v2), CFG, NOW);

        assertEquals(1, result.getIssues().stream()
                .filter(i -> i.getType() == LoadPlanIssueType.TRUCK_DISABLED).count());
        assertEquals(1, result.getIssues().stream()
                .filter(i -> i.getType() == LoadPlanIssueType.NO_FEASIBLE_VEHICLE).count());
        assertTrue(result.getIssues().stream()
                .anyMatch(i -> i.getMessage() != null && i.getMessage().contains("无可用车辆")));
        assertTrue(result.getBins().isEmpty());
        assertEquals(1, result.getUnassignedCount());
        assertFalse(result.isFeasible());
    }

    @Test
    @DisplayName("既有车装得下则复用，不新开车（BFD 最佳适应）")
    void testReuseExistingBin() {
        LoadVehicleCandidate v = vehicle(1L, "1000", "10");
        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(item("O1", "300", "3"), item("O2", "300", "3")),
                List.of(v), CFG, NOW);

        assertEquals(1, result.getBins().size());
        assertEquals(2, result.getBins().get(0).getOrders().size());
        assertEquals(0, new BigDecimal("600").compareTo(result.getBins().get(0).getPlannedWeight()));
        assertTrue(result.isFeasible());
        assertTrue(result.getIssues().isEmpty());
    }

    @Test
    @DisplayName("单票超过所有候选车有效容量 → OVERSIZE_SINGLE_ORDER")
    void testOversizeSingleOrder() {
        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(item("BIG", "500", "1")),
                List.of(vehicle(1L, "100", "1")), CFG, NOW);

        assertEquals(1, result.getIssues().size());
        assertEquals(LoadPlanIssueType.OVERSIZE_SINGLE_ORDER, result.getIssues().get(0).getType());
        assertTrue(result.getIssues().get(0).getMessage().contains("超过所有候选车有效容量"));
        assertEquals(1, result.getUnassignedCount());
        assertFalse(result.isFeasible());
    }

    @Test
    @DisplayName("容量够但类别无资格 → NO_FEASIBLE_VEHICLE（类别原因文案）")
    void testCategoryNotAllowed() {
        LoadVehicleCandidate v = vehicle(1L, "1000", "10");
        v.setAllowedCategories(Set.of(GoodsCategoryCode.FRESH));
        LoadCargoItem hazardous = item("HZ", "10", "1");
        hazardous.setCategoryCode(GoodsCategoryCode.HAZARDOUS);

        LoadPlanResult result = new LoadPlanEngine().solve(List.of(hazardous), List.of(v), CFG, NOW);

        assertEquals(1, result.getIssues().size());
        assertEquals(LoadPlanIssueType.NO_FEASIBLE_VEHICLE, result.getIssues().get(0).getType());
        assertTrue(result.getIssues().get(0).getMessage().contains("allowedCategories"));
        assertEquals(1, result.getUnassignedCount());
    }

    @Test
    @DisplayName("多车可装时选有效容量最小的新车（避免大马拉小车）")
    void testChooseSmallestVehicle() {
        LoadVehicleCandidate big = vehicle(1L, "1000", "10");
        LoadVehicleCandidate small = vehicle(2L, "200", "2");

        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(item("O1", "100", "1")), List.of(big, small), CFG, NOW);

        assertEquals(1, result.getBins().size());
        assertEquals(2L, result.getBins().get(0).getVehicle().getTruckId());
        assertTrue(result.isFeasible());
    }

    @Test
    @DisplayName("唯一车被前单占用后，后单记 NO_FEASIBLE_VEHICLE（已被本批次占用）")
    void testVehicleExhaustedByEarlierOrder() {
        // V1 有效载重 196，只装得下一件 100kg；两单按 orderId 升序 A1 先
        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(item("A1", "100", "1"), item("A2", "100", "1")),
                List.of(vehicle(1L, "200", "2")), CFG, NOW);

        assertEquals(1, result.getBins().size());
        assertEquals("A1", result.getBins().get(0).getOrders().get(0).getOrderId());
        assertEquals(1, result.getIssues().size());
        assertEquals(LoadPlanIssueType.NO_FEASIBLE_VEHICLE, result.getIssues().get(0).getType());
        assertTrue(result.getIssues().get(0).getMessage().contains("均已被本批次占用"));
        assertEquals(1, result.getUnassignedCount());
    }

    @Test
    @DisplayName("优先级高者先拿唯一车，低优先级落选")
    void testPriorityDecidesAllocation() {
        LoadCargoItem low = itemWithPriority("L", "100", "1", 0);
        LoadCargoItem high = itemWithPriority("H", "100", "1", 9);

        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(low, high), List.of(vehicle(1L, "200", "2")), CFG, NOW);

        assertEquals(1, result.getBins().size());
        assertEquals("H", result.getBins().get(0).getOrders().get(0).getOrderId());
        assertEquals(1, result.getIssues().size());
        assertEquals("L", result.getIssues().get(0).getOrderId());
    }

    @Test
    @DisplayName("端到端：低装载率车货物合并后释放，只保留一辆")
    void testMergeReleasesTruckEndToEnd() {
        // 小件优先级高先拿最小车 V1；大件随后只能上 V2；V1 装载率 20% 被合并释放
        LoadCargoItem small = itemWithPriority("S", "20", "0.2", 9);
        LoadCargoItem big = itemWithPriority("B", "100", "1", 0);

        LoadPlanResult result = new LoadPlanEngine().solve(
                List.of(small, big),
                List.of(vehicle(1L, "100", "1"), vehicle(2L, "1000", "10")), CFG, NOW);

        assertEquals(1, result.getBins().size());
        assertEquals(2L, result.getBins().get(0).getVehicle().getTruckId());
        assertEquals(2, result.getBins().get(0).getOrders().size());
        assertNotNull(result.getBins().get(0).getLoadingStatus());
        assertTrue(result.isFeasible());
    }
}
