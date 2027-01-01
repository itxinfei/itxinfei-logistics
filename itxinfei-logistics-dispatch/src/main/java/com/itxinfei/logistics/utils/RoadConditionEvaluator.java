package com.itxinfei.logistics.utils;

import com.itxinfei.logistics.common.geo.DrivingRoute;

/**
 * 路况触发判定（M3《113》§SPEC-2.1 T3：路网/拥堵）。
 *
 * <p><b>口径边界（重要）</b>：本判定只回答「这条路现在是不是明显变差了，值得让系统去评估换线」，
 * 不回答「怎么绕开这段堵」。真正改线仍是干线既有口径 A——同一对起终点机构下重选一条直达线路，
 * 由 {@code RouteRecalculationService} 按距离/耗时阈值决定换不换；本判定与「原地避堵绕行」不等价。</p>
 *
 * <p><b>未知不等于畅通</b>：百度未返回路况字段时 {@code worstTrafficLevel} 为 null，一律判「不触发」。
 * 降级直线（{@code isFallback=true}）不含任何路况信息，同样不触发。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public final class RoadConditionEvaluator {

    /** 默认拥堵阈值：>=3 视为「拥堵」（1 畅通 / 2 缓行 / 3 拥堵 / 4 严重拥堵） */
    public static final int DEFAULT_CONGESTED_LEVEL = 3;

    private RoadConditionEvaluator() {
    }

    /**
     * 判定结论。
     *
     * @param triggered 是否值得触发一次重算评估
     * @param message   证据描述（写日志与 Job 回执，含拥堵等级/事件摘要）
     */
    public record Verdict(boolean triggered, String message) {

        public static Verdict no(String message) {
            return new Verdict(false, message);
        }

        public static Verdict yes(String message) {
            return new Verdict(true, message);
        }
    }

    /**
     * 纯函数判定，供扫描任务与单测共用同一口径。
     *
     * @param route         百度驾车路线结果（可空）
     * @param congestedLevel 拥堵阈值（1~4），<=0 回落 {@link #DEFAULT_CONGESTED_LEVEL}
     */
    public static Verdict evaluate(DrivingRoute route, int congestedLevel) {
        if (route == null) {
            return Verdict.no("无路线数据（AK 未配置/百度不可达/坐标缺失）");
        }
        if (Boolean.TRUE.equals(route.getIsFallback())) {
            // 降级直线是几何近似，没有实时路况；据此触发等于凭空改线
            return Verdict.no("降级直线不含路况，不触发");
        }
        int threshold = congestedLevel > 0 && congestedLevel <= 4 ? congestedLevel : DEFAULT_CONGESTED_LEVEL;
        Integer level = route.getWorstTrafficLevel();
        if (level != null && level >= threshold) {
            return Verdict.yes("最拥堵等级 " + level + "（阈值 " + threshold + "）"
                    + (hasText(route.getTrafficSummary()) ? "：" + route.getTrafficSummary() : ""));
        }
        if (Boolean.TRUE.equals(route.getTrafficEvent())) {
            return Verdict.yes("存在交通事件"
                    + (hasText(route.getTrafficSummary()) ? "：" + route.getTrafficSummary() : "（封路/施工/管制等）"));
        }
        if (level == null) {
            return Verdict.no("百度未返回路况字段，按未知处理不触发");
        }
        return Verdict.no("路况正常（最拥堵等级 " + level + "，阈值 " + threshold + "）");
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank();
    }
}
