package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.RouteCacheKey;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.service.geo.RouteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 《88》§SPEC-4.2 单条扩参 + 批量上限与逐条降级单测 */
@DisplayName("驾车路线代理")
class GeoControllerTest {

    private RouteService routeService;
    private GeoController controller;

    @BeforeEach
    void setUp() {
        routeService = mock(RouteService.class);
        controller = new GeoController(routeService);
    }

    @Test
    @DisplayName("GET /route 支持 precision=4 与 strategy，key 隔离")
    void routeWithPrecision() {
        DrivingRoute sample = RouteCacheKey.straightLineFallback("116.40,39.90", "116.50,39.95");
        when(routeService.route(anyString(), anyString(), anyString(), isNull())).thenReturn(sample);
        Result result = controller.route("116.40,39.90", "116.50,39.95", null, "fastest", 4);
        assertEquals(0, result.get("code"));
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(routeService).route(key.capture(), anyString(), anyString(), isNull());
        assertTrue(key.getValue().startsWith("route_seg:"));
        assertTrue(key.getValue().endsWith("_fastest"));
    }

    @Test
    @DisplayName("批量上限 10 对，超限直接 400")
    void batchLimit() {
        List<GeoController.RoutePair> pairs = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            GeoController.RoutePair pair = new GeoController.RoutePair();
            pair.setOrigin("116.40,39.90");
            pair.setDestination("116.50,39.95");
            pairs.add(pair);
        }
        Result result = controller.drivingRouteBatch(pairs, 3);
        assertEquals(400, result.get("code"));
    }

    @Test
    @DisplayName("批量逐条降级：坐标非法单条报错，其余正常返回，不拖垮整批")
    void batchPartialFailure() {
        GeoController.RoutePair good = new GeoController.RoutePair();
        good.setOrigin("116.40,39.90");
        good.setDestination("116.50,39.95");
        GeoController.RoutePair bad = new GeoController.RoutePair();
        bad.setOrigin("not-a-coord");
        bad.setDestination("116.50,39.95");
        when(routeService.route(anyString(), anyString(), anyString(), isNull()))
                .thenReturn(RouteCacheKey.straightLineFallback("116.40,39.90", "116.50,39.95"));

        Result result = controller.drivingRouteBatch(List.of(good, bad), 3);
        assertEquals(0, result.get("code"));
        @SuppressWarnings("unchecked")
        List<GeoController.BatchRouteItem> items = (List<GeoController.BatchRouteItem>) result.get("data");
        assertEquals(2, items.size());
        assertNotNull(items.get(0).getRoute());
        assertTrue(items.get(0).getFallback());
        assertNotNull(items.get(1).getError());
    }

    @Test
    @DisplayName("N-4：单条遇服务异常转直线近似，返回 200 且 isFallback=true")
    void routeFallsBackToStraightLine() {
        when(routeService.route(anyString(), anyString(), anyString(), isNull()))
                .thenThrow(new IllegalStateException("百度 QPS 超过 5 次/秒（本地固定窗口限流）"));

        Result result = controller.route("116.40,39.90", "116.50,39.95", null, null, 3);
        assertEquals(0, result.get("code"));
        DrivingRoute data = (DrivingRoute) result.get("data");
        assertNotNull(data, "降级应返回几何体而非空");
        assertTrue(Boolean.TRUE.equals(data.getIsFallback()), "降级必须置 isFallback=true，供前端虚线/禁计费判定");
        assertNotNull(data.getPolylinePoints());
        assertTrue(data.getPolylinePoints().size() >= 2);
    }

    @Test
    @DisplayName("N-4：坐标非法仍走 400（cacheKey 先抛，不应被降级掩盖参数错误）")
    void routeInvalidCoordStill400() {
        Result result = controller.route("not-a-coord", "116.50,39.95", null, null, 3);
        assertEquals(400, result.get("code"));
    }

    @Test
    @DisplayName("N-4：同一失败输入，单条与批量降级语义一致（都 200 + 降级标记）")
    void singleAndBatchDegradeSymmetrically() {
        when(routeService.route(anyString(), anyString(), anyString(), isNull()))
                .thenThrow(new IllegalStateException("配额熔断"));
        GeoController.RoutePair pair = new GeoController.RoutePair();
        pair.setOrigin("116.40,39.90");
        pair.setDestination("116.50,39.95");

        Result single = controller.route("116.40,39.90", "116.50,39.95", null, null, 3);
        Result batch = controller.drivingRouteBatch(List.of(pair), 3);

        assertEquals(0, single.get("code"));
        assertEquals(0, batch.get("code"));
        DrivingRoute singleRoute = (DrivingRoute) single.get("data");
        @SuppressWarnings("unchecked")
        List<GeoController.BatchRouteItem> items = (List<GeoController.BatchRouteItem>) batch.get("data");
        assertTrue(Boolean.TRUE.equals(singleRoute.getIsFallback()));
        assertTrue(Boolean.TRUE.equals(items.get(0).getFallback()));
        assertEquals(singleRoute.getDistanceMeters(), items.get(0).getRoute().getDistanceMeters(), 0.001,
                "两条路径的近似距离应同源一致");
    }
}
