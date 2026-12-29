package com.itxinfei.logistics.common.geo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 《88》§3.3.1 缓存 Key 精度与 Haversine 直线降级单测 */
@DisplayName("驾车路线缓存 Key 与降级")
class RouteCacheKeyTest {

    @Test
    @DisplayName("公开精度 0.001° 与 M7 轨迹段间 0.0001° 分开 key，相邻段不互相污染")
    void precisionIsolation() {
        String o = "116.400123,39.900123";
        String d = "116.500123,39.950123";
        String publicKey = RouteCacheKey.of(o, d, null, RouteCacheKey.PRECISION_PUBLIC);
        String segKey = RouteCacheKey.of(o, d, null, RouteCacheKey.PRECISION_SEGMENT);
        assertTrue(publicKey.startsWith("route:"));
        assertTrue(segKey.startsWith("route_seg:"));
        assertNotEquals(publicKey, segKey);
        // 0.0001° 内不同坐标在公开精度下命中同一 key
        assertEquals(publicKey, RouteCacheKey.of("116.400456,39.900456", "116.500456,39.950456", null, 3));
        assertNotEquals(segKey, RouteCacheKey.of("116.400456,39.900456", "116.500456,39.950456", null, 4));
    }

    @Test
    @DisplayName("途经点参与 key；非法坐标抛 IllegalArgumentException")
    void waypointsAndValidation() {
        String o = "116.40,39.90";
        String d = "116.50,39.95";
        assertNotEquals(RouteCacheKey.of(o, d, null, 3), RouteCacheKey.of(o, d, "116.45,39.92", 3));
        assertThrows(IllegalArgumentException.class, () -> RouteCacheKey.of("bad", d, null, 3));
        assertThrows(IllegalArgumentException.class, () -> RouteCacheKey.of(null, d, null, 3));
    }

    @Test
    @DisplayName("直线降级：Haversine 距离合理、isFallback=true、折线为 BD09 两点数组")
    void straightLineFallback() {
        DrivingRoute route = RouteCacheKey.straightLineFallback("116.40,39.90", "116.50,39.95");
        assertTrue(Boolean.TRUE.equals(route.getIsFallback()));
        assertEquals(route.getDistance(), route.getDistanceMeters());
        assertEquals(route.getDuration(), route.getDurationSeconds());
        assertTrue(route.getDistanceMeters() > 8000 && route.getDistanceMeters() < 12000,
                "北京 0.1°×0.05° 直线距离约 10km，实测 " + route.getDistanceMeters());
        assertEquals(2, route.getPolylinePoints().size());
        assertFalse(route.getPolyline().isEmpty());
    }
}
