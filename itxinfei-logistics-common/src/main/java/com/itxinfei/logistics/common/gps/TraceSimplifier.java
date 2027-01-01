package com.itxinfei.logistics.common.gps;

import com.itxinfei.logistics.common.geo.GeoMath;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * 轨迹抽稀（Douglas-Peucker，P0）。
 *
 * <p>解决的问题：GPS 10 秒一条，单车一周约 6 万点。原样传给浏览器画折线会卡死，
 * 前端"最近一周只取前 1000 条"的硬截断又会让轨迹断片。正确做法是<b>按形状抽稀</b>——
 * 直道几乎只剩端点，弯道该留的点一个不丢。</p>
 *
 * <p><b>实现取舍</b>：经典递归 DP 在 6 万点上既可能栈溢出、最坏时间复杂度还是 O(n²)。
 * 这里改成"布尔标记数组 + 显式栈"的迭代版，语义与递归完全一致（同一套垂距判定），
 * 但栈深度由自己控制，且不需要反复复制子列表。</p>
 *
 * <p><b>闭合环保护</b>：DP 对环形轨迹有天然缺陷——圆环首尾重合，首尾连线长度为 0，
 * 所有中间点到"直线"的垂距都接近半径，迭代几轮后仍会塌成一团，最终只剩十来个点，
 * 环形路口会在地图上变成一个尖角。所以检测到首尾邻近（{@link #CLOSED_LOOP_METERS}）时
 * 改用等弧长采样，点数按周长/半容差折算并设下限 {@link #MIN_LOOP_POINTS}。</p>
 *
 * <p><b>大间距保护</b>（{@link #smartSimplify}）：某段被过度压缩时，抽稀结果里会出现
 * 相邻两点跨度异常大的情况（默认 &gt; 500m）。这通常意味着该区间其实是 S 弯或连续转弯，
 * 只是恰好落在容差之内。此时整条轨迹升一档精度重抽一次——注意是"更精细"而不是"更粗"，
 * 规格原文写的"降级一级"指的是降低档位编号（LOW→MEDIUM→HIGH），方向别搞反。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
public final class TraceSimplifier {

    /** 首尾间距小于该值视为闭合环（米）。超出则按普通轨迹处理 */
    public static final double CLOSED_LOOP_METERS = 100.0;

    /** 闭合环等距采样的最少保留点数 */
    public static final int MIN_LOOP_POINTS = 20;

    /** 闭合环采样的目标点间距 = 容差 × 该系数（越小点越密） */
    private static final double LOOP_SPACING_FACTOR = 0.5;

    /** smartSimplify 判定「相邻点跨度过大」的阈值（米） */
    public static final double MAX_SEGMENT_GAP_METERS = 500.0;

    private TraceSimplifier() {
    }

    /**
     * 按档位抽稀。
     *
     * @param raw   原始轨迹点（按时间升序）；null/不足 3 点原样返回
     * @param level 抽稀档位，null 按 {@link SimplifyLevel#MEDIUM} 处理
     * @return 抽稀后的点（保序，至少含首尾；入参为空时返回空列表）
     */
    public static List<GpsPoint> simplify(List<GpsPoint> raw, SimplifyLevel level) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        if (raw.size() <= 2) {
            return new ArrayList<>(raw);
        }
        SimplifyLevel effective = level == null ? SimplifyLevel.MEDIUM : level;
        GpsPoint first = raw.get(0);
        GpsPoint last = raw.get(raw.size() - 1);
        if (GeoMath.haversineMeters(first.lng(), first.lat(), last.lng(), last.lat()) < CLOSED_LOOP_METERS) {
            return simplifyClosedLoop(raw, effective.toleranceMeters());
        }
        return douglasPeucker(raw, effective.toleranceMeters());
    }

    /**
     * 按道路类型选档抽稀（《93》§SPEC-3.4 smartSimplify）。
     *
     * <p>道路类型来自路网属性，本仓当前没有已落库的路网类型字段，调用方拿不到时传 null，
     * 按 {@link SimplifyLevel#MEDIUM} 处理——这也是 TrackService 的缺省行为。</p>
     *
     * @param raw      原始轨迹点
     * @param roadType rural/county/highway（大小写不敏感，未知回落 MEDIUM）
     */
    public static List<GpsPoint> smartSimplify(List<GpsPoint> raw, String roadType) {
        SimplifyLevel level = levelOfRoadType(roadType);
        List<GpsPoint> simplified = simplify(raw, level);
        if (level != SimplifyLevel.HIGH && hasHugeGap(simplified)) {
            // 升一档精度重抽（HIGH 已是最高精度，不再变化）
            SimplifyLevel finer = level == SimplifyLevel.LOW ? SimplifyLevel.MEDIUM : SimplifyLevel.HIGH;
            return simplify(raw, finer);
        }
        return simplified;
    }

    /** 道路类型 → 档位映射；未知/空白一律 MEDIUM */
    public static SimplifyLevel levelOfRoadType(String roadType) {
        if (roadType == null) {
            return SimplifyLevel.MEDIUM;
        }
        return switch (roadType.trim().toLowerCase()) {
            case "rural", "village", "村级" -> SimplifyLevel.HIGH;
            case "highway", "expressway", "高速" -> SimplifyLevel.LOW;
            default -> SimplifyLevel.MEDIUM;
        };
    }

    /**
     * 迭代版 Douglas-Peucker：返回被保留的点（保序）。
     *
     * <p>语义与递归版一致：每段找首尾连线垂距最大的点，超过容差就保留并切两段继续；
     * 全部在容差内则只留首尾。差别只在用显式栈替代递归、用布尔数组替代子列表复制。</p>
     */
    private static List<GpsPoint> douglasPeucker(List<GpsPoint> points, double tolerance) {
        int size = points.size();
        boolean[] keep = new boolean[size];
        keep[0] = true;
        keep[size - 1] = true;
        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{0, size - 1});
        while (!stack.isEmpty()) {
            int[] segment = stack.pop();
            int lo = segment[0];
            int hi = segment[1];
            if (hi - lo < 2) {
                continue;
            }
            GpsPoint lineStart = points.get(lo);
            GpsPoint lineEnd = points.get(hi);
            double maxDistance = -1.0;
            int maxIndex = -1;
            for (int i = lo + 1; i < hi; i++) {
                GpsPoint p = points.get(i);
                double distance = GeoMath.pointToSegmentMeters(
                        p.lng(), p.lat(), lineStart.lng(), lineStart.lat(), lineEnd.lng(), lineEnd.lat());
                if (distance > maxDistance) {
                    maxDistance = distance;
                    maxIndex = i;
                }
            }
            if (maxIndex > 0 && maxDistance > tolerance) {
                keep[maxIndex] = true;
                stack.push(new int[]{lo, maxIndex});
                stack.push(new int[]{maxIndex, hi});
            }
        }
        List<GpsPoint> result = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            if (keep[i]) {
                result.add(points.get(i));
            }
        }
        return result;
    }

    /**
     * 闭合环等弧长采样：按周长折算点数，保证环不塌成直线。
     *
     * <p>为什么不用 DP：环的首尾是同一点，DP 的首尾"连线"长度为零，判定基准失真。
     * 等弧长采样对环而言形状保持最直观——环上每点间距均匀，地图上就是圆。</p>
     */
    private static List<GpsPoint> simplifyClosedLoop(List<GpsPoint> points, double tolerance) {
        double perimeter = 0.0;
        for (int i = 1; i < points.size(); i++) {
            GpsPoint prev = points.get(i - 1);
            GpsPoint curr = points.get(i);
            perimeter += GeoMath.haversineMeters(prev.lng(), prev.lat(), curr.lng(), curr.lat());
        }
        int target = (int) Math.ceil(perimeter / Math.max(1.0, tolerance * LOOP_SPACING_FACTOR));
        target = Math.max(MIN_LOOP_POINTS, Math.min(target, points.size()));
        if (target >= points.size()) {
            return new ArrayList<>(points);
        }
        // 沿累计弧长等距取点（线性插值经纬度），首点必留
        List<GpsPoint> result = new ArrayList<>(target);
        double step = perimeter / target;
        double travelled = 0.0;
        double nextAt = 0.0;
        result.add(points.get(0));
        for (int i = 1; i < points.size() && result.size() < target; i++) {
            GpsPoint prev = points.get(i - 1);
            GpsPoint curr = points.get(i);
            double segmentLength = GeoMath.haversineMeters(prev.lng(), prev.lat(), curr.lng(), curr.lat());
            while (travelled + segmentLength >= nextAt && result.size() < target) {
                double ratio = segmentLength <= 0 ? 0 : (nextAt - travelled) / segmentLength;
                double lng = prev.lng() + (curr.lng() - prev.lng()) * ratio;
                double lat = prev.lat() + (curr.lat() - prev.lat()) * ratio;
                result.add(new GpsPoint(lng, lat, curr.reportTime()));
                nextAt += step;
            }
            travelled += segmentLength;
        }
        // 采样点数不足时（数值边界）补尾点，保证首尾都在
        if (result.size() < target) {
            result.add(points.get(points.size() - 1));
        }
        return result;
    }

    /** 抽稀结果中是否存在相邻点跨度超过阈值的段 */
    private static boolean hasHugeGap(List<GpsPoint> simplified) {
        for (int i = 1; i < simplified.size(); i++) {
            GpsPoint prev = simplified.get(i - 1);
            GpsPoint curr = simplified.get(i);
            if (GeoMath.haversineMeters(prev.lng(), prev.lat(), curr.lng(), curr.lat()) > MAX_SEGMENT_GAP_METERS) {
                return true;
            }
        }
        return false;
    }
}
