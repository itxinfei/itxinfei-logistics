/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：M3 路径重算指标埋点自测
 */
package com.itxinfei.logistics.metrics;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 只锁「打点名与 tag 是否符合口径」：SimpleMeterRegistry 零依赖，不启 Spring。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("路径重算指标")
class RouteRecalcMetricsTest {

    private SimpleMeterRegistry registry;
    private RouteRecalcMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new RouteRecalcMetrics(registry);
    }

    @Test
    @DisplayName("触发按原因打标")
    void triggeredTaggedByReason() {
        metrics.recordTriggered("TIME_WINDOW");
        metrics.recordTriggered("MANUAL");

        assertEquals(1.0, registry.get("tms.route.recalc.triggered").tag("reason", "TIME_WINDOW").counter().count());
        assertEquals(1.0, registry.get("tms.route.recalc.triggered").tag("reason", "MANUAL").counter().count());
    }

    @Test
    @DisplayName("采纳/拒绝/频控各自计数")
    void acceptedRejectedRateLimited() {
        metrics.recordAccepted();
        metrics.recordRejected("NOT_IMPROVED");
        metrics.recordRateLimited();

        assertEquals(1.0, registry.get("tms.route.recalc.accepted").counter().count());
        assertEquals(1.0, registry.get("tms.route.recalc.rejected").tag("outcome", "NOT_IMPROVED").counter().count());
        assertEquals(1.0, registry.get("tms.route.recalc.rate_limited").counter().count());
    }

    @Test
    @DisplayName("司机站内信投递成功/失败分两桶")
    void pushSuccessAndFail() {
        metrics.recordPushSuccess();
        metrics.recordPushFail();

        assertEquals(1.0, registry.get("tms.route.recalc.push").tag("result", "success").counter().count());
        assertEquals(1.0, registry.get("tms.route.recalc.push").tag("result", "fail").counter().count());
    }

    @Test
    @DisplayName("时长差记录原-新；缺值跳过")
    void saveMinutesRecordsDeltaAndSkipsMissing() {
        metrics.recordSaveMinutes(60, 45);
        metrics.recordSaveMinutes(null, 45);
        metrics.recordSaveMinutes(60, null);

        var summary = registry.get("tms.route.recalc.save.minutes").summary();
        assertEquals(1, summary.count(), "缺值不记录，只应有 1 条");
        assertEquals(15.0, summary.mean(), 0.001, "均值应为 原-新=15 分钟");
        assertNotNull(summary.max(), "存在样本时 max 非空");
    }
}
