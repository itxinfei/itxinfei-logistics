package com.itxinfei.logistics.common.gps;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TraceSimplifier 单测（《93》§SPEC-3.4 四档验收用例 + 防御用例）。
 *
 * <p>数据是合成的（几何形状可控、结果可预期），不依赖任何外部服务；
 * 生成用平面近似换算米↔经纬度，测试内自洽即可。</p>
 */
@DisplayName("轨迹抽稀 Douglas-Peucker")
class TraceSimplifierTest {

    private static final double LNG0 = 116.0;
    private static final double LAT0 = 39.0;
    /** 纬度方向一度约合米数 */
    private static final double METERS_PER_DEG_LAT = 110_540.0;
    /** 经度方向一度约合米数（按纬度 39° 折算） */
    private static final double METERS_PER_DEG_LNG = 111_320.0 * Math.cos(Math.toRadians(LAT0));

    private static GpsPoint point(double eastMeters, double northMeters) {
        return new GpsPoint(LNG0 + eastMeters / METERS_PER_DEG_LNG,
                LAT0 + northMeters / METERS_PER_DEG_LAT);
    }

    /** 确定性伪噪声（避免随机数导致断言抖动） */
    private static double noise(long seed) {
        return ((seed * 7919L) % 7L - 3L) * 0.5;
    }

    /** 村级小路：3600 点正弦 S 弯（波长 300m、振幅 30m） */
    private static List<GpsPoint> villageSBend() {
        List<GpsPoint> points = new ArrayList<>(3600);
        for (int i = 0; i < 3600; i++) {
            double x = i * 15.0;
            double y = 30.0 * Math.sin(2 * Math.PI * x / 300.0);
            points.add(point(x, y));
        }
        return points;
    }

    /** 县道：3600 点缓弯（半径 5km 圆弧，弧长约 54km，含轻微噪声） */
    private static List<GpsPoint> countyCurve() {
        List<GpsPoint> points = new ArrayList<>(3600);
        double radius = 5000.0;
        double totalAngle = 10.8;
        for (int i = 0; i < 3600; i++) {
            double theta = totalAngle * i / 3599.0;
            double x = radius * Math.sin(theta) + noise(i);
            double y = radius * (1 - Math.cos(theta)) + noise(i + 1);
            points.add(point(x, y));
        }
        return points;
    }

    /** 高速：3600 点长直道（±1.5m 噪声） */
    private static List<GpsPoint> highwayStraight() {
        List<GpsPoint> points = new ArrayList<>(3600);
        for (int i = 0; i < 3600; i++) {
            points.add(point(i * 15.0, noise(i)));
        }
        return points;
    }

    /** 环形路口：120 个点绕半径 50m 的圆一周（首尾相邻） */
    private static List<GpsPoint> roundabout() {
        List<GpsPoint> points = new ArrayList<>(120);
        double radius = 50.0;
        for (int i = 0; i < 120; i++) {
            double theta = 2 * Math.PI * i / 120.0;
            points.add(point(radius * Math.cos(theta), radius * Math.sin(theta)));
        }
        return points;
    }

    @Test
    @DisplayName("村级 S 弯 HIGH(10m)：压缩比 ≥3x，形状保留（点数 ≤1200）")
    void villageSBendHighTolerance() {
        List<GpsPoint> raw = villageSBend();
        List<GpsPoint> simplified = TraceSimplifier.simplify(raw, SimplifyLevel.HIGH);
        assertTrue(simplified.size() <= 1200,
                "HIGH 档应把 3600 点压到 1200 以内，实际=" + simplified.size());
        assertTrue(3600 / simplified.size() >= 3, "压缩比应不低于 3x");
        assertEndpointsKept(raw, simplified);
    }

    @Test
    @DisplayName("县道缓弯 MEDIUM(30m)：压缩比 ≥9x，点数 ≤400")
    void countyCurveMediumTolerance() {
        List<GpsPoint> simplified = TraceSimplifier.simplify(countyCurve(), SimplifyLevel.MEDIUM);
        assertTrue(simplified.size() <= 400,
                "MEDIUM 档应把 3600 点压到 400 以内，实际=" + simplified.size());
        assertEndpointsKept(countyCurve(), simplified);
    }

