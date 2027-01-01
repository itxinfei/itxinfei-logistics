/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：经纬度概算工具自测（末端 TSP 距离矩阵 / 偏离判定共用）
 */
package com.itxinfei.logistics.common.geo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("经纬度概算")
class GeoMathTest {

    @Test
    @DisplayName("一度纬度约 111km，量级正确")
    void haversineMagnitude() {
        double meters = GeoMath.haversineMeters(116.40, 39.90, 116.40, 40.90);
        assertEquals(111_000D, meters, 2_000D);
    }

    @Test
    @DisplayName("同一点距离为 0")
    void haversineZero() {
        assertEquals(0D, GeoMath.haversineMeters(116.4, 39.9, 116.4, 39.9), 0.001D);
    }

    @Test
    @DisplayName("点到线段：垂足落在线内取投影，落在线外取到端点")
    void pointToSegment() {
        // 线段 (0,0)→(0,0.01)，点 (0.001, 0.005) 在线内
        double inside = GeoMath.pointToSegmentMeters(0.001, 0.005, 0.0, 0.0, 0.0, 0.01);
        assertEquals(111D, inside, 30D);

        // 点在线段延长线之外，应取到最近端点的距离
        double outside = GeoMath.pointToSegmentMeters(0.0, -0.01, 0.0, 0.0, 0.0, 0.01);
        assertEquals(1_110D, outside, 30D);
    }

    @Test
    @DisplayName("起终点重合时退化为点到点距离")
    void degenerateSegment() {
        double meters = GeoMath.pointToSegmentMeters(0.001, 0.0, 0.0, 0.0, 0.0, 0.0);
        assertEquals(111D, meters, 30D);
    }

    @Test
    @DisplayName("坐标解析：合法通过、非法返回 null")
    void parseLngLat() {
        assertNotNull(GeoMath.parseLngLat("116.40,39.90"));
        assertNull(GeoMath.parseLngLat(null));
        assertNull(GeoMath.parseLngLat("116.40"));
        assertNull(GeoMath.parseLngLat("abc,39.90"));
        assertNull(GeoMath.parseLngLat("200,39.90"));
    }
}
