package com.itxinfei.logistics.service.support;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 自取核销失败计数与锁定单测（《108》Q-V25）。
 *
 * <p>覆盖：首次失败设窗口、达阈值锁定并改 TTL、锁定期不续期、check 读锁定与剩余分钟、
 * 成功清理、阈值 0 关闭保护、Redis 故障降级放行。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
public class PickupVerifyAttemptGuardTest {

    private static final String ORDER_KEY = PickupVerifyAttemptGuard.KEY_PREFIX + "order:1";
    private static final String MEMBER_KEY = PickupVerifyAttemptGuard.KEY_PREFIX + "member:9";
    private static final int LIMIT = 5;
    private static final long WINDOW = 30L;
    private static final long LOCK = 15L;

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> ops;
    private PickupVerifyAttemptGuard guard;

    @BeforeEach
    @SuppressWarnings("unchecked")
    public void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(ops);
        guard = new PickupVerifyAttemptGuard(redisTemplate);
    }

    private PickupVerifyAttemptGuard.PickupAttemptState recordFailure() {
        return guard.recordFailure(PickupVerifyAttemptGuard.KEY_PREFIX, 1L, 9L, LIMIT, WINDOW, LOCK);
    }

    private PickupVerifyAttemptGuard.PickupAttemptState check() {
        return guard.check(PickupVerifyAttemptGuard.KEY_PREFIX, 1L, 9L, LIMIT, WINDOW, LOCK);
    }

    @Test
    @DisplayName("首次失败：只设计数窗口，不锁定，剩 4 次")
    public void firstFailureStartsWindow() {
        when(ops.increment(ORDER_KEY)).thenReturn(1L);
        when(ops.increment(MEMBER_KEY)).thenReturn(1L);

        PickupVerifyAttemptGuard.PickupAttemptState state = recordFailure();

        assertFalse(state.locked());
        assertEquals(1, state.failCount());
        assertEquals(LIMIT - 1, state.remainingAttempts());
        verify(redisTemplate).expire(ORDER_KEY, Duration.ofMinutes(WINDOW));
        verify(redisTemplate).expire(MEMBER_KEY, Duration.ofMinutes(WINDOW));
    }

    @Test
    @DisplayName("达阈值：锁定并把 TTL 改成锁定时长")
    public void reachingLimitLocks() {
        when(ops.increment(ORDER_KEY)).thenReturn((long) LIMIT);
        when(ops.increment(MEMBER_KEY)).thenReturn(1L);

        PickupVerifyAttemptGuard.PickupAttemptState state = recordFailure();

        assertTrue(state.locked());
        assertEquals(0, state.remainingAttempts());
        assertEquals(LOCK, state.remainMinutes());
        verify(redisTemplate).expire(ORDER_KEY, Duration.ofMinutes(LOCK));
    }

    @Test
    @DisplayName("锁定期间继续失败：不再续期，避免锁定被无限延长")
    public void failureAfterLockDoesNotRenew() {
        when(ops.increment(ORDER_KEY)).thenReturn((long) LIMIT + 1);
        when(ops.increment(MEMBER_KEY)).thenReturn((long) LIMIT + 1);

        PickupVerifyAttemptGuard.PickupAttemptState state = recordFailure();

        assertTrue(state.locked());
        verify(redisTemplate, never()).expire(anyString(), eq(Duration.ofMinutes(LOCK)));
    }

    @Test
    @DisplayName("check：计数达阈值时按 TTL 报剩余分钟")
    public void checkReadsLockRemainingMinutes() {
        when(ops.get(ORDER_KEY)).thenReturn(String.valueOf(LIMIT));
        when(ops.get(MEMBER_KEY)).thenReturn(null);
        when(redisTemplate.getExpire(ORDER_KEY, TimeUnit.SECONDS)).thenReturn(600L);

        PickupVerifyAttemptGuard.PickupAttemptState state = check();

        assertTrue(state.locked());
        assertEquals(10, state.remainMinutes());
        assertEquals(0, state.remainingAttempts());
    }

    @Test
    @DisplayName("check：未达阈值时返回剩余可试次数")
    public void checkReportsRemainingAttempts() {
        when(ops.get(ORDER_KEY)).thenReturn("2");
        when(ops.get(MEMBER_KEY)).thenReturn(null);

        PickupVerifyAttemptGuard.PickupAttemptState state = check();

        assertFalse(state.locked());
        assertEquals(3, state.remainingAttempts());
    }

    @Test
    @DisplayName("核销成功：清空订单与会员两维度计数")
    public void clearRemovesBothKeys() {
        guard.clear(1L, 9L);

        verify(redisTemplate).delete(ORDER_KEY);
        verify(redisTemplate).delete(MEMBER_KEY);
    }

    @Test
    @DisplayName("阈值 <= 0：关闭保护，不访问 Redis")
    public void disabledWhenLimitNotPositive() {
        PickupVerifyAttemptGuard.PickupAttemptState state =
                guard.recordFailure(PickupVerifyAttemptGuard.KEY_PREFIX, 1L, 9L, 0, WINDOW, LOCK);

        assertFalse(state.locked());
        verifyNoInteractions(ops);
    }

    @Test
    @DisplayName("Redis 故障：降级放行并标记，不阻断真实客户取件")
    public void degradedAllowWhenRedisDown() {
        when(ops.increment(anyString())).thenThrow(new RuntimeException("redis down"));

        PickupVerifyAttemptGuard.PickupAttemptState state = recordFailure();

        assertFalse(state.locked());
        assertTrue(state.degraded());
    }

    @Test
    @DisplayName("无会员ID：只按订单维度计数")
    public void nullMemberOnlyCountsOrder() {
        when(ops.increment(ORDER_KEY)).thenReturn(1L);

        PickupVerifyAttemptGuard.PickupAttemptState state =
                guard.recordFailure(PickupVerifyAttemptGuard.KEY_PREFIX, 1L, null, LIMIT, WINDOW, LOCK);

        assertEquals(1, state.failCount());
        verify(ops, times(1)).increment(anyString());
        verify(ops, never()).increment(MEMBER_KEY);
    }
}
