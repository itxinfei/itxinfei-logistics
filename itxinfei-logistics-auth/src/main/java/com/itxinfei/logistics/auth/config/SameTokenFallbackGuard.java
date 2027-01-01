package com.itxinfei.logistics.auth.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.same.SaSameUtil;
import com.itxinfei.logistics.auth.common.BizException;
import com.itxinfei.logistics.common.interceptor.SameTokenRedisFallback;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Same-Token 校验的 Redis 故障降级守卫（《110》§3.3 场景 4）。
 *
 * <p>背景：本服务 {@code /internal/**} 端点只受 Same-Token 一道保护（登录校验对该前缀放行），
 * 而 Same-Token 常量存在 Redis 里。2026-12-31 实测：Redis 不可用时
 * {@code SaSameUtil.checkCurrentRequestToken()} 直接抛 {@code RedisConnectionException}，
 * 请求干等 2.5 秒连接超时后由兜底处理器转成 HTTP 500「系统繁忙」——既是业务中断，也没有可识别的语义。</p>
 *
 * <p>降级判定与单体版共用 {@link SameTokenRedisFallback}（快照 + 10 秒熔断 + Redis 异常识别），
 * 本类只负责把它接进 Spring MVC 拦截链并把失败转成 503 语义，**不重复实现判定逻辑**，
 * 避免微服务与单体两种形态漂移。</p>
 *
 * <p><b>安全边界</b>：真正的 Same-Token 不匹配（{@code SameTokenInvalidException}）照旧上抛，
 * 由 {@code SaTokenExceptionHandler} 转 401，不会被兜底变成放行口子。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class SameTokenFallbackGuard {

    /** 与 R.fail 的 code 口径一致：缓存不可用用 503，别混成 500「系统繁忙」或 401「非法来源」 */
    private static final int SERVICE_UNAVAILABLE = 503;

    /**
     * 网关来源校验（替代直接调用 {@code SaSameUtil.checkCurrentRequestToken()}）。
     *
     * @throws BizException 缓存不可用且无法用本地快照放行时抛 503
     */
    public void check() {
        String presented = headerValue();
        if (SameTokenRedisFallback.inBreakerWindow()) {
            // 熔断窗口内：已知 Redis 不可用，不再等一次连接超时
            if (SameTokenRedisFallback.matchesSnapshot(presented)) {
                log.debug("[降级] 熔断窗口内，Same-Token 按本地快照放行 uri={}", requestPath());
                return;
            }
            throw new BizException(SERVICE_UNAVAILABLE, "鉴权缓存不可用，请稍后重试");
        }
        try {
            SaSameUtil.checkCurrentRequestToken();
            // 校验通过才记快照，天然保持最新
            SameTokenRedisFallback.recordSnapshot(SaSameUtil.getTokenNh());
            SameTokenRedisFallback.resetBreaker();
        } catch (Exception e) {
            if (!SameTokenRedisFallback.redisUnavailable(e)) {
                // Same-Token 真不匹配等业务异常：原样上抛，由 SameTokenInvalidException handler 转 401
                throw e;
            }
            // 已知是缓存故障：短路后续 10 秒，别让每个请求都赔一次连接超时
            SameTokenRedisFallback.tripBreaker();
            if (SameTokenRedisFallback.matchesSnapshot(presented)) {
                log.warn("[降级] Redis 不可用，Same-Token 按本地快照放行 uri={} err={}（{} 秒内短路）",
                        requestPath(), rootMessage(e), SameTokenRedisFallback.breakerWindowSeconds());
                return;
            }
            log.error("[降级] Redis 不可用且无可放行的本地快照 uri={} hasSnapshot={} err={}",
                    requestPath(), SameTokenRedisFallback.hasSnapshot(), rootMessage(e));
            throw new BizException(SERVICE_UNAVAILABLE, "鉴权缓存不可用，请稍后重试");
        }
    }

    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }

    private static String headerValue() {
        try {
            return SaHolder.getRequest().getHeader(SaSameUtil.SAME_TOKEN);
        } catch (Exception e) {
            return null;
        }
    }

    private static String requestPath() {
        try {
            return SaHolder.getRequest().getRequestPath();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
