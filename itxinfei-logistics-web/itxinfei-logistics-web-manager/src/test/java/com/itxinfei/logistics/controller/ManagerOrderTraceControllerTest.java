package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderStatusHistoryDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.feign.ManagerTraceFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.track.TrackFullVO;
import com.itxinfei.logistics.track.TrackNodeVO;
import com.itxinfei.logistics.track.TrackNodeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@code ManagerOrderTraceController} full/batch 抽测（《112》§SPEC-3.2）。
 *
 * <p>聚合口径本身由 service-oms-api 的 {@code TrackAssembler} 保证（客户侧 OrderTraceFullTest 已覆盖），
 * 本类只验证管理端新增部分：判权入参、批量上限与去重保序、分片调用 netty、逐单降级不拖垮整批。</p>
 */
@DisplayName("管理端全链路轨迹 full/batch")
class ManagerOrderTraceControllerTest {

    private OrderFeign orderFeign;
    private TransportOrderFeign transportOrderFeign;
    private TransportTaskFeign transportTaskFeign;
    private ManagerTraceFeign traceFeign;
    private OrgFeign orgFeign;
    private ManagerOrderTraceController controller;

    @BeforeEach
    void setUp() {
        orderFeign = mock(OrderFeign.class);
        transportOrderFeign = mock(TransportOrderFeign.class);
        transportTaskFeign = mock(TransportTaskFeign.class);
        traceFeign = mock(ManagerTraceFeign.class);
        orgFeign = mock(OrgFeign.class);
        controller = new ManagerOrderTraceController(orderFeign, transportOrderFeign, transportTaskFeign,
                traceFeign, orgFeign);
    }

    private OrderDTO order(String id, String orderNo) {
        OrderDTO order = new OrderDTO();
        order.setId(id);
        order.setOrderNo(orderNo);
        order.setStatus(6);
        order.setCreateTime(LocalDateTime.of(2027, 1, 2, 8, 0, 0));
        return order;
    }

    private void stubWaybill(long orderId, long waybillId, Long... taskIds) {
        TransportOrderDTO waybill = new TransportOrderDTO();
        waybill.setId(waybillId);
        given(transportOrderFeign.findByOrderId(orderId)).willReturn(waybill);
        List<TaskTransportDTO> tasks = new ArrayList<>();
        for (Long taskId : taskIds) {
            TaskTransportDTO task = new TaskTransportDTO();
            task.setId(taskId);
            tasks.add(task);
        }
        given(transportTaskFeign.findAllByOrderIdOrTaskId(waybillId, null)).willReturn(tasks);
    }

    private Map<String, Object> stay(Integer durationSeconds, String stayType, String startTime) {
        Map<String, Object> stay = new LinkedHashMap<>();
        stay.put("startTime", startTime);
        stay.put("centerLng", 116.1D);
        stay.put("centerLat", 39.9D);
        stay.put("durationSeconds", durationSeconds);
        stay.put("stayType", stayType);
        return stay;
    }

    private Map<String, Object> gpsPoint(String reportTime, double lng, double lat) {
        Map<String, Object> point = new LinkedHashMap<>();
        point.put("reportTime", reportTime);
        point.put("lng", lng);
        point.put("lat", lat);
        return point;
    }

    /** 状态历史行（末端节点数据源）：toStatus=4 表示「网点入库」 */
    private OrderStatusHistoryDTO history(long orderId, int from, int to, String changeTime) {
        OrderStatusHistoryDTO row = new OrderStatusHistoryDTO();
        row.setOrderId(orderId);
        row.setFromStatus(from);
        row.setToStatus(to);
        row.setChangeTime(LocalDateTime.parse(changeTime.replace(' ', 'T')));
        return row;
    }

    @Test
    @DisplayName("full：业务节点+停留点+GPS 按时间升序合并，停留文案中文")
    void fullMergesNodesInTimeOrder() {
        given(orderFeign.findById("100")).willReturn(order("100", "DEMO-ORD-1"));
        stubWaybill(100L, 500L, 7L);
        given(traceFeign.staysByOrder("DEMO-ORD-1", null, null))
                .willReturn(Result.ok().put("data", List.of(stay(3600, "LOADING", "2027-01-02 10:30:00"))));
        given(traceFeign.byTasks(List.of("7"))).willReturn(Result.ok().put("data", List.of(
                gpsPoint("2027-01-02T09:00:00", 116.0D, 39.8D),
                gpsPoint("2027-01-02T11:00:00", 116.2D, 39.95D))));

        TrackFullVO vo = (TrackFullVO) controller.full("100").get("data");

        assertEquals("运输中", vo.orderStatusLabel());
        assertEquals(4, vo.nodes().size());
        // 08:00 下单 < 09:00 GPS < 10:30 停留 < 11:00 GPS
        assertEquals(TrackNodeType.ORDER_CREATED.name(), vo.nodes().get(0).type());
        assertEquals(TrackNodeType.GPS_POINT.name(), vo.nodes().get(1).type());
        assertEquals(vo.nodes().size() - 1, vo.currentNodeIndex());
        assertTrue(vo.nodes().stream()
                .anyMatch(n -> "停留·装货 1小时".equals(n.label())));
    }

