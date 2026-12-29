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
}
