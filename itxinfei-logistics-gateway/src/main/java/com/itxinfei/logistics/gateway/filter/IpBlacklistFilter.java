package com.itxinfei.logistics.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * IP 黑名单过滤器（T-SEC-01/A1，P1-#12 残留收口）。
 *
 * <p>名单存 Redis SET（默认 key {@code xinfei:security:ip-blacklist}），元素支持 IPv4 精确地址与
 * CIDR 网段（如 {@code 1.2.3.4}、{@code 10.0.0.0/8}）；网关每 {@code refresh-seconds} 秒拉一次
 * 全量名单重建本地缓存，封禁/解封改 Redis 即可、无需重启网关，多实例共享同一份名单。</p>
 *
 * <p>真实 IP 复用 {@link RequestSanitizeFilter#ATTR_REAL_IP}（已按可信代理规则解析，防伪造 XFF）。</p>
 *
 * <p>失效口径：名单为空/未配置即不拦截；Redis 读取异常时 fail-open——沿用上一次本地缓存
 * （首次读取失败则为空名单=不拦），只告警不阻断业务，避免黑名单把网关变成单点故障。
 * 命中统一 403 JSON（与限流 429 同风格）。</p>
 *
 * <p>常用操作：<br>
 * 　封禁：{@code redis-cli SADD xinfei:security:ip-blacklist 1.2.3.4 10.0.0.0/8}<br>
 * 　解封：{@code redis-cli SREM xinfei:security:ip-blacklist 1.2.3.4}<br>
 * 　查看：{@code redis-cli SMEMBERS xinfei:security:ip-blacklist}</p>
 *
 * <p>order=-255：晚于 RequestSanitizeFilter(-300)（真实 IP 已就绪）、SecurityHeadersFilter(-260)
 * （响应带安全头），早于 RateLimitFilter(-250)、ForwardSameTokenFilter(-100)。</p>
 */
@Slf4j
@Component
public class IpBlacklistFilter implements GlobalFilter, Ordered {

    private final ReactiveStringRedisTemplate redis;

    /** 总开关，缺省打开（安全默认；需要整体停用时置 false，如名单误配应急） */
    @Value("${xinfei.security.ip-blacklist.enabled:true}")
    private boolean enabled;

    /** 名单 Redis key（SET 结构） */
    @Value("${xinfei.security.ip-blacklist.key:xinfei:security:ip-blacklist}")
    private String blacklistKey;

    /** 本地缓存刷新周期（秒）；到期后由下一次请求触发重新拉取 */
    @Value("${xinfei.security.ip-blacklist.refresh-seconds:30}")
    private long refreshSeconds;

    /** 本地缓存名单：整体替换（volatile），读不加锁 */
    private volatile IpMatcher blacklist = IpMatcher.parse("");

    private volatile long lastRefreshMillis = 0L;
    private volatile boolean loadedOnce = false;

    public IpBlacklistFilter(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        if (!enabled) {
            return chain.filter(exchange);
        }
        String ip = resolveRealIp(exchange);
        return isBlocked(ip).flatMap(blocked -> blocked
                ? forbidden(exchange, ip)
                : chain.filter(exchange));
    }

    @Override
    public int getOrder() {
        return -255;
    }

    /**
     * 判断是否命中名单：缓存过期时先从 Redis SET 拉全量名单重建缓存（重建动作为纯内存操作，
     * 并发请求同时触发只会多几次 SMEMBERS，结果一致、无正确性问题）。
     */
    private Mono<Boolean> isBlocked(String ip) {
        long now = System.currentTimeMillis();
        long intervalMillis = Math.max(refreshSeconds, 1L) * 1000L;
        if (!loadedOnce || now - lastRefreshMillis >= intervalMillis) {
            return redis.opsForSet().members(blacklistKey)
                    .map(String::trim)
                    .filter(item -> !item.isEmpty())
                    .collectList()
                    .defaultIfEmpty(List.of())
                    .map(members -> {
                        blacklist = IpMatcher.parse(members);
                        lastRefreshMillis = System.currentTimeMillis();
                        loadedOnce = true;
                        log.debug("[IP黑名单] 名单已刷新: key={}, 成员数={}", blacklistKey, members.size());
                        return blacklist.matches(ip);
                    })
                    .onErrorResume(e -> {
                        // fail-open：沿用旧缓存（首次失败即空名单），黑名单不得反噬网关可用性
                        log.warn("[IP黑名单] Redis 读取失败，fail-open 沿用本地缓存: key={}, reason={}",
                                blacklistKey, e.getMessage());
                        return Mono.just(blacklist.matches(ip));
                    });
        }
        return Mono.just(blacklist.matches(ip));
    }

    private Mono<Void> forbidden(ServerWebExchange exchange, String ip) {
        log.warn("[IP黑名单] 命中拦截: ip={}, path={}", ip, exchange.getRequest().getPath().value());
        return RequestSanitizeFilter.writeError(exchange, HttpStatus.FORBIDDEN, 403, "访问被拒绝");
    }

    /** 与 RateLimitFilter 同口径：优先取净化后的真实 IP，缺失回落 TCP 对端 */
    private String resolveRealIp(ServerWebExchange exchange) {
        String ip = exchange.getAttribute(RequestSanitizeFilter.ATTR_REAL_IP);
        if (ip == null || ip.isBlank()) {
            ip = exchange.getRequest().getRemoteAddress() == null
                    ? "unknown"
                    : String.valueOf(exchange.getRequest().getRemoteAddress().getAddress());
        }
        return ip;
    }
}
