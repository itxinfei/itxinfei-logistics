package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.entity.WorkCostAllocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C26 分摊纯算法单测：六策略权重、缺数据/非法比例降级、最大余数法尾差不变量。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
class CostAllocationCalculatorTest {

    private static BigDecimal money(String s) {
        return new BigDecimal(s);
    }

    /** 构造 n 个订单，orderId = 1001..100n，metric 全 null（模拟订单级权重未采集）。 */
    private List<CostAllocationCalculator.Target> targets(int n) {
        List<CostAllocationCalculator.Target> list = new ArrayList<>();
        for (long i = 1; i <= n; i++) {
            list.add(new CostAllocationCalculator.Target(1000 + i, 2000 + i, null));
        }
        return list;
    }

    private void assertSum(CostAllocationCalculator.AmountResult ar, String expectedTotal) {
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal amount : ar.amounts()) {
            assertTrue(amount.signum() >= 0, "分摊金额不能为负");
            sum = sum.add(amount);
        }
        assertEquals(0, sum.compareTo(money(expectedTotal)),
                "同趟分摊合计必须精确等于趟成本，期望 " + expectedTotal + " 实际 " + sum);
    }

    @Test
    @DisplayName("EQUAL 三单分 100：33.33/33.33/33.34，合计分毫不差")
    void equal_threeOrders_centAccurate() {
        CostAllocationCalculator.WeightResult wr =
                CostAllocationCalculator.resolveWeights("EQUAL", targets(3), null);
        assertEquals(WorkCostAllocation.STRATEGY_EQUAL, wr.strategy());
        assertFalse(wr.degraded());

        CostAllocationCalculator.AmountResult ar =
                CostAllocationCalculator.allocateAmount(money("100.00"), wr.ratios());
        assertEquals(0, ar.amounts()[0].compareTo(money("33.33")));
        assertEquals(0, ar.amounts()[1].compareTo(money("33.33")));
        assertEquals(0, ar.amounts()[2].compareTo(money("33.34")));
        assertSum(ar, "100.00");
    }

    @Test
    @DisplayName("RATIO 0.5/0.3/0.2 分 100：50/30/20")
    void ratio_valid() {
        Map<Long, BigDecimal> cfg = Map.of(
                1001L, money("0.5"), 1002L, money("0.3"), 1003L, money("0.2"));
        CostAllocationCalculator.WeightResult wr =
                CostAllocationCalculator.resolveWeights("RATIO", targets(3), cfg);
        assertEquals(WorkCostAllocation.STRATEGY_RATIO, wr.strategy());
        assertFalse(wr.degraded());

        CostAllocationCalculator.AmountResult ar =
                CostAllocationCalculator.allocateAmount(money("100.00"), wr.ratios());
        assertEquals(0, ar.amounts()[0].compareTo(money("50.00")));
        assertEquals(0, ar.amounts()[1].compareTo(money("30.00")));
        assertEquals(0, ar.amounts()[2].compareTo(money("20.00")));
        assertSum(ar, "100.00");
    }

    @Test
    @DisplayName("RATIO 缺单比例 → 降级 EQUAL 且标注原因，金额仍合计 100")
    void ratio_missing_degrades() {
        Map<Long, BigDecimal> cfg = Map.of(1001L, money("0.5"), 1002L, money("0.3"));
        CostAllocationCalculator.WeightResult wr =
                CostAllocationCalculator.resolveWeights("RATIO", targets(3), cfg);
        assertEquals(WorkCostAllocation.STRATEGY_EQUAL, wr.strategy());
        assertTrue(wr.degraded());
        assertTrue(wr.degradeReason() != null && wr.degradeReason().contains("RATIO"));

        CostAllocationCalculator.AmountResult ar =
                CostAllocationCalculator.allocateAmount(money("100.00"), wr.ratios());
        assertSum(ar, "100.00");
    }

    @Test
    @DisplayName("RATIO 合计偏离 1 过大 → 降级 EQUAL")
    void ratio_sumInvalid_degrades() {
        Map<Long, BigDecimal> cfg = Map.of(
                1001L, money("0.5"), 1002L, money("0.1"), 1003L, money("0.1"));
        CostAllocationCalculator.WeightResult wr =
                CostAllocationCalculator.resolveWeights("RATIO", targets(3), cfg);
        assertEquals(WorkCostAllocation.STRATEGY_EQUAL, wr.strategy());
        assertTrue(wr.degraded());
    }

    @Test
    @DisplayName("里程/时长/重量/体积：有订单权重时按比例算（100:300 → 25%:75%）")
    void metric_withValues() {
        List<CostAllocationCalculator.Target> mt = List.of(
                new CostAllocationCalculator.Target(1L, 11L, money("100")),
                new CostAllocationCalculator.Target(2L, 12L, money("300")));
        for (String strategy : List.of("MILEAGE", "DURATION", "WEIGHT", "VOLUME")) {
            CostAllocationCalculator.WeightResult wr =
                    CostAllocationCalculator.resolveWeights(strategy, mt, null);
            assertEquals(strategy, wr.strategy(), strategy + " 不应降级");
            assertFalse(wr.degraded(), strategy + " 不应标记降级");
            assertEquals(0, wr.ratios()[0].compareTo(money("0.250000")));
            assertEquals(0, wr.ratios()[1].compareTo(money("0.750000")));

            CostAllocationCalculator.AmountResult ar =
                    CostAllocationCalculator.allocateAmount(money("80.00"), wr.ratios());
            assertEquals(0, ar.amounts()[0].compareTo(money("20.00")));
            assertEquals(0, ar.amounts()[1].compareTo(money("60.00")));
            assertSum(ar, "80.00");
        }
    }

    @Test
    @DisplayName("里程等指标缺数据 → 自动降级 EQUAL 并带中文原因")
    void metric_missing_degrades() {
        for (String strategy : List.of("MILEAGE", "DURATION", "WEIGHT", "VOLUME")) {
            CostAllocationCalculator.WeightResult wr =
                    CostAllocationCalculator.resolveWeights(strategy, targets(2), null);
            assertEquals(WorkCostAllocation.STRATEGY_EQUAL, wr.strategy());
            assertTrue(wr.degraded(), strategy + " 缺数据应降级");
            assertTrue(wr.degradeReason() != null && !wr.degradeReason().isBlank());
        }
    }

    @Test
    @DisplayName("未知策略与空策略：空＝EQUAL，非法值降级 EQUAL")
    void unknownOrBlankStrategy() {
        assertEquals(WorkCostAllocation.STRATEGY_EQUAL,
                CostAllocationCalculator.resolveWeights(null, targets(2), null).strategy());
        CostAllocationCalculator.WeightResult bad =
                CostAllocationCalculator.resolveWeights("WAT", targets(2), null);
        assertEquals(WorkCostAllocation.STRATEGY_EQUAL, bad.strategy());
        assertTrue(bad.degraded());
    }

    @Test
    @DisplayName("尾差不变量：多总额 × 1~7 单，合计恒等于趟成本且每单非负")
    void allocateAmount_sumInvariant() {
        String[] totals = {"0.00", "0.01", "0.10", "99.99", "100.00", "12345.67"};
        for (String total : totals) {
            for (int n = 1; n <= 7; n++) {
                CostAllocationCalculator.WeightResult wr =
                        CostAllocationCalculator.resolveWeights("EQUAL", targets(n), null);
                CostAllocationCalculator.AmountResult ar =
                        CostAllocationCalculator.allocateAmount(money(total), wr.ratios());
                assertSum(ar, total);
            }
        }
    }
}
