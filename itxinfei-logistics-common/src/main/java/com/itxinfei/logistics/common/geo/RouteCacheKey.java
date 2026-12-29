package com.itxinfei.logistics.common.geo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 驾车路线缓存 Key 与 Haversine 直线降级工具（《88》§3.3.1）。
 *
 * <p>两种精度：公开 API 默认 0.001°（≈111m，同一路段不同车辆命中同一缓存）；
 * M7 轨迹段间专用 0.0001°（≈11m，村级 S 弯相邻段 <50m 也不互相污染）。
 * 途经点参与 Key，避免不同途经点共享同一条路线。</p>
 */
public final class RouteCacheKey {

    public static final int PRECISION_PUBLIC = 3;
    public static final int PRECISION_SEGMENT = 4;

    private static final double EARTH_RADIUS_METERS = 6_371_008.8;

    private RouteCacheKey() {
    }

    /** 归一化精度：只允许 3 / 4，其余回退公开精度 3 */
    public static int normalizePrecision(int precision) {
        return precision == PRECISION_SEGMENT ? PRECISION_SEGMENT : PRECISION_PUBLIC;
    }

    /**
     * 生成缓存 Key（不含 Redis 前缀）。
     *
     * @param origin      "lng,lat"（WGS84）
     * @param destination "lng,lat"（WGS84）
     * @param waypoints   "lng,lat|lng,lat"（可空）
     * @param precision   3=公开 / 4=M7 轨迹段间
     * @throws IllegalArgumentException 坐标格式或数值非法
     */
    public static String of(String origin, String destination, String waypoints, int precision) {
        double[] o = parse(origin);
        double[] d = parse(destination);
        int p = normalizePrecision(precision);
        String prefix = p == PRECISION_SEGMENT ? "route_seg:" : "route:";
        StringBuilder key = new StringBuilder(prefix)
                .append(round(o[1], p)).append('_').append(round(o[0], p)).append('_')
                .append(round(d[1], p)).append('_').append(round(d[0], p)).append('_').append(p);
        if (waypoints != null && !waypoints.trim().isEmpty()) {
            key.append('_').append(Integer.toHexString(waypoints.trim().hashCode()));
        }
        return key.toString();
    }

    /** "lng,lat" → [lng, lat] */
    public static double[] parse(String lngLat) {
        if (lngLat == null) {
            throw new IllegalArgumentException("坐标不能为空");
        }
        String[] parts = lngLat.trim().split(",");
        if (parts.length < 2) {
            throw new IllegalArgumentException("坐标格式必须为 'lng,lat': " + lngLat);
        }
        try {
            return new double[]{Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim())};
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("坐标格式必须为 'lng,lat': " + lngLat);
        }
    }

    private static String round(double value, int scale) {
        return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    /** Haversine 球面距离（米），用于限流/熔断/百度不可达时的直线近似 */
    public static double haversineMeters(double oLat, double oLng, double dLat, double dLng) {
        double latRad = Math.toRadians(dLat - oLat);
        double lngRad = Math.toRadians(dLng - oLng);
        double a = Math.sin(latRad / 2) * Math.sin(latRad / 2)
                + Math.cos(Math.toRadians(oLat)) * Math.cos(Math.toRadians(dLat))
                * Math.sin(lngRad / 2) * Math.sin(lngRad / 2);
        return 2 * EARTH_RADIUS_METERS * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /**
     * 构造直线降级路线：出参 polyline 转 BD09 与 BMapGL 对齐（与 {@link BaiduGeoClient#drivingRoute} 同源），
     * 标记 {@code isFallback=true}，前端渲染虚线 + tooltip「路径规划降级：直线近似」。
     */
    public static DrivingRoute straightLineFallback(String origin, String destination) {
        double[] o = parse(origin);
        double[] d = parse(destination);
        double distance = haversineMeters(o[1], o[0], d[1], d[0]);
        String oBd = BaiduGeoClient.toBd09(origin);
        String dBd = BaiduGeoClient.toBd09(destination);
        DrivingRoute route = new DrivingRoute();
        route.setDistanceMeters(distance);
        // 直线按城市道路均速 30km/h 估算，仅作展示，不参与计费
        route.setDurationSeconds((int) Math.round(distance / 30.0 * 3.6));
        route.setPolyline(oBd + ";" + dBd);
        route.syncPolylinePoints();
        route.setIsFallback(true);
        return route;
    }

    /** 由 WGS84 两点构造 polyline（BD09），供批量响应组装 */
    public static List<List<Double>> fallbackPoints(String origin, String destination) {
        return straightLineFallback(origin, destination).getPolylinePoints();
    }
}
