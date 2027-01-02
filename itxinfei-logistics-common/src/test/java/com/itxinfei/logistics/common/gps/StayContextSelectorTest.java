package com.itxinfei.logistics.common.gps;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 装卸货上下文选择器单测（《93》§SPEC-3.6：就近选取口径）。
 *
 * <p>覆盖三种情形：多条候选选最近、全缺坐标 / 空集返回 null、中心坐标非法返回 null。
 * 「够不够近」（500m 半径）是 classifier 的事，这里不重复卡阈值。</p>
 */
@DisplayName("装卸货上下文选择器")
class StayContextSelectorTest {

    private static final double LNG = 116.0;
    private static final double LAT = 39.0;
    /** 约 100m 的纬度偏移 */
    private static final double OFFSET_100M = 100.0 / 110_540.0;
    /** 约 900m 的纬度偏移 */
    private static final double OFFSET_900M = 900.0 / 110_540.0;

    @Test
    @DisplayName("两条候选选距停留中心更近的一条")
    void picksNearestCandidate() {
        List<StayLoadCandidate> candidates = List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, LNG, LAT + OFFSET_900M),
                new StayLoadCandidate(StayLoadCandidate.PHASE_DELIVERY, 2L, LNG, LAT + OFFSET_100M));

        StayTypeClassifier.LoadContext context = StayContextSelector.select(candidates, LNG, LAT);

        assertEquals(StayLoadCandidate.PHASE_DELIVERY, context.taskStatus());
        assertEquals(LNG, context.orderLng(), 1e-9);
        assertEquals(LAT + OFFSET_100M, context.orderLat(), 1e-9);
    }

    @Test
    @DisplayName("候选全缺坐标 / 空集 / 元素为 null → 返回 null（跳过装货判定）")
    void returnsNullWhenNoUsableCandidate() {
        assertNull(StayContextSelector.select(null, LNG, LAT));
        assertNull(StayContextSelector.select(List.of(), LNG, LAT));
        assertNull(StayContextSelector.select(List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, Double.NaN, LAT)), LNG, LAT));
        assertNull(StayContextSelector.select(java.util.Arrays.asList((StayLoadCandidate) null), LNG, LAT));
    }

    @Test
    @DisplayName("停留中心坐标非法（NaN）→ 返回 null，不按距离乱选")
    void returnsNullWhenCenterInvalid() {
        List<StayLoadCandidate> candidates = List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, LNG, LAT));
        assertNull(StayContextSelector.select(candidates, Double.NaN, LAT));
    }

    @Test
    @DisplayName("selectOrderNo 与 select 选同一条最近候选，返回其订单号")
    void selectOrderNoUsesNearestCandidate() {
        List<StayLoadCandidate> candidates = List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, LNG, LAT + OFFSET_900M, "NO-FAR"),
                new StayLoadCandidate(StayLoadCandidate.PHASE_DELIVERY, 2L, LNG, LAT + OFFSET_100M, "NO-NEAR"));

        assertEquals("NO-NEAR", StayContextSelector.selectOrderNo(candidates, LNG, LAT));
        // 最近那条没解析出订单时留空，不拿远候选的订单号凑数
        List<StayLoadCandidate> nearestWithoutOrder = List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_DELIVERY, 2L, LNG, LAT + OFFSET_100M, null),
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, LNG, LAT + OFFSET_900M, "NO-FAR"));
        assertNull(StayContextSelector.selectOrderNo(nearestWithoutOrder, LNG, LAT));
    }

    @Test
    @DisplayName("selectOrderNo：空集 / 全缺坐标 / 中心非法 → null")
    void selectOrderNoReturnsNullOnEmpty() {
        assertNull(StayContextSelector.selectOrderNo(null, LNG, LAT));
        assertNull(StayContextSelector.selectOrderNo(List.of(), LNG, LAT));
        assertNull(StayContextSelector.selectOrderNo(List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, Double.NaN, LAT, "NO-1")), LNG, LAT));
        assertNull(StayContextSelector.selectOrderNo(List.of(
                new StayLoadCandidate(StayLoadCandidate.PHASE_PICKUP, 1L, LNG, LAT, "NO-1")), Double.NaN, LAT));
    }
}
