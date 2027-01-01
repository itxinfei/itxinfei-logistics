package com.itxinfei.logistics.common.gps;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 停留类型决策树单测（《93》§SPEC-3.6：五级优先级 + 夜间时段边界）。
 *
 * <p>放在 common 与分类器同包：在线识别（netty）与夜间回填（base）共用同一份实现，
 * 测试跟着实现走，任何一侧单独改动都会在这里暴露。</p>
 */
@DisplayName("停留类型推断决策树")
class StayTypeClassifierTest {

    private static final double LNG = 116.0;
    private static final double LAT = 39.0;
    /** 约 300m 的纬度偏移（1°≈110540m） */
    private static final double OFFSET_300M = 300.0 / 110_540.0;
    /** 约 800m 的纬度偏移 */
    private static final double OFFSET_800M = 800.0 / 110_540.0;

    private static StayPointCandidate candidate(LocalDateTime start, LocalDateTime end,
                                                double centerLng, double centerLat, int faults) {
        return new StayPointCandidate("1001", "京A12345", start, end, centerLng, centerLat, faults);
    }

    @Test
    @DisplayName("故障告警优先于夜间休息：跨夜 3 小时 + 1 条故障上报 → FAULT")
    void faultWinsOverNightRest() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 23, 0),
                        LocalDateTime.of(2027, 1, 2, 2, 0), LNG, LAT, 1));
        assertEquals(StayTypeEnum.FAULT, result.type());
        assertEquals("R2_FAULT", result.ruleCode());
    }

    @Test
    @DisplayName("夜间 3 小时无故障 → REST")
    void nightLongStayIsRest() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 23, 0),
                        LocalDateTime.of(2027, 1, 2, 2, 0), LNG, LAT, 0));
        assertEquals(StayTypeEnum.REST, result.type());
        assertEquals("R3_REST", result.ruleCode());
    }

    @Test
    @DisplayName("夜间 1 小时 → SHORT_REST（不足 2 小时不判 REST）")
    void nightShortStayIsShortRest() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 23, 30),
                        LocalDateTime.of(2027, 1, 2, 0, 30), LNG, LAT, 0));
        assertEquals(StayTypeEnum.SHORT_REST, result.type());
    }

    @Test
    @DisplayName("白天长停留且无站点上下文 → UNKNOWN")
    void dayLongStayWithoutStationIsUnknown() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 10, 0),
                        LocalDateTime.of(2027, 1, 1, 12, 0), LNG, LAT, 0));
        assertEquals(StayTypeEnum.UNKNOWN, result.type());
        assertEquals("R9_UNKNOWN", result.ruleCode());
    }

    @Test
    @DisplayName("白天 ≥1h 且在站点覆盖范围 → POSSIBLE_LOAD")
    void dayLongStayNearStationIsPossibleLoad() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 10, 0),
                        LocalDateTime.of(2027, 1, 1, 12, 0), LNG, LAT, 0),
                null, new StayTypeClassifier.StationContext(true));
        assertEquals(StayTypeEnum.POSSIBLE_LOAD, result.type());
        assertEquals("R4_POSSIBLE_LOAD", result.ruleCode());
    }

    @Test
    @DisplayName("PICKUP 状态任务 + 订单地址 300m 内 → LOADING")
    void pickupWithinRadiusIsLoading() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 10, 0),
                        LocalDateTime.of(2027, 1, 1, 11, 0), LNG, LAT, 0),
                new StayTypeClassifier.LoadContext("PICKUP", LNG, LAT + OFFSET_300M), null);
        assertEquals(StayTypeEnum.LOADING, result.type());
        assertEquals("R1_LOAD", result.ruleCode());
    }

    @Test
    @DisplayName("订单地址超出 500m → 装货判定不成立，回落 UNKNOWN")
    void pickupOutOfRangeFallsThrough() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 10, 0),
                        LocalDateTime.of(2027, 1, 1, 11, 0), LNG, LAT, 0),
                new StayTypeClassifier.LoadContext("PICKUP", LNG, LAT + OFFSET_800M), null);
        assertEquals(StayTypeEnum.UNKNOWN, result.type());
    }

    @Test
    @DisplayName("签收状态 + 地址半径内 → UNLOADING")
    void deliveredWithinRadiusIsUnloading() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 10, 0),
                        LocalDateTime.of(2027, 1, 1, 11, 0), LNG, LAT, 0),
                new StayTypeClassifier.LoadContext("DELIVERED", LNG, LAT - OFFSET_300M), null);
        assertEquals(StayTypeEnum.UNLOADING, result.type());
    }

    @Test
    @DisplayName("优先级：装卸货上下文命中时压过故障告警")
    void loadBeatsFault() {
        StayTypeClassifier.Result result = StayTypeClassifier.classify(
                candidate(LocalDateTime.of(2027, 1, 1, 10, 0),
                        LocalDateTime.of(2027, 1, 1, 11, 0), LNG, LAT, 3),
                new StayTypeClassifier.LoadContext("PICKUP", LNG, LAT), null);
        assertEquals(StayTypeEnum.LOADING, result.type());
    }

    @Test
    @DisplayName("夜间时段边界：22 点前开始但跨入 22 点算夜间；06~07 点不算")
    void nightWindowBoundary() {
        assertTrue(StayTypeClassifier.overlapsNight(
                LocalDateTime.of(2027, 1, 1, 21, 0), LocalDateTime.of(2027, 1, 1, 23, 0)));
        assertFalse(StayTypeClassifier.overlapsNight(
                LocalDateTime.of(2027, 1, 1, 6, 0), LocalDateTime.of(2027, 1, 1, 7, 0)));
        assertFalse(StayTypeClassifier.overlapsNight(
                LocalDateTime.of(2027, 1, 1, 12, 0), LocalDateTime.of(2027, 1, 1, 13, 0)));
        assertTrue(StayTypeClassifier.overlapsNight(
                LocalDateTime.of(2027, 1, 1, 5, 0), LocalDateTime.of(2027, 1, 1, 6, 30)));
    }

    @Test
    @DisplayName("时间倒挂（end 早于 start）时长按 0 处理，不抛异常")
    void negativeDurationIsZero() {
        StayPointCandidate candidate = candidate(LocalDateTime.of(2027, 1, 1, 12, 0),
                LocalDateTime.of(2027, 1, 1, 10, 0), LNG, LAT, 0);
        assertEquals(0L, StayTypeClassifier.durationSeconds(candidate));
    }
}
