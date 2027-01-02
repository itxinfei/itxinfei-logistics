package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.entity.WorkCostAllocation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * C26 精细分摊纯算法（无 Spring / DB 依赖，便于单测）。
 *
 * <p>职责：①按策略计算趟内各订单权重比例（含缺数据降级 EQUAL）；②按比例把趟成本分配到单，
 * 用<b>最大余数法（按分）</b>吸收尾差，保证同趟 Σshare_amount 与趟成本分毫不差（误差 0.00）。</p>
 *
 * <p>策略口径见《96》§SPEC-4：EQUAL 均摊；RATIO 人工比例（cost_share_config）；
 * MILEAGE/DURATION/WEIGHT/VOLUME 依赖订单级权重数据，第一版采集缺失时自动降级 EQUAL 并标注。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
public final class CostAllocationCalculator {

    private CostAllocationCalculator() {
    }

    public static final int RATIO_SCALE = 6;
    public static final int MONEY_SCALE = 2;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal RATIO_SUM_TOLERANCE = new BigDecimal("0.001");
    /** 比例转整数权重的放大倍数（6 位小数） */
    private static final long WEIGHT_SCALE = 1_000_000L;

    /** 分摊目标：一个订单（同订单多运单时 transportOrderId 取代表值），metricValue 为所选策略的订单权重原始值 */
    public record Target(Long orderId, Long transportOrderId, BigDecimal metricValue) {
    }

    /** 权重计算结果；降级时 strategy 已落为 EQUAL，degraded=true 并带原因 */
    public record WeightResult(String strategy, BigDecimal[] ratios, BigDecimal[] basisValues,
                               BigDecimal basisTotal, boolean degraded, String degradeReason) {
    }

    /** 金额分配结果（amounts 元、两位；ratios 按实际金额回算，六位） */
    public record AmountResult(BigDecimal[] amounts, BigDecimal[] ratios) {
    }

    /**
     * 计算各订单分摊比例。
     *
     * @param requested    请求/配置策略，可空（空＝EQUAL）
     * @param targets      趟内去重订单（有序）
     * @param ratioConfig  RATIO 策略的 orderId→人工比例，其余策略可空
     */
    public static WeightResult resolveWeights(String requested, List<Target> targets,
                                              Map<Long, BigDecimal> ratioConfig) {
        int n = targets.size();
        if (n == 0) {
            throw new IllegalArgumentException("趟次无关联订单，无法分摊");
        }
        String strategy = normalize(requested);
        return switch (strategy) {
            case WorkCostAllocation.STRATEGY_EQUAL -> equal(n, WorkCostAllocation.STRATEGY_EQUAL, false, null);
            case WorkCostAllocation.STRATEGY_RATIO -> ratio(targets, ratioConfig);
            case WorkCostAllocation.STRATEGY_MILEAGE,
                 WorkCostAllocation.STRATEGY_DURATION,
                 WorkCostAllocation.STRATEGY_WEIGHT,
                 WorkCostAllocation.STRATEGY_QUANTITY,
                 WorkCostAllocation.STRATEGY_VOLUME -> metric(strategy, targets);
            default -> equal(n, WorkCostAllocation.STRATEGY_EQUAL, true,
                    "未知分摊策略「" + requested + "」，降级均摊");
        };
    }

    /** 按比例分配总额（最大余数法，单位：分），保证 Σamounts == totalCost（两位小数精确）。 */
    public static AmountResult allocateAmount(BigDecimal totalCost, BigDecimal[] ratios) {
        int n = ratios.length;
        long totalCents = (totalCost == null ? BigDecimal.ZERO : totalCost)
                .setScale(MONEY_SCALE, RoundingMode.HALF_UP).multiply(HUNDRED).longValueExact();

        long[] weights = new long[n];
        long sumWeight = 0L;
        for (int i = 0; i < n; i++) {
            BigDecimal r = ratios[i] == null ? BigDecimal.ZERO : ratios[i].max(BigDecimal.ZERO);
            weights[i] = r.multiply(BigDecimal.valueOf(WEIGHT_SCALE))
                    .setScale(0, RoundingMode.HALF_UP).longValueExact();
            sumWeight += weights[i];
        }

        long[] cents = new long[n];
        if (totalCents > 0 && sumWeight > 0) {
            long[] remainder = new long[n];
            long assigned = 0L;
            for (int i = 0; i < n; i++) {
                long product = totalCents * weights[i];
                cents[i] = product / sumWeight;
                remainder[i] = product % sumWeight;
                assigned += cents[i];
            }
            long left = totalCents - assigned; // 整数除法下 0 <= left < n
            if (left > 0) {
                Integer[] order = new Integer[n];
                for (int i = 0; i < n; i++) {
                    order[i] = i;
                }
                Arrays.sort(order, (a, b) -> Long.compare(remainder[b], remainder[a]));
                int give = (int) Math.min(left, n);
                for (int k = 0; k < give; k++) {
                    cents[order[k]]++;
                }
            }
        }

        BigDecimal[] amounts = new BigDecimal[n];
        BigDecimal[] finalRatios = new BigDecimal[n];
        BigDecimal total = BigDecimal.valueOf(totalCents);
        for (int i = 0; i < n; i++) {
            amounts[i] = BigDecimal.valueOf(cents[i]).divide(HUNDRED, MONEY_SCALE, RoundingMode.HALF_UP);
            if (totalCents > 0) {
                finalRatios[i] = BigDecimal.valueOf(cents[i])
                        .divide(total, RATIO_SCALE, RoundingMode.HALF_UP);
            } else {
                finalRatios[i] = ratios[i] == null ? BigDecimal.ZERO : ratios[i];
            }
        }
        if (totalCents > 0 && n > 1) {
            BigDecimal acc = BigDecimal.ZERO;
            for (int i = 0; i < n - 1; i++) {
                acc = acc.add(finalRatios[i]);
            }
            finalRatios[n - 1] = BigDecimal.ONE.subtract(acc).setScale(RATIO_SCALE, RoundingMode.HALF_UP);
        }
        return new AmountResult(amounts, finalRatios);
    }

