package com.itxinfei.logistics.aspect;

import com.itxinfei.logistics.DTO.RecalcResult;
import com.itxinfei.logistics.annotation.RouteRecalcRateLimit;
import com.itxinfei.logistics.entity.RoutePlanEntity;
import com.itxinfei.logistics.enums.RouteRecalcStatus;
import com.itxinfei.logistics.metrics.RouteRecalcMetrics;
import com.itxinfei.logistics.service.RouteRecalcRateLimiter;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

/**
 * {@link RouteRecalcRateLimit} 切面：重算主流程入口的频控闸门。
 *
 * <p>放在方法之前而不是 service 内部手写，是为了让「谁能重算」在代码里一眼可见（注解即声明），
 * 且限流语义只有一处实现（{@link RouteRecalcRateLimiter}）。</p>
 *
 * <p>命中频控时短路返回 {@code RATE_LIMITED}，不进入取线路、评分、写建议等任何步骤；
 * 参数里找不到排线实体时放行并告警——切面只拦「已知排线的重算」，不做定位。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Slf4j
@Aspect
@Component
public class RouteRecalcRateLimitAspect {

    private final RouteRecalcRateLimiter rateLimiter;
    private final RouteRecalcMetrics metrics;

    public RouteRecalcRateLimitAspect(RouteRecalcRateLimiter rateLimiter, RouteRecalcMetrics metrics) {
        this.rateLimiter = rateLimiter;
        this.metrics = metrics;
    }

    @Around("@annotation(routeRecalcRateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RouteRecalcRateLimit routeRecalcRateLimit)
            throws Throwable {
        RoutePlanEntity plan = resolvePlan(joinPoint);
        if (plan == null || plan.getId() == null) {
            log.warn("[路径重算] 频控切面未识别到排线参数，本次放行: method={}",
                    joinPoint.getSignature().toShortString());
            return joinPoint.proceed();
        }
        RouteRecalcRateLimiter.RouteRecalcLimitDecision decision = rateLimiter.tryAcquire(
                routeRecalcRateLimit.keyPrefix(), plan.getId(),
                routeRecalcRateLimit.limit(), routeRecalcRateLimit.windowMinutes(),
                routeRecalcRateLimit.downgradeMinutes());

        if (!decision.allowed()) {
            metrics.recordRateLimited();
            log.info("[路径重算] 命中频控，丢弃: planId={}, count={}, degraded={}",
                    plan.getId(), decision.count(), decision.degraded());
            return RecalcResult.of(RouteRecalcStatus.RATE_LIMITED, plan.getId(),
                    "该排线最近已重算过，本次触发被频控丢弃");
        }
        return joinPoint.proceed();
    }

    /**
     * 从入参里找排线实体（本注解只标注在「已定位排线」的重算入口上）
     */
    private RoutePlanEntity resolvePlan(ProceedingJoinPoint joinPoint) {
        if (joinPoint.getArgs() == null) {
            return null;
        }
        for (Object arg : joinPoint.getArgs()) {
            if (arg instanceof RoutePlanEntity entity) {
                return entity;
            }
        }
        return null;
    }
}
