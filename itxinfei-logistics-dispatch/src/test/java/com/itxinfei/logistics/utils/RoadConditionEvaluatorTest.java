/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：T3 路况触发判定（《113》§SPEC-2.1 T3）口径测试
 */
package com.itxinfei.logistics.utils;

import com.itxinfei.logistics.common.geo.DrivingRoute;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 只锁 {@link RoadConditionEvaluator} 的纯函数口径，不启 Spring。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@DisplayName("T3 路况触发判定")
class RoadConditionEvaluatorTest {

    private static DrivingRoute route(Integer level, Boolean event) {
        DrivingRoute route = new DrivingRoute();
        route.setWorstTrafficLevel(level);
        route.setTrafficEvent(event);
        return route;
    }

    @Test
    @DisplayName("拥堵达阈值触发；低于阈值不触发")
    void congestedAtThresholdTriggers() {
        assertTrue(RoadConditionEvaluator.evaluate(route(3, null), 3).triggered());
        assertTrue(RoadConditionEvaluator.evaluate(route(4, null), 3).triggered());
        assertFalse(RoadConditionEvaluator.evaluate(route(2, null), 3).triggered());
    }

    @Test
    @DisplayName("未知不等于畅通：未返回路况字段一律不触发")
    void unknownNeverTriggers() {
        assertFalse(RoadConditionEvaluator.evaluate(route(null, null), 3).triggered());
        assertFalse(RoadConditionEvaluator.evaluate(route(null, Boolean.FALSE), 3).triggered());
    }

    @Test
    @DisplayName("降级直线不含路况，永远不触发（否则凭空改线）")
    void fallbackNeverTriggers() {
        DrivingRoute fallback = route(4, Boolean.TRUE);
        fallback.setIsFallback(true);
        assertFalse(RoadConditionEvaluator.evaluate(fallback, 3).triggered());
    }

    @Test
    @DisplayName("交通事件触发；明确无事件不触发")
    void trafficEventVerdict() {
        assertTrue(RoadConditionEvaluator.evaluate(route(1, Boolean.TRUE), 3).triggered());
        assertFalse(RoadConditionEvaluator.evaluate(route(1, Boolean.FALSE), 3).triggered());
    }

    @Test
    @DisplayName("阈值越界回落默认值 3；null 路线不触发")
    void thresholdGuard() {
        assertTrue(RoadConditionEvaluator.evaluate(route(3, null), 0).triggered());
        assertFalse(RoadConditionEvaluator.evaluate(route(2, null), 9).triggered());
        assertFalse(RoadConditionEvaluator.evaluate(null, 3).triggered());
    }
}