    private static WeightResult equal(int n, String strategy, boolean degraded, String reason) {
        BigDecimal each = BigDecimal.ONE.divide(BigDecimal.valueOf(n), RATIO_SCALE, RoundingMode.HALF_UP);
        BigDecimal[] ratios = new BigDecimal[n];
        BigDecimal acc = BigDecimal.ZERO;
        for (int i = 0; i < n - 1; i++) {
            ratios[i] = each;
            acc = acc.add(each);
        }
        ratios[n - 1] = BigDecimal.ONE.subtract(acc).setScale(RATIO_SCALE, RoundingMode.HALF_UP);
        return new WeightResult(strategy, ratios, null, BigDecimal.valueOf(n), degraded, reason);
    }

    private static WeightResult ratio(List<Target> targets, Map<Long, BigDecimal> config) {
        int n = targets.size();
        if (config == null || config.isEmpty()) {
            return equal(n, WorkCostAllocation.STRATEGY_EQUAL, true, "RATIO 人工比例未配置，降级均摊");
        }
        BigDecimal[] raw = new BigDecimal[n];
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = 0; i < n; i++) {
            Long orderId = targets.get(i).orderId();
            BigDecimal v = orderId == null ? null : config.get(orderId);
            if (v == null || v.signum() <= 0) {
                return equal(n, WorkCostAllocation.STRATEGY_EQUAL, true,
                        "RATIO 比例缺失或非正（orderId=" + orderId + "），降级均摊");
            }
            raw[i] = v;
            sum = sum.add(v);
        }
        if (sum.signum() <= 0 || sum.subtract(BigDecimal.ONE).abs().compareTo(RATIO_SUM_TOLERANCE) > 0) {
            return equal(n, WorkCostAllocation.STRATEGY_EQUAL, true,
                    "RATIO 比例合计 " + sum.toPlainString() + " 与 1 偏差过大，降级均摊");
        }
        BigDecimal[] ratios = new BigDecimal[n];
        BigDecimal acc = BigDecimal.ZERO;
        for (int i = 0; i < n - 1; i++) {
            ratios[i] = raw[i].divide(sum, RATIO_SCALE, RoundingMode.HALF_UP);
            acc = acc.add(ratios[i]);
        }
        ratios[n - 1] = BigDecimal.ONE.subtract(acc).setScale(RATIO_SCALE, RoundingMode.HALF_UP);
        return new WeightResult(WorkCostAllocation.STRATEGY_RATIO, ratios, raw, sum, false, null);
    }

    private static WeightResult metric(String strategy, List<Target> targets) {
        int n = targets.size();
        BigDecimal[] metrics = new BigDecimal[n];
        BigDecimal sum = BigDecimal.ZERO;
        boolean missing = false;
        for (int i = 0; i < n; i++) {
            BigDecimal v = targets.get(i).metricValue();
            if (v == null || v.signum() < 0) {
                missing = true;
                metrics[i] = null;
            } else {
                metrics[i] = v;
                sum = sum.add(v);
            }
        }
        if (missing || sum.signum() <= 0) {
            return equal(n, WorkCostAllocation.STRATEGY_EQUAL, true,
                    metricLabel(strategy) + "权重数据缺失或全为 0（订单级数据尚未采集），降级均摊");
        }
        BigDecimal[] ratios = new BigDecimal[n];
        BigDecimal acc = BigDecimal.ZERO;
        for (int i = 0; i < n - 1; i++) {
            ratios[i] = metrics[i].divide(sum, RATIO_SCALE, RoundingMode.HALF_UP);
            acc = acc.add(ratios[i]);
        }
        ratios[n - 1] = BigDecimal.ONE.subtract(acc).setScale(RATIO_SCALE, RoundingMode.HALF_UP);
        return new WeightResult(strategy, ratios, metrics, sum, false, null);
    }

    private static String normalize(String requested) {
        if (requested == null || requested.isBlank()) {
            return WorkCostAllocation.STRATEGY_EQUAL;
        }
        return requested.trim().toUpperCase();
    }

    private static String metricLabel(String strategy) {
        return switch (strategy) {
            case WorkCostAllocation.STRATEGY_MILEAGE -> "里程";
            case WorkCostAllocation.STRATEGY_DURATION -> "时长";
            case WorkCostAllocation.STRATEGY_WEIGHT -> "重量";
            case WorkCostAllocation.STRATEGY_VOLUME -> "体积";
            case WorkCostAllocation.STRATEGY_QUANTITY -> "件数";
            default -> "指标";
        };
    }
}