    @Test
    @DisplayName("高速长直 LOW(100m)：几乎只剩端点，点数 ≤100")
    void highwayStraightLowTolerance() {
        List<GpsPoint> raw = highwayStraight();
        List<GpsPoint> simplified = TraceSimplifier.simplify(raw, SimplifyLevel.LOW);
        assertTrue(simplified.size() <= 100,
                "LOW 档下直道应几乎只剩端点，实际=" + simplified.size());
        assertEndpointsKept(raw, simplified);
    }

    @Test
    @DisplayName("环形路口 HIGH：圆环不塌成直线（≥20 点）")
    void roundaboutNotCollapsed() {
        List<GpsPoint> raw = roundabout();
        List<GpsPoint> simplified = TraceSimplifier.simplify(raw, SimplifyLevel.HIGH);
        assertTrue(simplified.size() >= 20,
                "闭合环应至少保留 " + TraceSimplifier.MIN_LOOP_POINTS + " 点，实际=" + simplified.size());
        // 等距采样后点数不会超过原始点集
        assertTrue(simplified.size() <= raw.size());
    }

    @Test
    @DisplayName("smartSimplify 道路类型映射：村级比县道保留更多点")
    void smartSimplifyRoadTypeMapping() {
        List<GpsPoint> raw = countyCurve();
        int villagePoints = TraceSimplifier.smartSimplify(raw, "rural").size();
        int countyPoints = TraceSimplifier.smartSimplify(raw, "county").size();
        int unknownPoints = TraceSimplifier.smartSimplify(raw, "whatever").size();
        assertTrue(villagePoints >= countyPoints,
                "村级(HIGH)应比县道(MEDIUM)保留更多点：village=" + villagePoints + ", county=" + countyPoints);
        assertEquals(countyPoints, unknownPoints, "未知道路类型应回落 MEDIUM");
    }

    @Test
    @DisplayName("防御：null/空/单点/两点/全重合点都不抛异常且语义正确")
    void defensiveInputs() {
        assertTrue(TraceSimplifier.simplify(null, SimplifyLevel.HIGH).isEmpty());
        assertTrue(TraceSimplifier.simplify(Collections.emptyList(), SimplifyLevel.HIGH).isEmpty());

        List<GpsPoint> single = Collections.singletonList(point(0, 0));
        assertEquals(1, TraceSimplifier.simplify(single, SimplifyLevel.HIGH).size());

        List<GpsPoint> two = List.of(point(0, 0), point(100, 0));
        assertEquals(2, TraceSimplifier.simplify(two, SimplifyLevel.HIGH).size());

        List<GpsPoint> sameSpot = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            sameSpot.add(point(0, 0));
        }
        assertEquals(5, TraceSimplifier.simplify(sameSpot, SimplifyLevel.HIGH).size(),
                "全部重合的点应原样返回（无形状可压）");

        // 档位为 null 时按 MEDIUM 处理，不抛异常
        assertTrue(TraceSimplifier.simplify(villageSBend(), null).size() > 0);
    }

    @Test
    @DisplayName("抽稀结果保序：不存在逆序的下标点")
    void resultKeepsOrder() {
        List<GpsPoint> raw = villageSBend();
        List<GpsPoint> simplified = TraceSimplifier.simplify(raw, SimplifyLevel.HIGH);
        int cursor = -1;
        for (GpsPoint p : simplified) {
            int index = indexOfCoordinate(raw, p);
            assertTrue(index > cursor, "结果必须保持原始顺序");
            cursor = index;
        }
    }

    private static int indexOfCoordinate(List<GpsPoint> raw, GpsPoint target) {
        for (int i = 0; i < raw.size(); i++) {
            if (Double.compare(raw.get(i).lng(), target.lng()) == 0
                    && Double.compare(raw.get(i).lat(), target.lat()) == 0) {
                return i;
            }
        }
        return -1;
    }

    private static void assertEndpointsKept(List<GpsPoint> raw, List<GpsPoint> simplified) {
        GpsPoint first = raw.get(0);
        GpsPoint last = raw.get(raw.size() - 1);
        GpsPoint resultFirst = simplified.get(0);
        GpsPoint resultLast = simplified.get(simplified.size() - 1);
        assertEquals(first.lng(), resultFirst.lng(), "首点必须保留");
        assertEquals(first.lat(), resultFirst.lat(), "首点必须保留");
        assertEquals(last.lng(), resultLast.lng(), "尾点必须保留");
        assertEquals(last.lat(), resultLast.lat(), "尾点必须保留");
    }
}
