/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：T2 时间窗口监控（《113》§SPEC-2.1 T2）口径测试
 */
package com.itxinfei.logistics.task;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 只锁两件纯函数：进度阈值判定 {@code shouldTrigger} 与任务参数解析 {@code parseTenantIds}，
 * 不启 Spring（XXL-JobHelper 静态方法依赖执行上下文，runJob 走真实调度链路验证）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("T2 时间窗口监控")
class RouteProgressMonitorTest {

    private static final double RATIO = 0.40;

    @Test
    @DisplayName("临界值：已耗时恰好等于 40% 触发（>= 语义）")
    void boundaryInclusive() {
        assertTrue(RouteProgressMonitor.shouldTrigger(40, BigDecimal.valueOf(100), RATIO));
        assertFalse(RouteProgressMonitor.shouldTrigger(39, BigDecimal.valueOf(100), RATIO));
    }

    @Test
    @DisplayName("等价剩余时间口径：阈值 60% ↔ 剩余不足 40%")
    void equivalentToRemainingWindow() {
        // shouldTrigger(elapsed, total, ratio) 即「已耗时 >= ratio × 总时长」；
        // ratio=0.60 时，已耗时 59（剩余 41%）不触发，已耗时 60（剩余 40%）触发。
        assertFalse(RouteProgressMonitor.shouldTrigger(59, BigDecimal.valueOf(100), 0.60));
        assertTrue(RouteProgressMonitor.shouldTrigger(60, BigDecimal.valueOf(100), 0.60));
    }

    @Test
    @DisplayName("小数时长按精确乘法比较，不受 long 截断影响")
    void decimalTotalComparedExactly() {
        // 99.5 × 0.40 = 39.8 → 已耗时 40 触发，39 不触发
        BigDecimal total = new BigDecimal("99.5");
        assertTrue(RouteProgressMonitor.shouldTrigger(40, total, RATIO));
        assertFalse(RouteProgressMonitor.shouldTrigger(39, total, RATIO));
    }

    @Test
    @DisplayName("脏数据不触发：时长缺失/非正/已耗时为负一律判否")
    void dirtyDataNeverTriggers() {
        assertFalse(RouteProgressMonitor.shouldTrigger(10, null, RATIO));
        assertFalse(RouteProgressMonitor.shouldTrigger(10, BigDecimal.ZERO, RATIO));
        assertFalse(RouteProgressMonitor.shouldTrigger(10, BigDecimal.valueOf(-5), RATIO));
        assertFalse(RouteProgressMonitor.shouldTrigger(-1, BigDecimal.valueOf(100), RATIO));
    }

    @Test
    @DisplayName("阈值越界保护：<=0 恒触发；>=1 需跑满全程")
    void thresholdOutOfRangeGuarded() {
        assertTrue(RouteProgressMonitor.shouldTrigger(0, BigDecimal.valueOf(100), 0));
        assertFalse(RouteProgressMonitor.shouldTrigger(99, BigDecimal.valueOf(100), 1.0));
        assertTrue(RouteProgressMonitor.shouldTrigger(100, BigDecimal.valueOf(100), 1.0));
    }

    @Test
    @DisplayName("tenantIds 解析：逗号分隔去重、忽略非法与非正、大小写不敏感")
    void parseTenantIdsRobust() {
        assertEquals(List.of(1L, 2L), RouteProgressMonitor.parseTenantIds("tenantIds=1,2"));
        assertEquals(List.of(1L, 2L), RouteProgressMonitor.parseTenantIds("TENANTIDS=1, 2 ,x,0,-3"));
        assertEquals(List.of(7L), RouteProgressMonitor.parseTenantIds("其他=abc;tenantIds=7"));
        assertTrue(RouteProgressMonitor.parseTenantIds(null).isEmpty());
        assertTrue(RouteProgressMonitor.parseTenantIds("").isEmpty());
        assertTrue(RouteProgressMonitor.parseTenantIds("foo=1,2").isEmpty());
    }
}
