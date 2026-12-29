package com.itxinfei.logistics.listener;

import com.alibaba.fastjson2.JSONArray;
import com.itxinfei.logistics.client.ScopeBaseClient;
import com.itxinfei.logistics.entity.LocationEntity;
import com.itxinfei.logistics.service.GpsAlertService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * M5 电子围栏进出判定测试（《91》§SPEC-3.3 / 《修复计划_20261229》1B.3）
 *
 * <p>验证 {@code checkFenceEntryExit} 的核心口径：</p>
 * <ul>
 *   <li>首次观测在栏内按「外→内」补一条 {@code ENTER_FENCE(6)}，状态翻转才告警；</li>
 *   <li>同一位置重复上报不重复告警（抖动抑制）；</li>
 *   <li>出栏补一条 {@code EXIT_FENCE(7)}，再次进栏会再补进入；</li>
 *   <li>Redis 可用时走 Redis 状态键；Redis 异常时降级本地内存且判定不受影响；</li>
 *   <li>无围栏缓存、坐标非法时不产生任何告警。</li>
 * </ul>
 */
public class RabbitGpsTraceConsumerFenceTest {

    private static final String FENCE_ID = "12345";

    /** 单位正方形围栏（顶点环）：(116,39)-(117,39)-(117,40)-(116,40) */
    private static final String RING_JSON =
            "[[{\"lng\":116,\"lat\":39},{\"lng\":117,\"lat\":39},"
                    + "{\"lng\":117,\"lat\":40},{\"lng\":116,\"lat\":40}]]";

    private RabbitGpsTraceConsumer consumer;
    private ScopeBaseClient scopeBaseClient;
    private GpsAlertService gpsAlertService;

    @BeforeEach
    public void setUp() {
        consumer = new RabbitGpsTraceConsumer();
        scopeBaseClient = mock(ScopeBaseClient.class);
        gpsAlertService = mock(GpsAlertService.class);
        when(scopeBaseClient.getFences()).thenReturn(List.of(
                new ScopeBaseClient.FenceView(FENCE_ID, "org", JSONArray.parse(RING_JSON))));
        ReflectionTestUtils.setField(consumer, "scopeBaseClient", scopeBaseClient);
        ReflectionTestUtils.setField(consumer, "gpsAlertService", gpsAlertService);
    }

    private LocationEntity location(String lng, String lat) {
        LocationEntity entity = new LocationEntity();
        entity.setBusinessId("T1");
        entity.setLicensePlate("鄂A12345");
        entity.setType("truck");
        entity.setLng(lng);
        entity.setLat(lat);
        return entity;
    }

    private void invokeCheck(LocationEntity location) {
        ReflectionTestUtils.invokeMethod(consumer, "checkFenceEntryExit", location);
    }

    @Test
    @DisplayName("首次观测在栏内：补一条进入围栏告警，并落 fenceId")
    public void testFirstObservationInsideRaisesEnterOnce() {
        invokeCheck(location("116.5", "39.5"));
        invokeCheck(location("116.5", "39.5"));

        ArgumentCaptor<Long> fenceIdCaptor = ArgumentCaptor.forClass(Long.class);
        verify(gpsAlertService, times(1)).alert(eq("ENTER_FENCE"), any(LocationEntity.class),
                fenceIdCaptor.capture(), contains("进入围栏"));
        assertEquals(Long.parseLong(FENCE_ID), fenceIdCaptor.getValue());
    }

    @Test
    @DisplayName("出栏→再进栏：各翻转一次，离开/进入交替")
    public void testExitThenReenter() {
        invokeCheck(location("116.5", "39.5")); // 进
        invokeCheck(location("118.0", "41.0")); // 出
        invokeCheck(location("116.5", "39.5")); // 再进

        verify(gpsAlertService, times(2)).alert(eq("ENTER_FENCE"), any(LocationEntity.class),
                eq(Long.parseLong(FENCE_ID)), anyString());
        verify(gpsAlertService, times(1)).alert(eq("EXIT_FENCE"), any(LocationEntity.class),
                eq(Long.parseLong(FENCE_ID)), contains("离开围栏"));
    }

    @Test
    @DisplayName("Redis 可用：状态写 Redis，第二帧读到在栏内不再告警")
    public void testRedisBackedState() {
        @SuppressWarnings("unchecked")
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        // 第一次 hasKey=false（栏外），第二次 true（已置栏内）
        when(redisTemplate.hasKey(anyString())).thenReturn(false, true);
        ReflectionTestUtils.setField(consumer, "redisTemplate", redisTemplate);

        invokeCheck(location("116.5", "39.5"));
        invokeCheck(location("116.5", "39.5"));

        verify(valueOps, times(1)).set(anyString(), eq("1"), any(Duration.class));
        verify(gpsAlertService, times(1)).alert(eq("ENTER_FENCE"), any(LocationEntity.class),
                any(Long.class), anyString());
    }

    @Test
    @DisplayName("Redis 异常：降级本地内存，仍能正确翻转与去抖")
    public void testRedisDownFallsBackToLocalState() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.hasKey(anyString())).thenThrow(new RuntimeException("redis down"));
        ReflectionTestUtils.setField(consumer, "redisTemplate", redisTemplate);

        invokeCheck(location("116.5", "39.5"));
        invokeCheck(location("116.5", "39.5"));
        invokeCheck(location("118.0", "41.0"));

        verify(gpsAlertService, times(1)).alert(eq("ENTER_FENCE"), any(LocationEntity.class),
                any(Long.class), anyString());
        verify(gpsAlertService, times(1)).alert(eq("EXIT_FENCE"), any(LocationEntity.class),
                any(Long.class), anyString());
    }

    @Test
    @DisplayName("坐标非法 / 无围栏：不产生任何告警")
    public void testInvalidCoordAndEmptyFences() {
        invokeCheck(location("abc", "39.5"));
        verify(gpsAlertService, never()).alert(anyString(), any(LocationEntity.class), any(), anyString());

        when(scopeBaseClient.getFences()).thenReturn(List.of());
        invokeCheck(location("116.5", "39.5"));
        verify(gpsAlertService, never()).alert(anyString(), any(LocationEntity.class), any(), anyString());
    }
}
