/*
 * Copyright (c) 2026 itxinfei. All rights reserved.
 */
package com.itxinfei.logistics.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * 网关过载（舱壁打满 / 限流器拒绝）统一返回 503，而不是 500。
 *
 * <p>背景（2026-12-31 110 压测实测）：网关 default-filters 给每条路由套了 CircuitBreaker，
 * 舱壁超限抛 {@code io.github.resilience4j.bulkhead.BulkheadFullException}，被 Spring Boot
 * 默认 {@code DefaultErrorWebExceptionHandler} 兜成 HTTP 500。500 语义是"服务端出错"，
 * 客户端会以为请求参数有问题、不做退避重试；过载是瞬时可恢复的，按 HTTP 语义应为
 * 503 Service Unavailable + Retry-After。
 *
 * <p>为什么按类名字符串匹配而不用 instanceof：{@code resilience4j-bulkhead} 在
 * spring-cloud-starter-circuitbreaker-reactor-resilience4j 的依赖树里是 <b>runtime</b> scope
 * （见 mvn dependency:tree），编译期不可见。为了不改动依赖 scope 与版本，这里用类名判定；
 * 类名变更时行为会退化为原来的 500（不会更糟），异常类名取自本次压测日志实证。
 *
 * <p>只处理过载类异常：其余异常 {@code Mono.error(ex)} 原样交回后续处理器
 * （WebFlux 的异常处理器是链式 onErrorResume，不写响应即等于放行），不改变任何既有错误语义。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayOverloadExceptionHandler implements ErrorWebExceptionHandler {

    /** 舱壁打满（并发超过 max-concurrent-calls 且排队超时）。 */
    private static final String BULKHEAD_FULL = "io.github.resilience4j.bulkhead.BulkheadFullException";

    /** 限流器拒绝（resilience4j RequestNotPermitted）。 */
    private static final String REQUEST_NOT_PERMITTED = "io.github.resilience4j.ratelimiter.RequestNotPermitted";

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        Throwable root = rootCause(ex);
        // 响应已提交（下游已开始回写）时不能再改状态码，原样交回
        if (!isOverload(root) || exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }
        log.warn("[过载保护] {} {} → 503（{}）",
                exchange.getRequest().getMethod(),
                exchange.getRequest().getPath().value(),
                root.getClass().getSimpleName());
        exchange.getResponse().getHeaders().set("Retry-After", "1");
        return RequestSanitizeFilter.writeError(exchange, HttpStatus.SERVICE_UNAVAILABLE, 503,
                "网关繁忙，请稍后重试");
    }

    private boolean isOverload(Throwable t) {
        String name = t.getClass().getName();
        return BULKHEAD_FULL.equals(name) || REQUEST_NOT_PERMITTED.equals(name);
    }

    /** 穿透包装异常（CompletionException / IllegalStateException 等）找根因，最多 8 层防环。 */
    private Throwable rootCause(Throwable ex) {
        Throwable cur = ex;
        for (int i = 0; i < 8 && cur.getCause() != null && cur.getCause() != cur; i++) {
            cur = cur.getCause();
        }
        return cur;
    }
}
