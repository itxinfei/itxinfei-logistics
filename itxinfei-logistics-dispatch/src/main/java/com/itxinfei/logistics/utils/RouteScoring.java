package com.itxinfei.logistics.utils;

import com.itxinfei.logistics.entity.CacheLineEntity;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 路线方案综合评分（min-max 归一化 + 加权求和）。
 *
 * <p>纯函数、无 Spring 依赖，直接 new 或静态调用即可；相同输入必然得到相同排序结果，方便单测。</p>
 *
 * <h3>评分口径</h3>
 * 对每条线路，把四维度（distance / cost / estimatedTime / transferCount）各自 min-max 归一化到 [0,1]，
 * 然后按权重加权求和。四项都是"越小越好"，所以 min 值映射 0（最优），max 值映射 1（最差）。
 *
 * <h3>权重来源</h3>
 * 调用方传入 weights 映射，缺省按等权 0.25/0.25/0.25/0.25；任一维度未配置时，
 * 会自动把剩余权重均匀分配给已配置维度（如只配了 distance 和 transfer，各拿 0.5）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
@Slf4j
public final class RouteScoring {

    public static final String WEIGHT_DISTANCE = "distance";
    public static final String WEIGHT_COST = "cost";
    public static final String WEIGHT_TIME = "estimatedTime";
    public static final String WEIGHT_TRANSFER = "transferCount";

    /** 默认等权四维度。 */
    private static final Map<String, Double> DEFAULT_WEIGHTS = Map.of(
            WEIGHT_DISTANCE, 0.25,
            WEIGHT_COST, 0.25,
            WEIGHT_TIME, 0.25,
            WEIGHT_TRANSFER, 0.25);

    private RouteScoring() {
    }

    /**
     * 按"综合加权评分"排序返回线路。权重缺省时走等权默认值。
     *
     * @param routes 待排序线路（可为空）
     * @param weights 权重映射；null 或空表示使用等权默认值
     * @return 按综合评分升序排列的线路（分数越低越好）；原列表不会被修改
     */
    public static List<CacheLineEntity> rank(List<CacheLineEntity> routes, Map<String, Double> weights) {
        if (routes == null || routes.isEmpty()) {
            return new ArrayList<>();
        }
        Map<String, Double> resolved = resolveWeights(weights);
        log.info("[RouteScoring] 加权评分权重: {}", resolved);

        // 每个 metric 的取值边界（min/max），用于 min-max 归一化
        double[] distanceRange = range(routes, CacheLineEntity::getDistance);
        double[] costRange = range(routes, CacheLineEntity::getCost);
        int[] timeRange = rangeInt(routes, CacheLineEntity::getEstimatedTime);
        int[] transferRange = rangeInt(routes, CacheLineEntity::getTransferCount);

        List<CacheLineEntity> sorted = new ArrayList<>(routes);
        sorted.sort(Comparator.comparingDouble(r -> score(r, resolved, distanceRange, costRange, timeRange, transferRange)));
        return sorted;
    }

    /**
     * 对每条线路计算综合加权评分（四项 min-max 归一化后加权求和）。
     */
    private static double score(CacheLineEntity route,
                                Map<String, Double> weights,
                                double[] distanceRange,
                                double[] costRange,
                                int[] timeRange,
                                int[] transferRange) {
        double s = 0.0;
        s += weights.getOrDefault(WEIGHT_DISTANCE, 0.0)
                * normalize(route.getDistance() == null ? null : route.getDistance().doubleValue(), distanceRange);
        s += weights.getOrDefault(WEIGHT_COST, 0.0)
                * normalize(route.getCost() == null ? null : route.getCost().doubleValue(), costRange);
        s += weights.getOrDefault(WEIGHT_TIME, 0.0)
                * normalize(route.getEstimatedTime() == null ? null : (double) route.getEstimatedTime(),
                new double[]{timeRange[0], timeRange[1]});
        s += weights.getOrDefault(WEIGHT_TRANSFER, 0.0)
                * normalize(route.getTransferCount() == null ? null : (double) route.getTransferCount(),
                new double[]{transferRange[0], transferRange[1]});
        return s;
    }

    /**
     * min-max 归一化：val → (val - min) / (max - min)，结果落在 [0,1]。
     * 缺失（null）时取 0.5（中性，既不惩罚也不奖赏）；所有候选在该维度值相同（max==min）时也取 0.5。
     */
    private static double normalize(Double val, double[] range) {
        if (val == null) {
            return 0.5;
        }
        double min = range[0];
        double max = range[1];
        if (max <= min) {
            return 0.5;
        }
        double ratio = (val - min) / (max - min);
        if (ratio < 0.0) {
            return 0.0;
        }
        if (ratio > 1.0) {
            return 1.0;
        }
        return ratio;
    }

    private static double[] range(List<CacheLineEntity> routes, Function<CacheLineEntity, BigDecimal> extractor) {
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (CacheLineEntity r : routes) {
            BigDecimal v = extractor.apply(r);
            if (v == null) {
                continue;
            }
            double dv = v.doubleValue();
            if (dv < min) min = dv;
            if (dv > max) max = dv;
        }
        if (min == Double.POSITIVE_INFINITY) {
            // 全部为 null，兜底 [0,0]
            return new double[]{0.0, 0.0};
        }
        return new double[]{min, max};
    }

    private static int[] rangeInt(List<CacheLineEntity> routes, Function<CacheLineEntity, Integer> extractor) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (CacheLineEntity r : routes) {
            Integer v = extractor.apply(r);
            if (v == null) {
                continue;
            }
            if (v < min) min = v;
            if (v > max) max = v;
        }
        if (min == Integer.MAX_VALUE) {
            return new int[]{0, 0};
        }
        return new int[]{min, max};
    }

    /**
     * 解析权重映射：空/缺失的自动用默认等权；缺失维度按已有权重等比扩张。
     */
    private static Map<String, Double> resolveWeights(Map<String, Double> input) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (input == null || input.isEmpty()) {
            result.putAll(DEFAULT_WEIGHTS);
            return result;
        }
        for (String key : new String[]{WEIGHT_DISTANCE, WEIGHT_COST, WEIGHT_TIME, WEIGHT_TRANSFER}) {
            Double w = input.get(key);
            if (w != null && w >= 0) {
                result.put(key, w);
            }
        }
        double sum = result.values().stream().mapToDouble(Double::doubleValue).sum();
        if (result.isEmpty() || sum <= 0) {
            result.putAll(DEFAULT_WEIGHTS);
            return result;
        }
        // 归一化到和为 1.0
        result.replaceAll((k, v) -> v / sum);
        // 保留三位小数便于日志阅读
        result.replaceAll((k, v) -> BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP).doubleValue());
        return result;
    }
}
