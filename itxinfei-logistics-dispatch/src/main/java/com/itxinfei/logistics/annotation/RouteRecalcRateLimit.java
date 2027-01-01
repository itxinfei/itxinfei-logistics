package com.itxinfei.logistics.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 路径重算频控注解（M3《113》§SPEC-2.4，口径 A）。
 *
 * <p>语义：同一条排线在 {@code windowMinutes} 内最多重算 {@code limit} 次；第 {@code limit + 1} 次起
 * 不再进入重算主流程，并进入 {@code downgradeMinutes} 降频期——降频期内每次触发直接丢弃，
 * 降频期结束自动恢复原窗口计数。</p>
 *
 * <p>为什么不用 resilience4j 的 {@code @RateLimiter}：它的限流器实例名必须预先注册，
 * 而本场景的限流维度是「每条排线」（key=planId），按排线动态建实例会无限膨胀。
 * 因此这里用声明式注解 + Redis 计数实现同等语义，配置项与《113》§2.4 一一对应。</p>
 *
 * <p>属性值 &le; 0 表示「用配置」，即
 * {@code itxinfei-logistics.route-recalc.rate-limit-count / -minutes / -downgrade-minutes}。
 * 切面只对返回 {@code RecalcResult} 的方法生效，命中限流时短路返回 {@code RATE_LIMITED}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RouteRecalcRateLimit {

    /** Redis key 前缀，默认与手写时期保持同一口径 {@code tms:route:recalc:} */
    String keyPrefix() default "tms:route:recalc:";

    /** 窗口内允许的重算次数；&le;0 取配置 */
    int limit() default -1;

    /** 频控窗口（分钟）；&le;0 取配置 */
    long windowMinutes() default -1;

    /** 超限后的降频期（分钟）；&le;0 取配置 */
    long downgradeMinutes() default -1;
}
