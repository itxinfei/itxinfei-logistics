package com.itxinfei.logistics.gateway.filter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 网关限流过滤器单测（Q-X62：匿名表单公开提交新增第 5 档）。
 *
 * <p>覆盖：POST 表单提交超限 429、GET render 不计表单桶、总开关关闭不触达 Redis、
 * Redis 异常 fail-open 放行。Lua 计数与既有四档同一条链路，不重复测。</p>
 */
@DisplayName("网关限流过滤器")
class RateLimitFilterTest {

    private static final String IP = "1.2.3.4";

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static MockServerWebExchange exchange(String method, String path) {
        MockServerHttpRequest request = "POST".equals(method)
                ? MockServerHttpRequest.post(path).build()
                : MockServerHttpRequest.get(path).build();
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        // 真实 IP 由 RequestSanitizeFilter 解析后放入属性，这里直接模拟其产物
        exchange.getRequest().getAttributes().put(RequestSanitizeFilter.ATTR_REAL_IP, IP);
        return exchange;
    }

    private static RateLimitFilter newFilter(ReactiveStringRedisTemplate redis) throws Exception {
        RateLimitFilter filter = new RateLimitFilter(redis);
        setField(filter, "rateLimitEnabled", true);
        setField(filter, "formPublicPerMinute", 10L);
        setField(filter, "ipPerMinute", 5000L);
        setField(filter, "userPerMinute", 1000L);
        return filter;
    }

    @SuppressWarnings("unchecked")
    private static void stubCounter(ReactiveStringRedisTemplate redis, long count) {
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), ArgumentMatchers.<List<String>>any(),
                ArgumentMatchers.<Object>any())).thenReturn(Flux.just(count));
    }

    @Test
    @DisplayName("POST 匿名表单提交超过阈值：429")
    void postFormPublicOverLimitReturns429() throws Exception {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        stubCounter(redis, 11L);
        RateLimitFilter filter = newFilter(redis);
        MockServerWebExchange exchange = exchange("POST", "/api/auth/forms/public/leave_a/data");
        GatewayFilterChain chain = mock(GatewayFilterChain.class);

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, exchange.getResponse().getStatusCode());
        // 429 分支不再向下游转发
        verify(chain, org.mockito.Mockito.never()).filter(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("GET 表单渲染不占表单提交桶（正常填表不被误伤）")
    void getFormPublicRenderNotLimited() throws Exception {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        List<String> countedKeys = new java.util.ArrayList<>();
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                ArgumentMatchers.<List<String>>any(), ArgumentMatchers.<Object>any()))
                .thenAnswer(inv -> {
                    countedKeys.addAll(inv.getArgument(1));
                    return Flux.just(1L);
                });
        RateLimitFilter filter = newFilter(redis);
        MockServerWebExchange exchange = exchange("GET", "/api/auth/forms/public/leave_a/render");
        // 模拟 ForwardSameTokenFilter 已解析并写入登录态（否则匿名属性为 null 无法写入 ConcurrentHashMap）
        exchange.getAttributes().put(GatewayIdentity.ATTR_LOGIN_ID, "1");
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(exchange)).thenReturn(Mono.empty());

        filter.filter(exchange, chain).block();

        assertNull(exchange.getResponse().getStatusCode());
        verify(chain).filter(exchange);
        assertTrue(countedKeys.stream().noneMatch(k -> k.startsWith("xinfei:rl:form-public:")),
                "GET render 不得计入匿名表单提交桶，实际计数 key=" + countedKeys);
    }

    @Test
    @DisplayName("总开关关闭：直接放行且不产生 Redis 计数")
    void disabledPassThroughWithoutRedis() throws Exception {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        RateLimitFilter filter = newFilter(redis);
        setField(filter, "rateLimitEnabled", false);
        MockServerWebExchange exchange = exchange("POST", "/api/v1/forms/public/leave_a/data");
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(exchange)).thenReturn(Mono.empty());

        filter.filter(exchange, chain).block();

        verify(chain).filter(exchange);
        verifyNoInteractions(redis);
    }

    @Test
    @DisplayName("Redis 计数异常：fail-open 放行（限流不得反成单点故障）")
    void redisErrorFailOpen() throws Exception {
        ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), ArgumentMatchers.<List<String>>any(),
                ArgumentMatchers.<Object>any())).thenReturn(Flux.error(new IllegalStateException("redis down")));
        RateLimitFilter filter = newFilter(redis);
        MockServerWebExchange exchange = exchange("POST", "/api/auth/forms/public/leave_a/data");
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(exchange)).thenReturn(Mono.empty());

        filter.filter(exchange, chain).block();

        verify(chain).filter(exchange);
        assertNull(exchange.getResponse().getStatusCode());
    }
}



