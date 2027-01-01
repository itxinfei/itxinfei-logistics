/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：智能路径重算（M3《113》）业务指标埋点
 */
package com.itxinfei.logistics.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 路径重算业务指标（M3《113》§SPEC-2/§SPEC-5，R2 业务指标埋点）。
 *
 * <p>与 {@code OrderMetrics} 同风格：Micrometer 直接打点，不用 {@code @Timed} AOP（规避自调用/代理失效）；
 * {@code MeterRegistry} 由 spring-boot-starter-actuator 自动装配并经 itxinfei-logistics-common 传递，无需新增依赖。</p>
 *
 * <p>指标清单（前缀 {@code tms.route.recalc.}，经 {@code /actuator/prometheus} 输出）：</p>
 * <ul>
 *   <li>{@code triggered}：进入重算主流程的次数，tag {@code reason}（T1/T2/T3/MANUAL）；</li>
 *   <li>{@code accepted}：生成「待调度确认」建议的次数（真正可能改线的触发）；</li>
 *   <li>{@code rejected}：未生成建议的次数，tag {@code outcome}（NO_PLAN/INVALID/NO_CANDIDATE/NOT_IMPROVED/CAS_FAIL）；</li>
 *   <li>{@code rate_limited}：被频控闸门丢弃的次数（{@code RATE_LIMITED}）；</li>
 *   <li>{@code save.minutes}：生效时新旧线路的分钟差分布（原 - 新，负值说明新路线更慢，仍按实记录）；</li>
 *   <li>{@code push.result}：司机站内信投递结果，tag {@code result=success|fail}（待推箱失败不计入，见 DriverRouteNotifyService）。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Component
public class RouteRecalcMetrics {

    private final MeterRegistry registry;
    private final Counter accepted;
    private final Counter rateLimited;
    private final Counter pushSuccess;
    private final Counter pushFail;
    private final DistributionSummary saveMinutes;

    /** 触发原因/拒绝结论是开放集合，按 tag 值惰性建 Counter（Micrometer 对同名同 tag 返回同一实例） */
    private final ConcurrentMap<String, Counter> triggeredByReason = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Counter> rejectedByOutcome = new ConcurrentHashMap<>();

    public RouteRecalcMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.accepted = Counter.builder("tms.route.recalc.accepted")
                .description("生成待确认重算建议的次数")
                .register(registry);
        this.rateLimited = Counter.builder("tms.route.recalc.rate_limited")
                .description("被频控丢弃的重算次数")
                .register(registry);
        this.pushSuccess = Counter.builder("tms.route.recalc.push")
                .tag("result", "success")
                .description("改道站内信投递成功次数")
                .register(registry);
        this.pushFail = Counter.builder("tms.route.recalc.push")
                .tag("result", "fail")
                .description("改道站内信投递失败次数")
                .register(registry);
        this.saveMinutes = DistributionSummary.builder("tms.route.recalc.save.minutes")
                .description("生效时新旧线路预计时长差（原-新，分钟）")
                .baseUnit("minutes")
                .register(registry);
    }

    /** 触发一次重算（已进入主流程，未被频控拦截） */
    public void recordTriggered(String reason) {
        triggeredByReason.computeIfAbsent(String.valueOf(reason), r ->
                Counter.builder("tms.route.recalc.triggered")
                        .description("路径重算触发次数（按原因）")
                        .tag("reason", r)
                        .register(registry)).increment();
    }

    /** 生成待确认建议（accepted） */
    public void recordAccepted() {
        accepted.increment();
    }

    /** 未生成建议，{@code outcome} 取 RecalcStatus 名称（NO_PLAN/INVALID/NO_CANDIDATE/NOT_IMPROVED/CAS_FAIL） */
    public void recordRejected(String outcome) {
        rejectedByOutcome.computeIfAbsent(String.valueOf(outcome), o ->
                Counter.builder("tms.route.recalc.rejected")
                        .description("未生成建议的次数（按结论）")
                        .tag("outcome", o)
                        .register(registry)).increment();
    }

    /** 命中频控被丢弃 */
    public void recordRateLimited() {
        rateLimited.increment();
    }

    /** 司机站内信投递成功 */
    public void recordPushSuccess() {
        pushSuccess.increment();
    }

    /** 司机站内信投递失败 */
    public void recordPushFail() {
        pushFail.increment();
    }

    /** 记录生效时长的分钟差（原 - 新）；任一为空则跳过 */
    public void recordSaveMinutes(Integer oldMinutes, Integer newMinutes) {
        if (oldMinutes == null || newMinutes == null) {
            return;
        }
        saveMinutes.record(oldMinutes - newMinutes);
    }
}
