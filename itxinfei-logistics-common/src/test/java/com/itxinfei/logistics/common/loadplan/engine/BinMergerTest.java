package com.itxinfei.logistics.common.loadplan.engine;

import com.itxinfei.logistics.common.loadplan.constant.GoodsCategoryCode;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanBin;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanRuleConfig;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BFD 空车合并单测：阈值跳过、空车直接释放、全挪走释放、挪不动整批回滚。
 */
@DisplayName("BFD 空车合并")
class BinMergerTest {

    private static final LoadPlanRuleConfig CFG = LoadPlanRuleConfig.defaults();

    private LoadVehicleCandidate vehicle(long truckId, String load, String volume) {
        return LoadVehicleCandidate.builder()
                .truckId(truckId)
                .allowableLoad(new BigDecimal(load))
                .allowableVolume(new BigDecimal(volume))
                .build();
    }

    private LoadCargoItem item(String orderId, String weight, String volume) {
        return LoadCargoItem.builder()
                .orderId(orderId).quantity(1)
                .weight(new BigDecimal(weight)).volume(new BigDecimal(volume))
                .categoryCode(GoodsCategoryCode.GENERAL)
                .build();
    }

    /** 建车并逐件放入（add 会触发重算，装载率与生产一致）。 */
    private LoadPlanBin bin(LoadVehicleCandidate v, LoadCargoItem... items) {
        LoadPlanBin b = LoadPlanBin.builder().vehicle(v).build();
        for (LoadCargoItem it : items) {
            b.add(it, CFG);
        }
        return b;
    }

    private List<String> orderIds(LoadPlanBin b) {
        List<String> ids = new ArrayList<>();
        for (LoadCargoItem it : b.getOrders()) {
            ids.add(it.getOrderId());
        }
        return ids;
    }

    @Test
    @DisplayName("bins 为 null 或不足 2 辆：不做任何处理")
    void testNoopForNullOrSingle() {
        assertDoesNotThrow(() -> BinMerger.merge(null, CFG));
        LoadPlanBin only = bin(vehicle(1L, "1000", "10"), item("O1", "500", "1"));
        List<LoadPlanBin> bins = new ArrayList<>(List.of(only));
        BinMerger.merge(bins, CFG);
        assertEquals(1, bins.size());
        assertEquals(List.of("O1"), orderIds(bins.get(0)));
    }

    @Test
    @DisplayName("装载率 ≥ 阈值(30%) 的车不参与合并")
    void testSkipHighUtilization() {
        LoadPlanBin a = bin(vehicle(1L, "1000", "10"), item("A1", "500", "1"));
        LoadPlanBin b = bin(vehicle(2L, "1000", "10"), item("B1", "400", "2"));
        List<LoadPlanBin> bins = new ArrayList<>(List.of(a, b));
        BinMerger.merge(bins, CFG);
        assertEquals(2, bins.size());
        assertEquals(List.of("A1"), orderIds(bins.get(0)));
        assertEquals(List.of("B1"), orderIds(bins.get(1)));
    }

    @Test
    @DisplayName("无货空车（利用率 0）直接释放")
    void testRemoveEmptyBin() {
        LoadPlanBin empty = LoadPlanBin.builder().vehicle(vehicle(1L, "1000", "10"))
                .orders(new ArrayList<>()).build();
        LoadPlanBin normal = bin(vehicle(2L, "1000", "10"), item("B1", "500", "1"));
        List<LoadPlanBin> bins = new ArrayList<>(List.of(empty, normal));
        BinMerger.merge(bins, CFG);
        assertEquals(1, bins.size());
        assertEquals(2L, bins.get(0).getVehicle().getTruckId());
    }

    @Test
    @DisplayName("空车货物全部挪入他车 → 释放该车，货物合并到目标车")
    void testAllMovedReleasesCandidate() {
        // 小车装 20kg/0.2m³ → 20%；大车装 100kg/1m³ → 10%
        LoadPlanBin small = bin(vehicle(1L, "100", "1"), item("S1", "20", "0.2"));
        LoadPlanBin big = bin(vehicle(2L, "1000", "10"), item("B1", "100", "1"));
        List<LoadPlanBin> bins = new ArrayList<>(List.of(small, big));

        BinMerger.merge(bins, CFG);

        // 大车利用率更低先被处理：B1 挪不进小车（超重），原地不动；
        // 随后小车 20% 低于阈值，S1 挪入大车成功 → 小车释放
        assertEquals(1, bins.size());
        assertEquals(2L, bins.get(0).getVehicle().getTruckId());
        assertEquals(0, new BigDecimal("120").compareTo(bins.get(0).getPlannedWeight()));
        assertTrue(orderIds(bins.get(0)).containsAll(List.of("S1", "B1")));
    }

    @Test
    @DisplayName("任何一件挪不进 → 整批回滚，两车货物均不变")
    void testRollbackWhenNothingFits() {
        // A: 40kg/0.9m³，重量 4%、体积 9% → 9% < 30% 是候选
        LoadPlanBin a = bin(vehicle(1L, "1000", "10"), item("A1", "20", "0.6"), item("A2", "20", "0.6"));
        // B: 900kg/8m³ → 90% 不低于阈值，不做候选；剩余有效容积 8.5-8=0.5 < 0.6
        LoadPlanBin b = bin(vehicle(2L, "1000", "10"), item("B1", "900", "8"));
        List<LoadPlanBin> bins = new ArrayList<>(List.of(a, b));

        BinMerger.merge(bins, CFG);

        assertEquals(2, bins.size());
        assertEquals(List.of("A1", "A2"), orderIds(bins.get(0)));
        assertEquals(List.of("B1"), orderIds(bins.get(1)));
        assertEquals(0, new BigDecimal("40").compareTo(bins.get(0).getPlannedWeight()));
    }

    @Test
    @DisplayName("部分挪动后失败：回滚撤回目标车货物，候选车保持原货物不重复")
    void testRollbackAfterPartialMove() {
        // A: 40kg/0.9m³ → 9% < 30%；体积升序 A1(0.3) 先挪成功，A2(0.6) 因剩余 0.5 失败
        LoadPlanBin a = bin(vehicle(1L, "1000", "10"), item("A1", "20", "0.3"), item("A2", "20", "0.6"));
        LoadPlanBin b = bin(vehicle(2L, "1000", "10"), item("B1", "900", "8"));
        List<LoadPlanBin> bins = new ArrayList<>(List.of(a, b));

        BinMerger.merge(bins, CFG);

        // 候选车 orders 全程未被移除，回滚只需撤回目标车；再 add 回去会造成重复与重量虚高。
        assertEquals(2, bins.size());
        assertEquals(List.of("A1", "A2"), orderIds(bins.get(0)));
        assertEquals(List.of("B1"), orderIds(bins.get(1)));
        assertEquals(0, new BigDecimal("40").compareTo(bins.get(0).getPlannedWeight()));
        assertEquals(0, new BigDecimal("900").compareTo(bins.get(1).getPlannedWeight()));
    }
}
