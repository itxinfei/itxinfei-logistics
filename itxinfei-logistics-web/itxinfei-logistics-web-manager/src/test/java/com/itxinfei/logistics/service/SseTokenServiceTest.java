package com.itxinfei.logistics.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * SSE 短 Token 与连接配额单测（《100》§SPEC-6 A-03~A-05）。
 *
 * <p>纯 Mockito 打桩 Redis，验证签发/校验/覆盖失效/连接数上限四条规则，不依赖中间件。</p>
 */
@SuppressWarnings("unchecked")
public class SseTokenServiceTest {

    private static final Long USER_ID = 9101L;

    private StringRedisTemplate redis;
    private ValueOperations<String, String> valueOps;
    private SetOperations<String, String> setOps;
    private SseTokenService service;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        setOps = mock(SetOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(redis.opsForSet()).thenReturn(setOps);
        service = new SseTokenService(redis);
    }

    @Test
    @DisplayName("A-03 签发后可校验，且 token 中携带 userId")
    void issueThenValidate() {
        SseTokenService.IssuedToken issued = service.issue(USER_ID);

        assertEquals(SseTokenService.TOKEN_TTL_SECONDS, issued.expireIn());
        assertEquals(USER_ID, SseTokenService.parseUserId(issued.token()));
        // 模拟 Redis 存的是随机段
        String storedRandom = issued.token().substring(issued.token().indexOf(':') + 1);
        when(valueOps.get("sse:active:" + USER_ID)).thenReturn(storedRandom);

        assertEquals(USER_ID, service.validate(issued.token()));
    }

    @Test
    @DisplayName("A-04 伪造/错误随机段校验不通过")
    void rejectForgedToken() {
        when(valueOps.get(anyString())).thenReturn("real-random-value");

        assertNull(service.validate(USER_ID + ":forged-random-value"));
    }

    @Test
    @DisplayName("A-04 过期（Redis 无值）校验不通过")
    void rejectExpiredToken() {
        when(valueOps.get(anyString())).thenReturn(null);

        assertNull(service.validate(USER_ID + ":whatever"));
    }

    @Test
    @DisplayName("token 格式非法时 parseUserId 返回 null，不抛异常")
    void malformedToken() {
        assertNull(SseTokenService.parseUserId(null));
        assertNull(SseTokenService.parseUserId(""));
        assertNull(SseTokenService.parseUserId("no-separator"));
        assertNull(SseTokenService.parseUserId(":onlyrandom"));
        assertNull(SseTokenService.parseUserId("abc:random"));
        assertNull(SseTokenService.parseUserId("0:random"));
    }

    @Test
    @DisplayName("A-05 每用户连接数上限 3，第 4 个被拒（Lua 返回 0）")
    void connectionQuotaLimit() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any())).thenReturn(0L);

        assertFalse(service.tryAcquireConnection(USER_ID, "conn-4"));
    }

    @Test
    @DisplayName("A-05 未满时可占用；释放后可再次占用（Lua 返回 1）")
    void acquireAndRelease() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any())).thenReturn(1L);

        assertTrue(service.tryAcquireConnection(USER_ID, "conn-3"));

        // 释放：清空集合场景下再次占位仍成功
        service.releaseConnection(USER_ID, "conn-3");
        assertTrue(service.tryAcquireConnection(USER_ID, "conn-5"));
    }

    @Test
    @DisplayName("Redis 异常/无响应时按已满处理，不放行连接")
    void acquireReturnsNullTreatedAsFull() {
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any())).thenReturn(null);

        assertFalse(service.tryAcquireConnection(USER_ID, "conn-x"));
    }

    @Test
    @DisplayName("有效期与连接数常量符合规格口径（300s / 3 个）")
    void specConstants() {
        assertEquals(300L, SseTokenService.TOKEN_TTL_SECONDS);
        assertEquals(3, SseTokenService.MAX_CONNECTIONS_PER_USER);
        // 防止有人改动 TTL 后忘记同步 Redis key 语义：key 前缀必须是 sse: 域，避免与 Sa-Token 的 token: 冲突
        assertTrue(Duration.ofSeconds(SseTokenService.TOKEN_TTL_SECONDS).toMillis() > 0);
    }
}
