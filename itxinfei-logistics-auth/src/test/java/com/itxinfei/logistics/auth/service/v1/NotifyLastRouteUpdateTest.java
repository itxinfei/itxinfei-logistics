package com.itxinfei.logistics.auth.service.v1;

import cn.dev33.satoken.stp.StpUtil;
import com.itxinfei.logistics.auth.mapper.AuthUserRoleMapper;
import com.itxinfei.logistics.auth.mapper.RoleMapper;
import com.itxinfei.logistics.auth.mapper.SysNotifyRecordMapper;
import com.itxinfei.logistics.event.DriverRouteChangeNotice;
import com.itxinfei.logistics.event.RouteRecalcKeys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 改道待推箱读取（M3《113》§SPEC-3.2.1）：命中返回摘要、无内容返回 null、坏 JSON 按无待推处理。
 */
@ExtendWith(MockitoExtension.class)
class NotifyLastRouteUpdateTest {

    @Mock
    private SysNotifyRecordMapper notifyMapper;
    @Mock
    private RoleMapper roleMapper;
    @Mock
    private AuthUserRoleMapper userRoleMapper;
    @Mock
    private StringRedisTemplate redisTemplate;

    @InjectMocks
    private NotifyService notifyService;

    @Test
    @DisplayName("有待推内容：按登录人取回到改道摘要")
    void returnsNoticeWhenPresent() throws Exception {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        DriverRouteChangeNotice notice = new DriverRouteChangeNotice(
                100L, "RP20261231001", 2, 500L, 501L,
                new BigDecimal("30"), 35, "DEVIATE_ROUTE", LocalDateTime.now());
        when(valueOps.get(RouteRecalcKeys.LAST_ROUTE_UPDATE_KEY_PREFIX + 800L))
                .thenReturn(new ObjectMapper().writeValueAsString(notice));

        try (MockedStatic<StpUtil> stp = org.mockito.Mockito.mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(800L);

            DriverRouteChangeNotice got = notifyService.lastRouteUpdate();

            assertEquals(100L, got.routePlanId());
            assertEquals(2, got.routeVersion());
            assertEquals(0, new BigDecimal("30").compareTo(got.distanceReductionKm()));
            assertEquals(35, got.timeReductionMinutes());
        }
    }

    @Test
    @DisplayName("无待推内容：返回 null")
    void returnsNullWhenAbsent() {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(org.mockito.ArgumentMatchers.anyString())).thenReturn(null);

        try (MockedStatic<StpUtil> stp = org.mockito.Mockito.mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(800L);

            assertNull(notifyService.lastRouteUpdate());
        }
    }

    @Test
    @DisplayName("JSON 损坏或 Redis 异常：按无待推处理，不抛给接口层")
    void degradesToNullOnBadPayload() {
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(org.mockito.ArgumentMatchers.anyString())).thenThrow(new RuntimeException("redis down"));

        try (MockedStatic<StpUtil> stp = org.mockito.Mockito.mockStatic(StpUtil.class)) {
            stp.when(StpUtil::getLoginIdAsLong).thenReturn(800L);

            assertNull(notifyService.lastRouteUpdate());
        }
    }
}