    @Test
    @DisplayName("full：末端「网点入库」节点入链——取最后一次状态4的时间，level 缺失只写网点名")
    void fullIncludesLastOutletArrivedNode() {
        OrderDTO order = order("100", "DEMO-ORD-1");
        order.setCurrentAgencyId("9");
        given(orderFeign.findById("100")).willReturn(order);
        // 两次进入「网点入库(4)」：09:10（→后又离库）、12:40（最后一次）
        given(orderFeign.statusHistories("100")).willReturn(List.of(
                history(100L, 3, 4, "2027-01-02 09:10:00"),
                history(100L, 6, 4, "2027-01-02 12:40:00")));
        OrgDTO org = new OrgDTO();
        org.setId(9L);
        org.setName("城关村网点");
        org.setLongitude("116.40");
        org.setLatitude("39.90");
        // level 故意不设：现网 sys_org.level 覆盖不全，缺失时不得编造层级词
        given(orgFeign.list(any(), anyList(), any(), any(), any())).willReturn(List.of(org));

        TrackFullVO vo = (TrackFullVO) controller.full("100").get("data");

        TrackNodeVO node = vo.nodes().stream()
                .filter(n -> TrackNodeType.OUTLET_ARRIVED.name().equals(n.type()))
                .filter(n -> "已到网点".equals(n.label()))
                .findFirst().orElseThrow();
        assertEquals("2027-01-02 12:40:00",
                node.time().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        assertEquals("城关村网点", node.subLabel());
        assertTrue(node.hasCoordinate());
    }

    @Test
    @DisplayName("full：末端节点按 sys_org.level 出层级文案（1县/2镇/3村）")
    void fullOutletNodeUsesLevelLabel() {
        OrderDTO order = order("100", "DEMO-ORD-1");
        order.setCurrentAgencyId("9");
        given(orderFeign.findById("100")).willReturn(order);
        given(orderFeign.statusHistories("100"))
                .willReturn(List.of(history(100L, 6, 4, "2027-01-02 12:40:00")));

        OrgDTO countyOrg = new OrgDTO();
        countyOrg.setId(9L);
        countyOrg.setName("县城网点");
        countyOrg.setLevel(1);
        given(orgFeign.list(any(), anyList(), any(), any(), any())).willReturn(List.of(countyOrg));
        TrackFullVO countyVo = (TrackFullVO) controller.full("100").get("data");
        assertTrue(countyVo.nodes().stream().anyMatch(n -> "已到县网点".equals(n.label())));

        OrgDTO villageOrg = new OrgDTO();
        villageOrg.setId(9L);
        villageOrg.setName("村网点");
        villageOrg.setLevel(3);
        given(orgFeign.list(any(), anyList(), any(), any(), any())).willReturn(List.of(villageOrg));
        TrackFullVO villageVo = (TrackFullVO) controller.full("100").get("data");
        assertTrue(villageVo.nodes().stream().anyMatch(n -> "已到村网点".equals(n.label())));
    }

    @Test
    @DisplayName("full：状态历史查询失败降级为无末端节点（轨迹仍完整返回）")
    void fullDegradesWhenStatusHistoryFails() {
        given(orderFeign.findById("100")).willReturn(order("100", "DEMO-ORD-1"));
        given(orderFeign.statusHistories("100")).willThrow(new RuntimeException("oms down"));

        TrackFullVO vo = (TrackFullVO) controller.full("100").get("data");

        assertEquals(1, vo.nodes().size());
        assertEquals(TrackNodeType.ORDER_CREATED.name(), vo.nodes().get(0).type());
    }

    @Test
    @DisplayName("full：非法订单ID直接 400（不落成 500）")
    void fullRejectsIllegalId() {
        XfException ex = assertThrows(XfException.class, () -> controller.full("abc"));
        assertEquals(400, ex.getCode());
    }

    @Test
    @DisplayName("full：订单不存在返回 400")
    void fullReturns400WhenOrderMissing() {
        given(orderFeign.findById("100")).willReturn(null);
        assertEquals(400, controller.full("100").get("code"));
    }

    @Test
    @DisplayName("batch：空白/超限参数返回 400")
    void batchRejectsBadParams() {
        assertEquals(400, controller.batch(" , ,").get("code"));
        StringBuilder ids = new StringBuilder();
        for (long i = 1; i <= 101; i++) {
            if (ids.length() > 0) {
                ids.append(',');
            }
            ids.append(i);
        }
        assertEquals(400, controller.batch(ids.toString()).get("code"));
    }

    @Test
    @DisplayName("batch：去重保序，出参与入参一一对应")
    void batchDedupesAndKeepsInputOrder() {
        given(orderFeign.findByIds(List.of("101", "100")))
                .willReturn(List.of(order("101", "O-101"), order("100", "O-100")));

        @SuppressWarnings("unchecked")
        List<TrackFullVO> result = (List<TrackFullVO>) controller.batch("101,100,101").get("data");

        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(orderFeign).findByIds(captor.capture());
        assertEquals(List.of("101", "100"), captor.getValue());
        assertEquals(2, result.size());
        assertEquals("101", result.get(0).orderId());
        assertEquals("100", result.get(1).orderId());
        assertEquals(1, result.get(0).nodes().size());
    }

    @Test
    @DisplayName("batch：订单缺失的位置返回空链路占位（等长、可对应）")
    void batchPlaceholdersMissingOrders() {
        given(orderFeign.findByIds(anyList())).willReturn(List.of(order("100", "O-100")));

        @SuppressWarnings("unchecked")
        List<TrackFullVO> result = (List<TrackFullVO>) controller.batch("100,999").get("data");

        assertEquals(2, result.size());
        assertEquals(-1, result.get(1).currentNodeIndex());
        assertTrue(result.get(1).nodes().isEmpty());
        assertEquals(1, result.get(0).nodes().size());
    }

    @Test
    @DisplayName("batch：GPS/停留点全挂仍返回业务节点，整批不报错")
    void batchDownstreamFailureStillReturnsBusinessNodes() {
        given(orderFeign.findByIds(anyList())).willReturn(List.of(order("100", "O-100")));
        stubWaybill(100L, 500L, 7L);
        given(traceFeign.staysByOrder(anyString(), any(), any()))
                .willThrow(new RuntimeException("netty down"));
        given(traceFeign.byTasks(anyList())).willThrow(new RuntimeException("netty down"));

        @SuppressWarnings("unchecked")
        List<TrackFullVO> result = (List<TrackFullVO>) controller.batch("100").get("data");

        assertEquals(1, result.size());
        TrackFullVO vo = result.get(0);
        assertEquals(TrackNodeType.ORDER_CREATED.name(), vo.nodes().get(0).type());
        assertEquals(0, vo.currentNodeIndex());
    }

    @Test
    @DisplayName("batch：任务数超 netty 单批上限时自动分片，GPS 归组不丢点")
    void batchSplitsTasksByNettyLimit() {
        List<Long> taskIds = new ArrayList<>();
        for (long i = 1; i <= 51; i++) {
            taskIds.add(i);
        }
        given(orderFeign.findByIds(anyList())).willReturn(List.of(order("100", "O-100")));
        stubWaybill(100L, 500L, taskIds.toArray(new Long[0]));
        given(traceFeign.staysByOrder(anyString(), any(), any()))
                .willReturn(Result.ok().put("data", List.of()));
        given(traceFeign.byTasks(anyList())).willAnswer(invocation -> {
            List<String> ids = invocation.getArgument(0);
            List<Map<String, Object>> rows = new ArrayList<>();
            for (String id : ids) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("transportTaskId", Long.parseLong(id));
                row.put("reportTime", "2027-01-02T09:00:00");
                row.put("lng", 116.0D);
                row.put("lat", 39.8D);
                rows.add(row);
            }
            return Result.ok().put("data", rows);
        });

        @SuppressWarnings("unchecked")
        List<TrackFullVO> result = (List<TrackFullVO>) controller.batch("100").get("data");

        // netty 单批上限 50：51 个任务必须分 2 片
        verify(traceFeign, times(2)).byTasks(anyList());
        long gpsCount = result.get(0).nodes().stream()
                .filter(n -> TrackNodeType.GPS_POINT.name().equals(n.type()))
                .count();
        assertEquals(51, gpsCount);
    }
}
