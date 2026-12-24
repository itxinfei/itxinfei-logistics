package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.client.TruckBaseClient;
import com.itxinfei.logistics.config.GpsAlertSettings;
import com.itxinfei.logistics.service.GpsAlertService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * GPS 心跳离线扫描的分布式租约测试（A-1）
 *
 * <p>{@code scanOfflineTrucks} 是 {@code @Scheduled}，多实例部署时每实例各扫一轮，
 * 会把 VEHICLE_OFFLINE 告警按实例数放大。这里验证：拿到租约才真正调 base 置离线，
 * 抢不到/Redis 不可用时分别跳过或降级执行。</p>
 */
public class RabbitGpsTraceConsumerOfflineScanTest {

    private RabbitGpsTraceConsumer consumer;
    private TruckBaseClient truckBaseClient;
    private GpsAlertService gpsAlertService;
    private GpsAlertSettings gpsAlertSettings;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() {
        consumer = new RabbitGpsTraceConsumer();
        truckBaseClient = mock(TruckBaseClient.class);
        gpsAlertService = mock(GpsAlertService.class);
        gpsAlertSettings = mock(GpsAlertSettings.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);

        when(gpsAlertSettings.heartbeatTimeoutMinutes()).thenReturn(30L);
        when(truckBaseClient.markOffline(any())).thenReturn(0);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        ReflectionTestUtils.setField(consumer, "truckBaseClient", truckBaseClient);
        ReflectionTestUtils.setField(consumer, "gpsAlertService", gpsAlertService);
        ReflectionTestUtils.setField(consumer, "gpsAlertSettings", gpsAlertSettings);
        ReflectionTestUtils.setField(consumer, "defaultTenantId", 1L);
        ReflectionTestUtils.setField(consumer, "offlineScanIntervalMs", 60000L);
    }

    @Test
    @DisplayName("抢到租约：正常调用 base 置离线")
    public void testAcquiredLockRunsScan() {
        ReflectionTestUtils.setField(consumer, "redisTemplate", redisTemplate);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        consumer.scanOfflineTrucks();

        verify(truckBaseClient, times(1)).markOffline(any());
    }

    @Test
    @DisplayName("租约被其他实例持有：本轮直接跳过，不调 base")
    public void testLockHeldByOtherSkipsScan() {
        ReflectionTestUtils.setField(consumer, "redisTemplate", redisTemplate);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(false);

        consumer.scanOfflineTrucks();

        verify(truckBaseClient, never()).markOffline(any());
    }

    @Test
    @DisplayName("Redis 未装配：降级为直接执行，不因缺锁停摆")
    public void testRedisAbsentDegradesToRun() {
        // 不注入 redisTemplate（保持 null）
        consumer.scanOfflineTrucks();

        verify(truckBaseClient, times(1)).markOffline(any());
    }

    @Test
    @DisplayName("Redis 抖动：降级为直接执行并告警，不停摆")
    public void testRedisFailureDegradesToRun() {
        ReflectionTestUtils.setField(consumer, "redisTemplate", redisTemplate);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenThrow(new RuntimeException("connection refused"));

        consumer.scanOfflineTrucks();

        verify(truckBaseClient, times(1)).markOffline(any());
    }
}
