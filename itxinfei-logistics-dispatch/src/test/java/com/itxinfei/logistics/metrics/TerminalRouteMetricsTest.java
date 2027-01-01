/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：M3 末端路径重算指标埋点自测（《113》未做清单第 6 条收口）
 */
package com.itxinfei.logistics.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 只锁「打点名与 tag 是否符合口径」，并验真实数值（count/total/mean），
 * 不用 mock —— SimpleMeterRegistry 零依赖、不启 Spring。
 *
 * <p>对应《113》未做清单第 6 条：末端偏离触发的求解耗时/结果此前「只落日志与告警计数」，
 * 本测试保证 {@code tms.terminal.route.*} 五项指标真的可量化、可读数。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("末端路径重算指标")
class TerminalRouteMetricsTest {

    private SimpleMeterRegistry registry;
    private TerminalRouteMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new TerminalRouteMetrics(registry);
    }

    @Test
    @DisplayName("触发按原因打标：偏离与手动分开计数")
    void triggeredTaggedByReason() {
        metrics.recordTriggered("COURIER_ROUTE_DEVIATE");
        metrics.recordTriggered("COURIER_ROUTE_DEVIATE");
        metrics.recordTriggered("MANUAL");

        assertEquals(2.0, registry.get("tms.terminal.route.triggered")
                .tag("reason", "COURIER_ROUTE_DEVIATE").counter().count());
        assertEquals(1.0, registry.get("tms.terminal.route.triggered")
                .tag("reason", "MANUAL").counter().count());
    }

    @Test
    @DisplayName("成功按引擎打标：OR_TOOLS 与 LOCAL_GREEDY 不混桶")
    void solvedTaggedByEngine() {
        metrics.recordSolved("OR_TOOLS");
        metrics.recordSolved("LOCAL_GREEDY");
        metrics.recordSolved("LOCAL_GREEDY");

        assertEquals(1.0, registry.get("tms.terminal.route.solved")
                .tag("engine", "OR_TOOLS").counter().count());
        assertEquals(2.0, registry.get("tms.terminal.route.solved")
                .tag("engine", "LOCAL_GREEDY").counter().count());
    }

    @Test
    @DisplayName("未回写按结论打标：点数不足与失败分开")
    void skippedTaggedByOutcome() {
        metrics.recordSkipped("NOT_ENOUGH_POINTS");
        metrics.recordSkipped("FAILED");

        assertEquals(1.0, registry.get("tms.terminal.route.skipped")
                .tag("outcome", "NOT_ENOUGH_POINTS").counter().count());
        assertEquals(1.0, registry.get("tms.terminal.route.skipped")
                .tag("outcome", "FAILED").counter().count());
    }

    @Test
    @DisplayName("求解耗时记录真实毫秒：条数、总量、均值可对账")
    void solveMillisRecordsRealValues() {
        metrics.recordSolveMillis(120L);
        metrics.recordSolveMillis(280L);

        var summary = registry.get("tms.terminal.route.solve.millis").summary();
        assertEquals(2, summary.count(), "两次求解应记 2 条");
        assertEquals(400.0, summary.totalAmount(), 0.001, "总耗时应为 120+280");
        assertEquals(200.0, summary.mean(), 0.001, "均值应为 200ms");
        assertNotNull(summary.max(), "存在样本时 max 非空");
    }

    @Test
    @DisplayName("总行驶距离记录真实米数")
    void totalMetersRecordsRealValues() {
        metrics.recordTotalMeters(8_000L);
        metrics.recordTotalMeters(12_500L);

        var summary = registry.get("tms.terminal.route.meters").summary();
        assertEquals(2, summary.count());
        assertEquals(20_500.0, summary.totalAmount(), 0.001, "总距离应为 8000+12500");
    }
}
