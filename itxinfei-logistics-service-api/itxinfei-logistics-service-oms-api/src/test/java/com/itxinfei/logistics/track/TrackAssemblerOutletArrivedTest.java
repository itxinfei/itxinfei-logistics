package com.itxinfei.logistics.track;

import com.itxinfei.logistics.DTO.OrderDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 末端「网点入库」节点聚合单测（《112》§SPEC-2.2 OUTLETS_WAREHOUSE；M7 批次11）。
 *
 * <p>只覆盖聚合器自身职责：层级文案映射、缺失层级的兜底口径、时间缺失跳过、坐标透传。
 * 「取哪一行历史 / 配哪个网点」是 BFF 取数职责，由 web-manager / web-customer 的单测覆盖。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@DisplayName("全链路轨迹 · 末端节点聚合")
class TrackAssemblerOutletArrivedTest {

    private OrderDTO order() {
        OrderDTO order = new OrderDTO();
        order.setId("100");
        order.setOrderNo("DEMO-ORD-1");
        order.setStatus(4);
        order.setCreateTime(LocalDateTime.of(2027, 1, 2, 8, 0, 0));
        return order;
    }

    private Map<String, Object> outletRow(String changeTime, String outletName, Integer level,
                                          String lng, String lat) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("changeTime", changeTime);
        row.put("outletName", outletName);
        row.put("level", level);
        row.put("lng", lng);
        row.put("lat", lat);
        return row;
    }

    private TrackNodeVO soleOutletNode(List<?> rows) {
        TrackFullVO vo = TrackAssembler.assemble(order(), List.of(), List.of(), rows);
        return vo.nodes().stream()
                .filter(node -> TrackNodeType.OUTLET_ARRIVED.name().equals(node.type()))
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    @Test
    @DisplayName("层级文案：level 1/2/3 → 已到县/镇/村网点")
    void mapsLevelToLabel() {
        assertEquals("已到县网点", soleOutletNode(List.of(
                outletRow("2027-01-02T09:00:00", "县城网点", 1, "116.1", "39.8"))).label());
        assertEquals("已到镇网点", soleOutletNode(List.of(
                outletRow("2027-01-02T09:00:00", "镇网点", 2, "116.1", "39.8"))).label());
        assertEquals("已到村网点", soleOutletNode(List.of(
                outletRow("2027-01-02T09:00:00", "村网点", 3, "116.1", "39.8"))).label());
    }

    @Test
    @DisplayName("层级缺失不编造：level 为 null 时只出「已到网点」")
    void fallsBackWhenLevelMissing() {
        TrackNodeVO node = soleOutletNode(List.of(
                outletRow("2027-01-02T09:00:00", "城关村网点", null, "116.1", "39.8")));
        assertEquals("已到网点", node.label());
        // 网点名走副标题，信息不丢
        assertEquals("城关村网点", node.subLabel());
        assertTrue(node.hasCoordinate());
    }

    @Test
    @DisplayName("无坐标也入链（进时间线不上图）；无时间则整行跳过")
    void handlesMissingFields() {
        TrackNodeVO noCoord = soleOutletNode(List.of(
                outletRow("2027-01-02T09:00:00", "某网点", 3, null, null)));
        assertFalse(noCoord.hasCoordinate());
        assertEquals("已到村网点", noCoord.label());

        TrackFullVO vo = TrackAssembler.assemble(order(), List.of(), List.of(),
                List.of(outletRow(null, "某网点", 3, "116.1", "39.8")));
        assertTrue(vo.nodes().stream()
                .noneMatch(node -> TrackNodeType.OUTLET_ARRIVED.name().equals(node.type())));
    }

    @Test
    @DisplayName("未传末端行时行为不变（向后兼容，旧调用方零影响）")
    void backwardCompatibleWithoutOutletRows() {
        TrackFullVO withNull = TrackAssembler.assemble(order(), List.of(), List.of());
        TrackFullVO withEmpty = TrackAssembler.assemble(order(), List.of(), List.of(), List.of());
        assertEquals(withNull.nodes().size(), withEmpty.nodes().size());
        assertTrue(withNull.nodes().stream()
                .noneMatch(node -> TrackNodeType.OUTLET_ARRIVED.name().equals(node.type())));
    }
}
