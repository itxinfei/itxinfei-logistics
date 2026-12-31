package com.itxinfei.logistics.common.interceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Same-Token Redis 兜底工具（《110》§3.3 场景 4）。
 *
 * <p>微服务 auth 与单体 {@link SameTokenAuthInterceptor} 共用本类，所以这里覆盖的是
 * 两形态共同依赖的三条判定：Redis 异常识别、快照匹配、熔断窗口。</p>
 */
@DisplayName("Same-Token 本地兜底工具")
class SameTokenRedisFallbackTest {

    private static final String TOKEN = "same-token-value";

    @BeforeEach
    void setUp() {
        SameTokenRedisFallback.clearForTest();
    }

    @AfterEach
    void tearDown() {
        SameTokenRedisFallback.clearForTest();
    }

    @Test
    @DisplayName("无快照时任何凭证都不匹配：冷启动就挂 Redis 不能无条件放行")
    void testNoSnapshotNeverMatches() {
        assertFalse(SameTokenRedisFallback.hasSnapshot());
        assertFalse(SameTokenRedisFallback.matchesSnapshot(TOKEN));
        assertFalse(SameTokenRedisFallback.matchesSnapshot(null));
    }

    @Test
    @DisplayName("记过快照后只认同一个值")
    void testSnapshotMatchesExactValueOnly() {
        SameTokenRedisFallback.recordSnapshot(TOKEN);
        assertTrue(SameTokenRedisFallback.hasSnapshot());
        assertTrue(SameTokenRedisFallback.matchesSnapshot(TOKEN));
        assertFalse(SameTokenRedisFallback.matchesSnapshot("other"));
        assertFalse(SameTokenRedisFallback.matchesSnapshot(null));
    }

    @Test
    @DisplayName("空值不覆盖已有快照")
    void testBlankDoesNotOverwrite() {
        SameTokenRedisFallback.recordSnapshot(TOKEN);
        SameTokenRedisFallback.recordSnapshot("");
        SameTokenRedisFallback.recordSnapshot("   ");
        SameTokenRedisFallback.recordSnapshot(null);
        assertTrue(SameTokenRedisFallback.matchesSnapshot(TOKEN));
    }

    @Test
    @DisplayName("业务异常不能认作缓存不可用（Redis 类异常的正向识别由 auth 侧用例覆盖）")
    void testNonRedisExceptionIsFalse() {
        // common 的测试 classpath 里没有 spring-data-redis / lettuce —— 这正是本工具用类名前缀
        // 而非 instanceof 做判断的原因。Redis 异常被识别为 true 的那一半，由 auth 模块的
        // SameTokenFallbackGuardTest 用真实 RedisConnectionException 覆盖。
        assertFalse(SameTokenRedisFallback.redisUnavailable(
                new cn.dev33.satoken.exception.SameTokenInvalidException("无效Same-Token")));
        assertFalse(SameTokenRedisFallback.redisUnavailable(new IllegalStateException("x")));
        assertFalse(SameTokenRedisFallback.redisUnavailable(null));
    }

    @Test
    @DisplayName("熔断：触发后窗口内为真，reset 后立刻恢复")
    void testBreakerWindow() {
        assertFalse(SameTokenRedisFallback.inBreakerWindow());
        SameTokenRedisFallback.tripBreaker();
        assertTrue(SameTokenRedisFallback.inBreakerWindow());
        SameTokenRedisFallback.resetBreaker();
        assertFalse(SameTokenRedisFallback.inBreakerWindow());
        assertTrue(SameTokenRedisFallback.breakerWindowSeconds() > 0);
    }

    @Test
    @DisplayName("出站取快照：无快照返回 null，供路由过滤器决定是否注入头")
    void testSnapshotOrNull() {
        assertFalse(SameTokenRedisFallback.hasSnapshot());
        assertTrue(SameTokenRedisFallback.snapshotOrNull() == null);
        SameTokenRedisFallback.recordSnapshot(TOKEN);
        assertTrue(TOKEN.equals(SameTokenRedisFallback.snapshotOrNull()));
    }
}
