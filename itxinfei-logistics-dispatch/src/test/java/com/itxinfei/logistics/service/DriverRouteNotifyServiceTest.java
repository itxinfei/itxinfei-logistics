/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：M3 司机端改道通知（站内信 + Redis 待推箱）口径测试
 */
package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.event.DriverRouteChangeNotice;
import com.itxinfei.logistics.event.RouteRecalcKeys;
import com.itxinfei.logistics.feign.NotifyFeign;
import com.itxinfei.logistics.feign.DriverJobFeign;
import com.itxinfei.logistics.metrics.RouteRecalcMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 锁住四件事：司机解析、待推箱 key/TTL/内容、站内信四类口径参数、解析不到司机时两步都跳过。
 */
@DisplayName("司机端改道通知")
public class DriverRouteNotifyServiceTest {

    private static final Long PLAN_ID = 100L;
    private static final Long WORK_TASK_ID = 900L;
    private static final Long DRIVER_ID = 800L;

    private DriverJobFeign driverJobFeign;
    private NotifyFeign notifyFeign;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RouteRecalcMetrics routeRecalcMetrics;
    private DriverRouteNotifyService service;

    @BeforeEach
    void setUp() {
        driverJobFeign = mock(DriverJobFeign.class);
        notifyFeign = mock(NotifyFeign.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        routeRecalcMetrics = mock(RouteRecalcMetrics.class);

        service = new DriverRouteNotifyService();
        ReflectionTestUtils.setField(service, "driverJobFeign", driverJobFeign);
        ReflectionTestUtils.setField(service, "notifyFeign", notifyFeign);
        ReflectionTestUtils.setField(service, "redisTemplate", redisTemplate);
        ReflectionTestUtils.setField(service, "objectMapper", new ObjectMapper());
        ReflectionTestUtils.setField(service, "routeRecalcMetrics", routeRecalcMetrics);
    }

    @Test
    @DisplayName("正常路径：写待推箱 + 投调度指令类站内信（需回执）")
    void notifiesDriverWithPendingBoxAndInSiteMessage() throws Exception {
        when(driverJobFeign.findAllByTaskTransportIds(List.of(WORK_TASK_ID)))
                .thenReturn(Collections.singletonList(job(DRIVER_ID)));
        when(notifyFeign.push(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(true);

        service.notifyRouteChanged(plan(), 2,
                BigDecimal.valueOf(100), BigDecimal.valueOf(70), 120, 85, "DEVIATE_ROUTE");

        // 待推箱：key / TTL / JSON 摘要
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(key.capture(), any(String.class), ttl.capture());
        assertEquals(RouteRecalcKeys.LAST_ROUTE_UPDATE_KEY_PREFIX + DRIVER_ID, key.getValue());
        assertEquals(Duration.ofDays(7), ttl.getValue());

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(anyString(), payload.capture(), any(Duration.class));
        DriverRouteChangeNotice notice = new ObjectMapper().readValue(payload.getValue(),
                DriverRouteChangeNotice.class);
        assertEquals(PLAN_ID, notice.routePlanId());
        assertEquals(2, notice.routeVersion());
        assertEquals(0, new BigDecimal("30").compareTo(notice.distanceReductionKm()));
        assertEquals(35, notice.timeReductionMinutes());
        assertTrue(notice.titleText().contains("路线已"));
        assertTrue(notice.contentText().contains("30 km"));
        assertTrue(notice.contentText().contains("35 min"));

        // 站内信：type=2 调度指令、businessType/node 口径、需回执
        verify(notifyFeign).push(eq(1), eq(DRIVER_ID), eq(2),
                eq(RouteRecalcKeys.BUSINESS_TYPE_ROUTE_CHANGED), eq(PLAN_ID),
                eq(RouteRecalcKeys.NODE_ROUTE_CHANGED), any(), any(), eq(true));
    }

    @Test
    @DisplayName("解析不到司机（作业单为空）：不写待推箱、不投站内信")
    void skipsWhenDriverNotResolved() {
        when(driverJobFeign.findAllByTaskTransportIds(List.of(WORK_TASK_ID)))
                .thenReturn(Collections.emptyList());

        service.notifyRouteChanged(plan(), 2, BigDecimal.TEN, BigDecimal.ONE, 10, 5, "MANUAL");

        verify(valueOperations, never()).set(anyString(), any(String.class), any(Duration.class));
        verify(notifyFeign, never()).push(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("排线没有运输任务：直接跳过，不打远程")
    void skipsWhenNoWorkTask() {
        RoutePlanEntity plan = plan();
        plan.setWorkTaskId(null);

        service.notifyRouteChanged(plan, 2, BigDecimal.TEN, BigDecimal.ONE, 10, 5, "MANUAL");

        verify(driverJobFeign, never()).findAllByTaskTransportIds(any());
        verify(valueOperations, never()).set(anyString(), any(String.class), any(Duration.class));
    }

    @Test
    @DisplayName("作业单查询异常：降级跳过，不抛给调用方")
    void degradesWhenJobQueryFails() {
        when(driverJobFeign.findAllByTaskTransportIds(List.of(WORK_TASK_ID)))
                .thenThrow(new RuntimeException("work down"));

        service.notifyRouteChanged(plan(), 2, BigDecimal.TEN, BigDecimal.ONE, 10, 5, "MANUAL");

        verify(valueOperations, never()).set(anyString(), any(String.class), any(Duration.class));
    }

    @Test
    @DisplayName("新路线更长时不渲染节省量：字段为 null，文案回落到版本号")
    void noReductionWhenNewRouteWorse() {
        when(driverJobFeign.findAllByTaskTransportIds(List.of(WORK_TASK_ID)))
                .thenReturn(Collections.singletonList(job(DRIVER_ID)));

        service.notifyRouteChanged(plan(), 3,
                BigDecimal.valueOf(70), BigDecimal.valueOf(100), 85, 120, "MANUAL");

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(anyString(), payload.capture(), any(Duration.class));
        DriverRouteChangeNotice notice = parse(payload.getValue());
        assertNull(notice.distanceReductionKm());
        assertNull(notice.timeReductionMinutes());
        assertFalse(notice.contentText().contains("km"));
    }

    @Test
    @DisplayName("Redis 写失败：仍然投站内信（待推箱只是补发补充）")
    void stillPushesWhenRedisFails() throws Exception {
        when(driverJobFeign.findAllByTaskTransportIds(List.of(WORK_TASK_ID)))
                .thenReturn(Collections.singletonList(job(DRIVER_ID)));
        when(notifyFeign.push(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(true);
        org.mockito.Mockito.doThrow(new RuntimeException("redis down"))
                .when(valueOperations).set(anyString(), any(String.class), any(Duration.class));

        service.notifyRouteChanged(plan(), 2, BigDecimal.TEN, BigDecimal.ONE, 10, 5, "MANUAL");

        verify(notifyFeign).push(eq(1), eq(DRIVER_ID), eq(2),
                eq(RouteRecalcKeys.BUSINESS_TYPE_ROUTE_CHANGED), eq(PLAN_ID),
                eq(RouteRecalcKeys.NODE_ROUTE_CHANGED), any(), any(), eq(true));
    }

    private DriverRouteChangeNotice parse(String json) {
        try {
            return new ObjectMapper().readValue(json, DriverRouteChangeNotice.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private DriverJobDTO job(Long driverId) {
        DriverJobDTO dto = new DriverJobDTO();
        dto.setDriverId(driverId);
        dto.setTaskTransportId(WORK_TASK_ID);
        return dto;
    }

    private RoutePlanEntity plan() {
        RoutePlanEntity plan = new RoutePlanEntity();
        plan.setId(PLAN_ID);
        plan.setPlanNo("RP20261231001");
        plan.setWorkTaskId(WORK_TASK_ID);
        plan.setLineId(500L);
        plan.setPendingLineId(501L);
        return plan;
    }
}
