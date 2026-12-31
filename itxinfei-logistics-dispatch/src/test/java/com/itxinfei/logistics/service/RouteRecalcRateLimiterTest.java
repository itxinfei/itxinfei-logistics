/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：M3 路径重算频控（《113》§SPEC-2.4）语义测试
 */
package com.itxinfei.logistics.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 锁住频控三件事：窗口内前 N 次放行、第 N+1 次起拒绝并进入降频期、Redis 故障降级放行。
 * key 口径与注解化之前保持一致（tms:route:recalc:{planId}）。
 */
@DisplayName("路径重算频控")
public class RouteRecalcRateLimiterTest {

    private static final Long PLAN_ID = 100L;

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RouteRecalcRateLimiter limiter;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        limiter = new RouteRecalcRateLimiter(redisTemplate);
        ReflectionTestUtils.setField(limiter, "limit", 2);
        ReflectionTestUtils.setField(limiter, "windowMinutes", 10L);
        ReflectionTestUtils.setField(limiter, "downgradeMinutes", 30L);
    }

    @Test
    @DisplayName("窗口内第 1 次：放行，并按窗口时长设置 TTL")
    void firstTrigger_allowedWithWindowTtl() {
        when(valueOperations.increment(anyString())).thenReturn(1L);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertTrue(decision.allowed());
        assertFalse(decision.degraded());
        assertEquals(1L, decision.count());
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(redisTemplate).expire(anyString(), ttl.capture());
        assertEquals(Duration.ofMinutes(10), ttl.getValue());
    }

    @Test
    @DisplayName("窗口内第 2 次（=上限）：仍放行，不重复设置 TTL")
    void secondTrigger_stillAllowedWithoutRenewingTtl() {
        when(valueOperations.increment(anyString())).thenReturn(2L);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertTrue(decision.allowed());
        assertEquals(2L, decision.count());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("第 3 次（超限首个）：拒绝，并把 TTL 改为降频期 30 分钟")
    void thirdTrigger_rejectedAndEntersDowngrade() {
        when(valueOperations.increment(anyString())).thenReturn(3L);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertFalse(decision.allowed());
        assertFalse(decision.degraded());
        assertEquals(3L, decision.count());
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(redisTemplate).expire(anyString(), ttl.capture());
        assertEquals(Duration.ofMinutes(30), ttl.getValue());
    }

    @Test
    @DisplayName("降频期内的后续触发：仍然拒绝，且不续期（只设一次降频 TTL）")
    void laterTriggersInDowngrade_rejectedWithoutExtending() {
        when(valueOperations.increment(anyString())).thenReturn(4L);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertFalse(decision.allowed());
        assertEquals(4L, decision.count());
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("Redis 不可用：降级放行，不抛异常")
    void redisDown_degradesToAllow() {
        when(valueOperations.increment(anyString())).thenThrow(new RuntimeException("redis down"));

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertTrue(decision.allowed());
        assertTrue(decision.degraded());
    }

    @Test
    @DisplayName("key 前缀为 tms:route:recalc:{planId}，与历史键同口径")
    void keyPrefixMatchesLegacy() {
        when(valueOperations.increment(anyString())).thenReturn(1L);

        limiter.tryAcquire(PLAN_ID);

        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).increment(key.capture());
        assertEquals("tms:route:recalc:" + PLAN_ID, key.getValue());
    }

    @Test
    @DisplayName("注解显式参数优先于配置：窗口 5 分钟 / 上限 1 / 降频 7 分钟")
    void explicitParamsOverrideConfig() {
        when(valueOperations.increment(anyString())).thenReturn(2L);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision =
                limiter.tryAcquire("tms:test:", PLAN_ID, 1, 5, 7);

        assertFalse(decision.allowed());
        ArgumentCaptor<Duration> ttl = ArgumentCaptor.forClass(Duration.class);
        verify(redisTemplate).expire(anyString(), ttl.capture());
        assertEquals(Duration.ofMinutes(7), ttl.getValue());
    }

    @Test
    @DisplayName("计数返回 null：按降级放行处理")
    void nullCount_degradesToAllow() {
        when(valueOperations.increment(anyString())).thenReturn(null);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertTrue(decision.allowed());
        assertTrue(decision.degraded());
    }

    @Test
    @DisplayName("默认入口 tryAcquire(planId) 走配置值：上限 2")
    void defaultEntryUsesConfiguredLimit() {
        when(valueOperations.increment(anyString())).thenReturn(3L);

        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = limiter.tryAcquire(PLAN_ID);

        assertFalse(decision.allowed());
        verify(redisTemplate, times(1)).expire(anyString(), any(Duration.class));
    }
}
