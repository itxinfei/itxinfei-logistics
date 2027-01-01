package com.itxinfei.logistics.service.geo;

import com.alibaba.fastjson2.JSON;
import com.itxinfei.logistics.common.geo.DrivingRoute;
import com.itxinfei.logistics.common.geo.GeoClient;
import com.itxinfei.logistics.common.geo.RouteCacheKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 《88》§3.3.1 RouteClient L2 缓存 / 配额闸 / 直线降级单测（不依赖外部网络与真实 Redis） */
@DisplayName("驾车路线 L2 与降级")
class RouteClientTest {

    private static final String ORIGIN = "116.40,39.90";
    private static final String DESTINATION = "116.50,39.95";
    private static final String KEY = RouteCacheKey.of(ORIGIN, DESTINATION, null, 3);

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private GeoClient baiduGeoClient;
    private RouteCacheStats stats;
    private RouteClient client;
    private Map<String, String> store;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        baiduGeoClient = mock(GeoClient.class);
        stats = new RouteCacheStats();
        store = new HashMap<>();
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> store.get(inv.getArgument(0)));
        when(redis.hasKey(anyString())).thenAnswer(inv -> store.containsKey(inv.getArgument(0)));
        org.mockito.Mockito.doAnswer(inv -> {
            store.put(inv.getArgument(0), inv.getArgument(1));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(valueOps.increment(anyString())).thenReturn(1L);
        client = new RouteClient(redis, stats, baiduGeoClient);
    }

    private static DrivingRoute sampleRoute() {
        DrivingRoute route = new DrivingRoute();
        route.setDistanceMeters(12000d);
        route.setDurationSeconds(900);
        route.setPolyline("116.41,39.91;116.42,39.92;116.49,39.94");
        route.syncPolylinePoints();
        return route;
    }

    @Test
    @DisplayName("L2 命中：不调百度、记 L2 命中、polylinePoints 自动还原")
    void l2HitSkipsBaidu() {
        store.put(KEY, JSON.toJSONString(sampleRoute()));
        DrivingRoute route = client.fetch(KEY, ORIGIN, DESTINATION, null);
        assertEquals(12000d, route.getDistanceMeters());
        assertEquals(3, route.getPolylinePoints().size());
        assertEquals(false, route.getIsFallback());
        assertEquals(1, stats.getL2Hit());
        assertEquals(0, stats.getL3Call());
        verify(baiduGeoClient, never()).drivingRoute(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("L3 出网成功：回写 L2 24h 并累计百度调用量")
    void l3WritesL2() {
        when(baiduGeoClient.drivingRoute(ORIGIN, DESTINATION, null)).thenReturn(sampleRoute());
        DrivingRoute route = client.fetch(KEY, ORIGIN, DESTINATION, null);
        assertEquals(false, route.getIsFallback());
        assertEquals(1, stats.getL3Call());
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOps).set(eq(KEY), anyString(), ttl.capture());
        assertEquals(Duration.ofHours(24), ttl.getValue());
        assertTrue(store.containsKey(KEY));
    }

    @Test
    @DisplayName("配额闸打开：直接走直线降级，不调百度，写 1min 防穿透缓存")
    void quotaOpenFallsBack() {
        store.put(RouteClient.QUOTA_OPEN_KEY, "1");
        DrivingRoute route = client.straightLineFallback(KEY, ORIGIN, DESTINATION, null,
                new IllegalStateException("配额告警熔断"));
        assertTrue(route.getIsFallback());
        assertTrue(store.containsKey(KEY + ":fallback"));
        verify(baiduGeoClient, never()).drivingRoute(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("本地 QPS 闸：对齐百度免费档 3 次/秒，第 4 个不同 key 出网走直线降级")
    void localQpsLimitThreePerSecond() {
        when(baiduGeoClient.drivingRoute(anyString(), anyString(), any())).thenReturn(sampleRoute());
        for (int i = 0; i < 3; i++) {
            String origin = "116.4" + i + ",39.90";
            String destination = "116.5" + i + ",39.95";
            client.fetch(RouteCacheKey.of(origin, destination, null, 3), origin, destination, null);
        }
        String origin = "116.49,39.90";
        String destination = "116.59,39.95";
        DrivingRoute fourth = client.fetch(RouteCacheKey.of(origin, destination, null, 3), origin, destination, null);
        assertTrue(fourth.getIsFallback());
        verify(baiduGeoClient, times(3)).drivingRoute(anyString(), anyString(), any());
    }

    @Test
    @DisplayName("降级缓存命中：后续请求直接返回直线近似且不再调百度")
    void fallbackCacheShortCircuits() {
        store.put(KEY + ":fallback", JSON.toJSONString(RouteCacheKey.straightLineFallback(ORIGIN, DESTINATION)));
        DrivingRoute route = client.fetch(KEY, ORIGIN, DESTINATION, null);
        assertTrue(route.getIsFallback());
        assertEquals(1, stats.getFallback());
        assertEquals(0, stats.getL3Call());
        verify(baiduGeoClient, times(0)).drivingRoute(anyString(), anyString(), any());
    }
}
