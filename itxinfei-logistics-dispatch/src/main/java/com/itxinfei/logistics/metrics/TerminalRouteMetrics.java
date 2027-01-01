/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：末端路径重算（《109》§SPEC-5）业务指标埋点
 */
package com.itxinfei.logistics.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 末端路线重算指标（《109》§SPEC-5，前缀 {@code tms.terminal.route.}）。
 *
 * <p>与 {@link RouteRecalcMetrics} 同风格：Micrometer 直接打点，不用 {@code @Timed} AOP。</p>
 *
 * <p>指标清单（经 {@code /actuator/prometheus} 输出）：</p>
 * <ul>
 *   <li>{@code triggered}：触发次数，tag {@code reason}（COURIER_ROUTE_DEVIATE/MANUAL）；</li>
 *   <li>{@code solved}：成功回写次数，tag {@code engine}（OR_TOOLS/LOCAL_GREEDY）；</li>
 *   <li>{@code skipped}：未回写次数，tag {@code outcome}（NOT_ENOUGH_POINTS/FAILED）；</li>
 *   <li>{@code solve.millis}：求解耗时分布（不含取数与回写）；</li>
 *   <li>{@code meters}：新顺序总行驶距离分布（米）。</li>
 * </ul>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Component
public class TerminalRouteMetrics {

    private final MeterRegistry registry;
    private final DistributionSummary solveMillis;
    private final DistributionSummary totalMeters;
    private final ConcurrentMap<String, Counter> triggeredByReason = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Counter> solvedByEngine = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Counter> skippedByOutcome = new ConcurrentHashMap<>();

    public TerminalRouteMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.solveMillis = DistributionSummary.builder("tms.terminal.route.solve.millis")
                .description("末端路线求解耗时（毫秒）")
                .baseUnit("milliseconds")
                .register(registry);
        this.totalMeters = DistributionSummary.builder("tms.terminal.route.meters")
                .description("末端路线总行驶距离（米）")
                .baseUnit("meters")
                .register(registry);
    }

    /** 触发一次末端重算 */
    public void recordTriggered(String reason) {
        // 必须 increment：只 register 不打点的话运行态读到的触发数恒为 0（2026-12-31 补测时发现）
        counter(triggeredByReason, "tms.terminal.route.triggered",
                "末端路线重算触发次数（按原因）", "reason", String.valueOf(reason)).increment();
    }

    /** 求解并回写成功 */
    public void recordSolved(String engine) {
        counter(solvedByEngine, "tms.terminal.route.solved",
                "末端路线重算成功次数（按引擎）", "engine", String.valueOf(engine)).increment();
    }

    /** 未回写（点数不足 / 求解或回写失败） */
    public void recordSkipped(String outcome) {
        counter(skippedByOutcome, "tms.terminal.route.skipped",
                "末端路线重算未回写次数（按结论）", "outcome", String.valueOf(outcome)).increment();
    }

    /** 求解耗时（毫秒） */
    public void recordSolveMillis(long millis) {
        solveMillis.record(millis);
    }

    /** 新顺序总行驶距离（米） */
    public void recordTotalMeters(long meters) {
        totalMeters.record(meters);
    }

    private Counter counter(ConcurrentMap<String, Counter> cache, String name,
                            String description, String tagKey, String tagValue) {
        return cache.computeIfAbsent(tagValue, v -> Counter.builder(name)
                .description(description)
                .tag(tagKey, v)
                .register(registry));
    }
}
