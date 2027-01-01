package com.itxinfei.logistics.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 路径重算频控（M3《113》§SPEC-2.4）：按排线维度的 Redis 计数窗口。
 *
 * <p>语义：窗口内第 1..N 次放行；第 N+1 次起拒绝，并把该 key 的存活期改成「降频期」，
 * 降频期内后续触发一律拒绝且不续期（避免持续触发把降频无限延长），
 * 降频期到期后 key 自然消失，重新进入正常窗口。</p>
 *
 * <p>Redis 不可用时降级放行并告警——频控是增值保护，不能因它阻塞重算主链路。</p>
 *
 * <p>key 前缀 {@code tms:route:recalc:} 与注解化之前的手写实现保持同一口径，
 * 历史遗留的 Redis 键无需清理即可平滑接管。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Component
public class RouteRecalcRateLimiter {

    /** 频控 Redis key 前缀（口径唯一，禁止第二处拼写） */
    public static final String KEY_PREFIX = "tms:route:recalc:";

    private final StringRedisTemplate redisTemplate;

    @Value("${itxinfei-logistics.route-recalc.rate-limit-count:2}")
    private int limit;

    @Value("${itxinfei-logistics.route-recalc.rate-limit-minutes:10}")
    private long windowMinutes;

    @Value("${itxinfei-logistics.route-recalc.rate-limit-downgrade-minutes:30}")
    private long downgradeMinutes;

    public RouteRecalcRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 按当前配置判定某排线本次能否重算
     *
     * @param planId 排线id
     * @return 判定结果（是否放行、当前计数、是否降级放行）
     */
    public RouteRecalcLimitDecision tryAcquire(Long planId) {
        return tryAcquire(KEY_PREFIX, planId, limit, windowMinutes, downgradeMinutes);
    }

    /**
     * 显式参数的判定入口（供切面在注解覆盖了配置值时调用，也便于单测直接锁语义）。
     *
     * <p>三个参数 &le; 0 时回落到本类注入的配置值——注解里写 -1 就代表「用配置」。</p>
     */
    public RouteRecalcLimitDecision tryAcquire(String keyPrefix, Long planId,
                                               int limit, long windowMinutes, long downgradeMinutes) {
        int effectiveLimit = limit > 0 ? limit : this.limit;
        long effectiveWindow = windowMinutes > 0 ? windowMinutes : this.windowMinutes;
        long effectiveDowngrade = downgradeMinutes > 0 ? downgradeMinutes : this.downgradeMinutes;
        String key = (keyPrefix == null || keyPrefix.isBlank()) ? KEY_PREFIX + planId : keyPrefix + planId;
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count == null) {
                log.warn("[路径重算] 频控计数返回空，降级放行: planId={}", planId);
                return RouteRecalcLimitDecision.degradedAllow();
            }
            if (count == 1L) {
                redisTemplate.expire(key, Duration.ofMinutes(effectiveWindow));
            }
            if (count <= effectiveLimit) {
                return new RouteRecalcLimitDecision(true, count, false);
            }
            // 首次超限：把 TTL 改成降频期；后续命中不再续期
            if (count == effectiveLimit + 1L) {
                redisTemplate.expire(key, Duration.ofMinutes(effectiveDowngrade));
            }
            return new RouteRecalcLimitDecision(false, count, false);
        } catch (Exception e) {
            log.warn("[路径重算] 频控 Redis 不可用，本次降级放行: planId={}", planId, e);
            return RouteRecalcLimitDecision.degradedAllow();
        }
    }

    /**
     * 频控判定结果
     *
     * @param allowed  是否放行
     * @param count    当前窗口计数（降级放行时为 0）
     * @param degraded 是否因 Redis 故障降级放行
     */
    public record RouteRecalcLimitDecision(boolean allowed, long count, boolean degraded) {

        public static RouteRecalcLimitDecision degradedAllow() {
            return new RouteRecalcLimitDecision(true, 0L, true);
        }
    }
}
