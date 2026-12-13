package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多边形围栏单测：构造防御（点数不足）、bbox 粗筛、Path2D 精确判定、坐标字符串/非法兜底。
 */
@DisplayName("多边形地理围栏")
class PolygonFenceTest {

    private Map point(double lng, double lat) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("lng", lng);
        p.put("lat", lat);
        return p;
    }

    /** 10×10 正方形围栏 */
    private List<Map> square() {
        List<Map> pts = new ArrayList<>();
        pts.add(point(0, 0));
        pts.add(point(10, 0));
        pts.add(point(10, 10));
        pts.add(point(0, 10));
        return pts;
    }

    @Test
    @DisplayName("polygon 为 null / 点数不足 → IllegalArgumentException")
    void testConstructionGuard() {
        assertThrows(IllegalArgumentException.class, () -> new PolygonFence(null));
        assertThrows(IllegalArgumentException.class, () -> new PolygonFence(List.of(point(0, 0), point(1, 1))));
    }

    @Test
    @DisplayName("bbox 与 contains：内部 true、外部 false（含 bbox 外快速拒绝）")
    void testContainsAndBbox() {
        PolygonFence fence = new PolygonFence(square());

        assertEquals(0.0, fence.getMinLng());
        assertEquals(10.0, fence.getMaxLng());
        assertEquals(0.0, fence.getMinLat());
        assertEquals(10.0, fence.getMaxLat());

        assertTrue(fence.contains(5, 5));
        assertTrue(fence.contains(9.9, 9.9));
        assertFalse(fence.contains(-1, 5));   // bbox 外
        assertFalse(fence.contains(15, 5));   // bbox 外
        assertFalse(fence.contains(5, -3));   // bbox 外
        assertFalse(fence.contains(5, 20));   // bbox 外
    }

    @Test
    @DisplayName("非矩形多边形：凹/凸形状按射线法精确判定，bbox 内也可能在形外")
    void testIrregularShape() {
        // L 形：右侧中间缺口，点 (8,5) 位于 bbox 内但在多边形外
        List<Map> lShape = new ArrayList<>();
        lShape.add(point(0, 0));
        lShape.add(point(10, 0));
        lShape.add(point(10, 4));
        lShape.add(point(4, 4));
        lShape.add(point(4, 10));
        lShape.add(point(0, 10));
        PolygonFence fence = new PolygonFence(lShape);

        assertTrue(fence.contains(2, 2));
        assertFalse(fence.contains(8, 6)); // bbox 内、L 缺口内
    }

    @Test
    @DisplayName("坐标为字符串或含杂质时按字面解析；不可解析兜底 0.0 不抛异常")
    void testCoordinateParsingFallback() {
        List<Map> pts = new ArrayList<>();
        pts.add(Map.of("lng", "0", "lat", "0"));
        pts.add(Map.of("lng", "10", "lat", "0"));
        pts.add(Map.of("lng", "10", "lat", "10"));
        PolygonFence fence = new PolygonFence(pts);
        assertTrue(fence.contains(5, 5));

        // 非法字符串 → 该顶点按 0.0 处理（不抛），围栏退化为退化形状也不得抛异常
        List<Map> bad = new ArrayList<>();
        bad.add(Map.of("lng", "abc", "lat", "0"));
        bad.add(Map.of("lng", "5", "lat", "xyz"));
        bad.add(Map.of("lng", "5", "lat", "5"));
        double min = assertDoesNotThrow(() -> new PolygonFence(bad).getMinLng());
        assertEquals(0.0, min); // 非法坐标兜底为 0.0
    }
}
