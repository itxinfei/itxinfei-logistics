package com.itxinfei.logistics.common.geo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BaiduGeoClient 单测：无 AK/空入参时不外呼直接返回 null；AK 读取器装配与脱敏；坐标系转换
 * （WGS84↔BD09 往返、境外不做偏移）。HTTP 主链路依赖外网，不在 Layer1 覆盖。
 */
@DisplayName("百度地理服务")
class BaiduGeoClientTest {

    private final BaiduGeoClient client = new BaiduGeoClient();

    @AfterEach
    void cleanup() {
        BaiduGeoClient.setAkReader(null, null);
        System.clearProperty(BaiduGeoClient.CONFIG_KEY_BAIDU_AK);
    }

    @Test
    @DisplayName("空地址/空坐标 → 直接返回 null，不触外部调用")
    void testBlankInputReturnsNull() {
        assertNull(client.geocode(null));
        assertNull(client.geocode("   "));
        assertNull(client.reverseGeocode(null));
        assertNull(client.reverseGeocode(""));
        assertNull(client.drivingDistance(null, "116.4,39.9"));
    }

    @Test
    @DisplayName("未配置 AK → 三个接口均跳过外呼返回 null")
    void testNoAkSkipsRemote() {
        System.clearProperty(BaiduGeoClient.CONFIG_KEY_BAIDU_AK);
        BaiduGeoClient.setAkReader(null, null);
        assertNull(client.geocode("北京市海淀区"));
        assertNull(client.reverseGeocode("116.4,39.9"));
        assertNull(client.drivingDistance("116.4,39.9", "121.47,31.23"));
    }

    @Test
    @DisplayName("AK 读取器装配后 currentAk 取动态值")
    void testAkReaderWired() {
        BaiduGeoClient.setAkReader(() -> "AK-DYNAMIC", key -> { });
        assertEquals("AK-DYNAMIC", BaiduGeoClient.currentAk());
    }

    @Test
    @DisplayName("路线：空起终点/未配置 AK → 直接返回 null，不触外部调用")
    void testDrivingRouteGuards() {
        assertNull(client.drivingRoute(null, "121.47,31.23", null));
        assertNull(client.drivingRoute("116.4,39.9", null, null));
        System.clearProperty(BaiduGeoClient.CONFIG_KEY_BAIDU_AK);
        BaiduGeoClient.setAkReader(null, null);
        assertNull(client.drivingRoute("116.4,39.9", "121.47,31.23", null));
        assertNull(client.drivingRoute("116.4,39.9", "121.47,31.23", "117.0,39.0|118.0,39.5"));
    }

    @Test
    @DisplayName("parseDrivingRoute：取第一条 route 的 distance/duration/polyline")
    void testParseDrivingRoute() {
        Map<String, Object> route = new java.util.HashMap<>();
        route.put("distance", 12345);
        route.put("duration", 3600);
        route.put("polyline", "116.4,39.9;116.5,39.95");
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("routes", java.util.List.of(route));
        Map<String, Object> response = new java.util.HashMap<>();
        response.put("status", 0);
        response.put("result", result);

        DrivingRoute parsed = BaiduGeoClient.parseDrivingRoute(response);
        assertEquals(12345d, parsed.getDistance(), 1e-9);
        assertEquals(3600, parsed.getDuration());
        assertEquals("116.4,39.9;116.5,39.95", parsed.getPolyline());
    }

    @Test
    @DisplayName("parseDrivingRoute：顶层无 polyline 时拼接 steps[].path，相邻重复端点去重")
    public void parseDrivingRouteJoinsStepsPath() {
        java.util.Map<String, Object> step1 = new java.util.HashMap<>();
        step1.put("path", "116.40,39.90;116.45,39.92");
        java.util.Map<String, Object> step2 = new java.util.HashMap<>();
        step2.put("path", "116.45,39.92;116.50,39.95");
        java.util.Map<String, Object> route = new java.util.HashMap<>();
        route.put("distance", 15253.0);
        route.put("duration", 1825);
        route.put("steps", java.util.List.of(step1, step2));
        java.util.Map<String, Object> response = java.util.Map.of(
                "result", java.util.Map.of("routes", java.util.List.of(route)));

        DrivingRoute parsed = BaiduGeoClient.parseDrivingRoute(response);

        assertNotNull(parsed);
        assertEquals("116.40,39.90;116.45,39.92;116.50,39.95", parsed.getPolyline());
        assertEquals(3, parsed.getPolylinePoints().size());
    }

    @Test
    @DisplayName("parseDrivingRoute：缺 result / routes 为空 / 结构异常 → null")
    void testParseDrivingRouteMalformed() {
        assertNull(BaiduGeoClient.parseDrivingRoute(null));
        assertNull(BaiduGeoClient.parseDrivingRoute(new java.util.HashMap<>()));
        assertNull(BaiduGeoClient.parseDrivingRoute(java.util.Map.of("result", java.util.Map.of("routes", java.util.List.of()))));
        assertNull(BaiduGeoClient.parseDrivingRoute(java.util.Map.of("result", java.util.Map.of())));
        assertNull(BaiduGeoClient.parseDrivingRoute(java.util.Map.of("result", "not-a-map")));
    }

    @Test
    @DisplayName("maskAk 将 URL 中 ak 参数值替换为 ***，null 原样")
    void testMaskAk() {
        assertEquals("http://api.map.baidu.com/x?ak=***&output=json",
                BaiduGeoClient.maskAk("http://api.map.baidu.com/x?ak=SECRET123&output=json"));
        assertNull(BaiduGeoClient.maskAk(null));
    }

    private double[] invoke(String method, double lng, double lat) throws Exception {
        Method m = BaiduGeoClient.class.getDeclaredMethod(method, double.class, double.class);
        m.setAccessible(true);
        return (double[]) m.invoke(null, lng, lat);
    }

    @Test
    @DisplayName("WGS84→BD09→WGS84 往返误差可忽略")
    void testCoordRoundTrip() throws Exception {
        double lng = 116.404, lat = 39.915;
        double[] bd = invoke("wgs84ToBd09", lng, lat);
        double[] wgs = invoke("bd09ToWgs84", bd[0], bd[1]);
        assertTrue(Math.abs(wgs[0] - lng) < 1e-5, "经度偏差: " + (wgs[0] - lng));
        assertTrue(Math.abs(wgs[1] - lat) < 1e-5, "纬度偏差: " + (wgs[1] - lat));
    }

    @Test
    @DisplayName("境内坐标产生偏移；境外坐标（东京）保持不变换")
    void testDomesticShiftAndOverseasIdentity() throws Exception {
        double[] domestic = invoke("wgs84ToGcj02", 116.404, 39.915);
        assertTrue(Math.abs(domestic[0] - 116.404) > 1e-4, "境内应有 GCJ02 偏移");

        double[] overseas = invoke("wgs84ToGcj02", 139.7, 35.6);
        assertEquals(139.7, overseas[0], 1e-12);
        assertEquals(35.6, overseas[1], 1e-12);
    }
}
