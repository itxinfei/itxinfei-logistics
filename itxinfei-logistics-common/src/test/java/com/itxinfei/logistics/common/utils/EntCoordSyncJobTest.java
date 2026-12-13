package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * EntCoordSyncJob 围栏判定薄层单测：正常命中/未命中、polygon 非法防御性返回 false。
 */
@DisplayName("区域围栏判定入口")
class EntCoordSyncJobTest {

    private static Map<String, Object> point(double lng, double lat) {
        return Map.of("lng", lng, "lat", lat);
    }

    /** 以北京为中心的小矩形（顺时针） */
    private static List<Map> squareAroundBeijing() {
        List<Map> polygon = new ArrayList<>();
        polygon.add(point(116.3, 39.8));
        polygon.add(point(116.5, 39.8));
        polygon.add(point(116.5, 40.0));
        polygon.add(point(116.3, 40.0));
        return polygon;
    }

    @Test
    @DisplayName("点在围栏内 true、围栏外 false")
    void testHitAndMiss() {
        List<Map> polygon = squareAroundBeijing();
        assertTrue(EntCoordSyncJob.isInScope(polygon, 116.4, 39.9));
        assertFalse(EntCoordSyncJob.isInScope(polygon, 121.47, 31.23));
    }

    @Test
    @DisplayName("polygon 为 null / 点数不足 → false")
    void testInvalidPolygon() {
        assertFalse(EntCoordSyncJob.isInScope(null, 116.4, 39.9));
        assertFalse(EntCoordSyncJob.isInScope(List.of(point(116.3, 39.8), point(116.5, 39.8)), 116.4, 39.9));
    }

    @Test
    @DisplayName("含不可解析坐标元素 → PolygonFence 取 0 兜底（不抛异常），结果按兜底后的形状判定")
    void testUnparseableCoordinate() {
        List<Map> polygon = squareAroundBeijing();
        List<Map> broken = new ArrayList<>(polygon);
        broken.set(0, Map.of("lng", "not-a-number", "lat", "39.8"));
        // 现状锁定：PolygonFence.parseCoord 解析失败时 WARN 并取 0，不抛异常；
        // 因此 isInScope 的 catch 防御不生效，围栏被兜底为 (0,39.8) 附近的扭曲形状，
        // 本例目标点仍判 true。若后续要求"脏坐标即整片围栏失效"，需先改 PolygonFence。
        assertTrue(EntCoordSyncJob.isInScope(broken, 116.4, 39.9));
    }
}
