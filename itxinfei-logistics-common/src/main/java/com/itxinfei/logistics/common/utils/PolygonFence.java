package com.itxinfei.logistics.common.utils;

import lombok.extern.slf4j.Slf4j;

import java.awt.geom.Path2D;
import java.util.List;
import java.util.Map;

/**
 * 多边形地理围栏判定（bbox 粗筛 + Path2D 精确判定）。
 *
 * <p>构造时一次性解析 polygon 顶点 + 预计算最小外接矩形（bbox），
 * {@link #contains(double, double)} 先跑 O(1) 的 bbox 粗筛，
 * bbox 不命中直接返回 false；命中再进 O(n) 的 Path2D 精确射线法。</p>
 *
 * <p>对同一 polygon 多次点判定（典型场景：一个区县有 20 个网点，
 * 100 票订单要逐单判定 20 次网点围栏），可复用同一个 PolygonFence 实例，
 * 避免每次重新构造 Path2D 与重复解析顶点。</p>
 *
 * @author itxinfei
 * @since 2026-12-13
 */
@Slf4j
public final class PolygonFence {

    /** 最小经度（bbox 左边界）。 */
    private final double minLng;
    /** 最大经度（bbox 右边界）。 */
    private final double maxLng;
    /** 最小纬度（bbox 下边界）。 */
    private final double minLat;
    /** 最大纬度（bbox 上边界）。 */
    private final double maxLat;
    /** 精确射线法 Path2D。 */
    private final Path2D.Double path;

    /**
     * 从 polygon 点集构造围栏。
     *
     * @param polygon 顶点列表，每个元素是 {lng, lat} 的 Map
     * @throws IllegalArgumentException polygon 为 null、点数不足，或任一顶点坐标无法解析为数字时
     */
    public PolygonFence(List<Map> polygon) {
        if (polygon == null || polygon.size() < 3) {
            throw new IllegalArgumentException("polygon 点数不足，无法构成有效多边形: size="
                    + (polygon == null ? 0 : polygon.size()));
        }

        double mnLng = Double.POSITIVE_INFINITY;
        double mxLng = Double.NEGATIVE_INFINITY;
        double mnLat = Double.POSITIVE_INFINITY;
        double mxLat = Double.NEGATIVE_INFINITY;

        Path2D.Double p = new Path2D.Double();
        boolean first = true;
        Map firstPoint = null;
        for (Map point : polygon) {
            double lng = parseCoord(point, "lng");
            double lat = parseCoord(point, "lat");
            if (lng < mnLng) mnLng = lng;
            if (lng > mxLng) mxLng = lng;
            if (lat < mnLat) mnLat = lat;
            if (lat > mxLat) mxLat = lat;
            if (first) {
                p.moveTo(lng, lat);
                firstPoint = point;
                first = false;
            } else {
                p.lineTo(lng, lat);
            }
        }
        if (firstPoint != null) {
            double lng = parseCoord(firstPoint, "lng");
            double lat = parseCoord(firstPoint, "lat");
            p.lineTo(lng, lat);
        }
        p.closePath();

        this.minLng = mnLng;
        this.maxLng = mxLng;
        this.minLat = mnLat;
        this.maxLat = mxLat;
        this.path = p;
    }

    /**
     * 判断点是否在围栏内（bbox 粗筛 + Path2D 精确射线法）。
     */
    public boolean contains(double longitude, double latitude) {
        // bbox 粗筛（O(1)）：不命中直接跳过精确判定
        if (longitude < minLng || longitude > maxLng
                || latitude < minLat || latitude > maxLat) {
            return false;
        }
        return path.contains(longitude, latitude);
    }

    public double getMinLng() { return minLng; }
    public double getMaxLng() { return maxLng; }
    public double getMinLat() { return minLat; }
    public double getMaxLat() { return maxLat; }

    private static double parseCoord(Map point, String key) {
        Object v = point.getOrDefault(key, "");
        try {
            return Double.parseDouble(v.toString());
        } catch (NumberFormatException nfe) {
            // 不取 0 兜底：脏坐标会把顶点拉到 (0,0)，bbox 与 Path2D 整体失真（结果不可信），
            // 静默错判比抛异常更危险。由 EntCoordSyncJob.isInScope 捕获后保守返回 false。
            throw new IllegalArgumentException(
                    "多边形坐标解析失败 key=" + key + ", value=" + v, nfe);
        }
    }
}
