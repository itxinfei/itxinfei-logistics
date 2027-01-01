package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.event.DriverStatusChangedEvent;
import com.itxinfei.logistics.event.VehicleStatusChangedEvent;
import com.itxinfei.logistics.service.loadplan.ITransportTaskReassignFlagService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 车辆/司机状态事件监听器单测（《85》批 15/16）：纯 Mockito。
 *
 * <p>重点验证幂等闸门语义：先查后做、成功后才占用窗口——保证消费异常进死信重投后仍能重试。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
class VehicleDriverStatusMQListenerTest {

    private ObjectMapper objectMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private ITransportTaskReassignFlagService flagService;
    private VehicleDriverStatusMQListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = mock(ObjectMapper.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        flagService = mock(ITransportTaskReassignFlagService.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        listener = new VehicleDriverStatusMQListener();
        ReflectionTestUtils.setField(listener, "objectMapper", objectMapper);
        ReflectionTestUtils.setField(listener, "redisTemplate", redisTemplate);
        ReflectionTestUtils.setField(listener, "reassignFlagService", flagService);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    private String jsonOf(Object event) throws Exception {
        // mock 的 readValue 直接返回目标对象，这里只需给出一个非空报文占位
        return "{\"eventType\":\"X\"}";
    }

    @Test
    @DisplayName("车辆故障标记：首次处理→挂起；成功后写入去重键")
    void shouldPauseVehicleAndMarkProcessed() throws Exception {
        VehicleStatusChangedEvent event = new VehicleStatusChangedEvent(
                100L, VehicleStatusChangedEvent.FAULT_MARK, "故障", 1L);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(flagService.pauseByTruck(eq(100L), any())).thenReturn(3);

        listener.handleVehicleStatusChanged(jsonOf(event));

        verify(flagService).pauseByTruck(eq(100L), eq("故障"));
        verify(valueOps).setIfAbsent(anyString(), eq("1"), any(Duration.class));
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("同一事件已在窗口内成功处理：跳过且不触碰业务服务")
    void shouldSkipDuplicateEvent() throws Exception {
        VehicleStatusChangedEvent event = new VehicleStatusChangedEvent(
                100L, VehicleStatusChangedEvent.FAULT_MARK, "故障", 1L);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);
        when(redisTemplate.hasKey(anyString())).thenReturn(true);

        listener.handleVehicleStatusChanged(jsonOf(event));

        verify(flagService, never()).pauseByTruck(any(), any());
        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("车辆解除故障：恢复挂起")
    void shouldResumeVehicle() throws Exception {
        VehicleStatusChangedEvent event = new VehicleStatusChangedEvent(
                100L, VehicleStatusChangedEvent.FAULT_CLEAR, null, 1L);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(flagService.resumeByTruck(100L)).thenReturn(1);

        listener.handleVehicleStatusChanged(jsonOf(event));

        verify(flagService).resumeByTruck(100L);
    }

    @Test
    @DisplayName("司机下班：按作业单反查任务挂起")
    void shouldPauseByDriver() throws Exception {
        DriverStatusChangedEvent event = new DriverStatusChangedEvent(
                300L, 100L, DriverStatusChangedEvent.OFF_DUTY, "下班", 1L);
        when(objectMapper.readValue(anyString(), eq(DriverStatusChangedEvent.class))).thenReturn(event);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);

        listener.handleDriverStatusChanged(jsonOf(event));

        verify(flagService).pauseByDriver(300L, 100L, "下班");
    }

    @Test
    @DisplayName("事件缺少主体ID：不处理也不抛错")
    void shouldIgnoreEventWithoutSubject() throws Exception {
        VehicleStatusChangedEvent event = new VehicleStatusChangedEvent(
                null, VehicleStatusChangedEvent.FAULT_MARK, "故障", 1L);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);

        listener.handleVehicleStatusChanged(jsonOf(event));

        verify(flagService, never()).pauseByTruck(any(), any());
    }

    @Test
    @DisplayName("消费异常：抛出以进入死信，且不写去重键（保证可重投）")
    void shouldThrowOnFailureAndNotMarkProcessed() throws Exception {
        VehicleStatusChangedEvent event = new VehicleStatusChangedEvent(
                100L, VehicleStatusChangedEvent.FAULT_MARK, "故障", 1L);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(flagService.pauseByTruck(any(), any())).thenThrow(new IllegalStateException("db down"));

        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> listener.handleVehicleStatusChanged(jsonOf(event)));

        // 关键：失败不得占用去重窗口，否则死信重投后会被自己挡住
        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }
}
