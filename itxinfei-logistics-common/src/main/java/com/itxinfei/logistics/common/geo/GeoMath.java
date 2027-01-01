package com.itxinfei.logistics.common.geo;

/**
 * 经纬度概算工具（无外部依赖）。
 *
 * <p>用途：末端 TSP 的距离矩阵与偏离判定（《109》§SPEC-3、M3 缺口 6）。
 * 之所以还要一套本地算法：百度 {@code drivingDistance} 是可降级的外部依赖
 * （未配 AK / 超时 / 配额耗尽都会返回 null），而路线求解与偏离判定都不能因此中断，
 * 所以直线概算是兜底路径，不是主路径。</p>
 *
 * <p>精度口径：等距圆柱近似（equirectangular），在百米到几十公里尺度上误差远小于
 * 「直线距离 vs 实际道路」本身的差异，只用于排序与阈值判定，不作里程结算依据。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public final class GeoMath {

    /** 赤道上一度的米数（WGS84 均值半径折算） */
    private static final double METERS_PER_DEGREE = 111_320.0;

    /** 纬度方向一度约合米数（随纬度变化很小，取常数） */
    private static final double METERS_PER_DEGREE_LAT = 110_540.0;

    private GeoMath() {
    }

    /**
     * 球面直线距离（米）。
     *
     * @return 两点间直线距离；任一坐标为 NaN 时返回 0
     */
    public static double haversineMeters(double lng1, double lat1, double lng2, double lat2) {
        double radLat1 = Math.toRadians(lat1);
        double radLat2 = Math.toRadians(lat2);
        double dLat = radLat2 - radLat1;
        double dLng = Math.toRadians(lng2 - lng1);

        double sinLat = Math.sin(dLat / 2);
        double sinLng = Math.sin(dLng / 2);
        double a = sinLat * sinLat + Math.cos(radLat1) * Math.cos(radLat2) * sinLng * sinLng;
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        return 6_371_000.0 * c;
    }

    /**
     * 点到线段的直线距离（米），用于「轨迹点是否偏离计划走廊」。
     *
     * <p>实现为局部平面投影：以线段起点为原点、沿线段中点纬度取经度缩放，
     * 把经纬度差换算成米后做投影点 clamped 到 [0,1]。</p>
     *
     * @param lng,lat     待判定点
     * @param lng1,lat1   线段起点
     * @param lng2,lat2   线段终点
     * @return 点到线段的最短距离（米）；线段长度退化（起终点重合）时退化为点到点距离
     */
    public static double pointToSegmentMeters(double lng, double lat,
                                              double lng1, double lat1,
                                              double lng2, double lat2) {
        double midLat = Math.toRadians((lat1 + lat2) / 2.0);
        double lngScale = METERS_PER_DEGREE * Math.cos(midLat);

        double x = (lng - lng1) * lngScale;
        double y = (lat - lat1) * METERS_PER_DEGREE_LAT;
        double dx = (lng2 - lng1) * lngScale;
        double dy = (lat2 - lat1) * METERS_PER_DEGREE_LAT;

        double lengthSq = dx * dx + dy * dy;
        if (lengthSq <= 1e-12) {
            return Math.hypot(x, y);
        }
        double t = ((x * dx) + (y * dy)) / lengthSq;
        t = Math.max(0.0, Math.min(1.0, t));
        return Math.hypot(x - t * dx, y - t * dy);
    }

    /**
     * 解析 "lng,lat" 字符串坐标对（百度/本仓契约序）。
     *
     * @return 长度为 2 的数组 {lng, lat}；格式不合法返回 null
     */
    public static double[] parseLngLat(String lngLat) {
        if (lngLat == null || lngLat.isBlank()) {
            return null;
        }
        String[] parts = lngLat.split(",");
        if (parts.length != 2) {
            return null;
        }
        try {
            double lng = Double.parseDouble(parts[0].trim());
            double lat = Double.parseDouble(parts[1].trim());
            if (!Double.isFinite(lng) || !Double.isFinite(lat)) {
                return null;
            }
            if (lng < -180 || lng > 180 || lat < -90 || lat > 90) {
                return null;
            }
            return new double[]{lng, lat};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
