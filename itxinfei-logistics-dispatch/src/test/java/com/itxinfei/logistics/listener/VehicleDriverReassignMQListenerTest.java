package com.itxinfei.logistics.listener;

import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.event.DriverStatusChangedEvent;
import com.itxinfei.logistics.event.VehicleStatusChangedEvent;
import com.itxinfei.logistics.service.IReassignService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自动改派监听器单测（《85》批 16 · CAP-02）。
 *
 * <p>覆盖：故障事件触发编排、恢复事件不触发、Redis SETNX 去重挡住 MQ 重投、
 * 租户上下文建立后 finally 清理（防线程复用串租户）。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
class VehicleDriverReassignMQListenerTest {

    private VehicleDriverReassignMQListener listener;
    private IReassignService reassignService;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private ObjectMapper objectMapper;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() {
        listener = new VehicleDriverReassignMQListener();
        reassignService = mock(IReassignService.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        objectMapper = mock(ObjectMapper.class);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);

        ReflectionTestUtils.setField(listener, "reassignService", reassignService);
        ReflectionTestUtils.setField(listener, "redisTemplate", redisTemplate);
        ReflectionTestUtils.setField(listener, "objectMapper", objectMapper);
    }

    private VehicleStatusChangedEvent vehicleEvent(String changeType) {
        return new VehicleStatusChangedEvent(100L, changeType, "车辆故障", null);
    }

    @Test
    @DisplayName("车辆故障：触发自动改派编排，处理后占用去重窗口")
    void shouldTriggerReassignOnFaultMark() throws Exception {
        VehicleStatusChangedEvent event = vehicleEvent(VehicleStatusChangedEvent.FAULT_MARK);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);

        listener.handleVehicleStatusChanged("{}");

        verify(reassignService).reassignByTruck(100L, "车辆故障");
        verify(valueOps).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("同一事件重投：去重窗口内跳过，不重复编排")
    void shouldSkipDuplicateWithinWindow() throws Exception {
        VehicleStatusChangedEvent event = vehicleEvent(VehicleStatusChangedEvent.FAULT_MARK);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);
        // 模拟键已存在（上一次已成功处理并回写）
        when(redisTemplate.hasKey(anyString())).thenReturn(true);

        listener.handleVehicleStatusChanged("{}");

        verify(reassignService, never()).reassignByTruck(any(), any());
        verify(valueOps, never()).setIfAbsent(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("恢复类事件（解除故障）：只记日志，不做改派")
    void shouldIgnoreResumeEvent() throws Exception {
        VehicleStatusChangedEvent event = vehicleEvent(VehicleStatusChangedEvent.FAULT_CLEAR);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);

        listener.handleVehicleStatusChanged("{}");

        verify(reassignService, never()).reassignByTruck(any(), any());
    }

    @Test
    @DisplayName("司机离岗：按司机维度编排，并在结束后清理租户上下文")
    void shouldHandleDriverOffDutyAndClearTenant() throws Exception {
        DriverStatusChangedEvent event =
                new DriverStatusChangedEvent(300L, 100L, DriverStatusChangedEvent.OFF_DUTY, "司机离岗", null);
        when(objectMapper.readValue(anyString(), eq(DriverStatusChangedEvent.class))).thenReturn(event);

        listener.handleDriverStatusChanged("{}");

        verify(reassignService).reassignByDriver(300L, 100L, "司机离岗");
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    @DisplayName("租户随事件建立：带 tenantId 时处理后不残留")
    void shouldNotLeakTenantContext() throws Exception {
        VehicleStatusChangedEvent event = vehicleEvent(VehicleStatusChangedEvent.FAULT_MARK);
        // 事件体 tenantId 由发布端补齐，这里模拟一条带租户的事件
        ReflectionTestUtils.setField(event, "tenantId", 1L);
        when(objectMapper.readValue(anyString(), eq(VehicleStatusChangedEvent.class))).thenReturn(event);

        listener.handleVehicleStatusChanged("{}");

        verify(reassignService, times(1)).reassignByTruck(100L, "车辆故障");
        assertNull(TenantContextHolder.getTenantId());
    }
}
