package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.LoadPlanConfirmDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.OrderSearchDTO;
import com.itxinfei.logistics.DTO.OrgDTO;
import com.itxinfei.logistics.DTO.transportline.TransportLineDto;
import com.itxinfei.logistics.DTO.transportline.TransportTripsTruckDriverDto;
import com.itxinfei.logistics.DTO.truck.TruckDto;
import com.itxinfei.logistics.DTO.truck.TruckTypeDto;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanSource;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.transportline.TransportTripsFeign;
import com.itxinfei.logistics.feign.truck.TruckFeign;
import com.itxinfei.logistics.feign.truck.TruckTypeFeign;
import com.itxinfei.logistics.vo.dispatch.DispatchAssignForm;
import com.itxinfei.logistics.vo.dispatch.DispatchBoardVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * FR-04 调度一张图聚合控制器单测（DSP-03）
 *
 * <p>纯 Mockito 覆盖三条聚合链路的业务规则，不依赖 Spring 容器与真实中间件：
 * 待调度订单按网点坐标落点、线路过滤与统计、一键派单走配载确认的校验与入参契约。</p>
 */
public class DispatchBoardControllerTest {

    private OrderFeign orderFeign;
    private OrgFeign orgFeign;
    private TransportLineFeign lineFeign;
    private TransportTripsFeign tripsFeign;
    private TruckFeign truckFeign;
    private TruckTypeFeign truckTypeFeign;
    private LoadPlanFeign loadPlanFeign;

    private DispatchBoardController controller;

    @BeforeEach
    public void setUp() {
        orderFeign = mock(OrderFeign.class);
        orgFeign = mock(OrgFeign.class);
        lineFeign = mock(TransportLineFeign.class);
        tripsFeign = mock(TransportTripsFeign.class);
        truckFeign = mock(TruckFeign.class);
        truckTypeFeign = mock(TruckTypeFeign.class);
        loadPlanFeign = mock(LoadPlanFeign.class);
        // 默认：车辆已绑定司机（派单硬前提，缺司机会导致司机端拿不到任务）
        when(tripsFeign.findAllTruckDriverTransportTrips(any(), any(), any(), any()))
                .thenReturn(List.of(truckDriver("9111", "401")));
        controller = new DispatchBoardController(orderFeign, orgFeign, lineFeign, tripsFeign,
                truckFeign, truckTypeFeign, loadPlanFeign);
    }

    private TransportTripsTruckDriverDto truckDriver(String userId, String tripsId) {
        TransportTripsTruckDriverDto dto = new TransportTripsTruckDriverDto();
        dto.setUserId(userId);
        dto.setTransportTripsId(tripsId);
        dto.setTruckId("501");
        return dto;
    }

    private OrgDTO org(long id, String name, String lng, String lat) {
        OrgDTO dto = new OrgDTO();
        dto.setId(id);
        dto.setName(name);
        dto.setLongitude(lng);
        dto.setLatitude(lat);
        return dto;
    }

    private TransportLineDto line(String id, String name, String start, String end) {
        TransportLineDto dto = new TransportLineDto();
        dto.setId(id);
        dto.setName(name);
        dto.setStartAgencyId(start);
        dto.setEndAgencyId(end);
        dto.setStatus(1);
        return dto;
    }

    /** 带完整货量的订单（货量是派单硬校验项） */
    private OrderDTO order(String id, String agencyId) {
        OrderDTO dto = new OrderDTO();
        dto.setId(id);
        dto.setSenderName("发件人" + id);
        dto.setReceiverName("收件人" + id);
        dto.setCurrentAgencyId(agencyId);
        // 待调度订单默认停在网点入库(4)，派单后应被推进到待装车(5)
        dto.setStatus(OrderStatus.OUTLETS_WAREHOUSE.getCode());
        OrderCargoDto cargo = new OrderCargoDto();
        cargo.setQuantity(10);
        cargo.setTotalWeight(new BigDecimal("500"));
        cargo.setTotalVolume(new BigDecimal("2"));
        dto.setOrderCargoDto(cargo);
        return dto;
    }

    private TruckDto truck(String id, String typeId, String plate) {
        TruckDto dto = new TruckDto();
        dto.setId(id);
        dto.setLicensePlate(plate);
        dto.setTruckTypeId(typeId);
        dto.setAllowableLoad(new BigDecimal("5000"));
        dto.setAllowableVolume(new BigDecimal("20"));
        dto.setStatus(1);
        return dto;
    }

    /** WORK confirm 成功响应：业务字段放在嵌套 data 中（Result.ok(map) 是扁平铺开，不带 data） */
    private Result confirmOk(Object planId, Object taskId) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", planId);
        data.put("taskId", taskId);
        return new Result().put("data", data);
    }

    private void mockLinesAndOrgs() {
        when(lineFeign.findAll(null, null, null))
                .thenReturn(List.of(line("301", "武汉江岸-武昌干线", "1001", "1002")));
        when(orgFeign.list(any(), anyList(), any(), any(), any()))
                .thenReturn(Arrays.asList(org(1001L, "武汉江岸网点", "114.316", "30.595"),
                        org(1002L, "武汉武昌网点", "114.328", "30.555")));
    }

    @Test
    @DisplayName("board聚合：待调度订单落网点坐标、线路过滤启用、统计正确")
    public void testBoardAggregate() {
        when(orderFeign.list(any(OrderSearchDTO.class)))
                .thenReturn(List.of(order("9001", "1001"), order("9002", "1001")));
        // 第二条线路为停用状态，应被过滤
        TransportLineDto disabled = line("302", "停用线路", "1001", "1003");
        disabled.setStatus(0);
        when(lineFeign.findAll(null, null, null)).thenReturn(Arrays.asList(
                line("301", "武汉江岸-武昌干线", "1001", "1002"), disabled));
        when(orgFeign.list(any(), anyList(), any(), any(), any())).thenAnswer(inv -> {
            List<Long> ids = inv.getArgument(1);
            return ids.stream().map(id -> {
                if (id == 1001L) return org(1001L, "武汉江岸网点", "114.316", "30.595");
                if (id == 1002L) return org(1002L, "武汉武昌网点", "114.328", "30.555");
                return null;
            }).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toList());
        });

        DispatchBoardVO vo = controller.board(null);

        assertEquals(2, vo.getOrders().size());
        // 订单坐标来自所属网点（WGS84），不是订单自身字段
        assertEquals("114.316", vo.getOrders().get(0).getLongitude());
        assertEquals("30.595", vo.getOrders().get(0).getLatitude());
        assertEquals("武汉江岸网点", vo.getOrders().get(0).getCurrentOrgName());
        // 停用线路被过滤，线路名补齐机构名称
        assertEquals(1, vo.getLines().size());
        assertEquals("武汉江岸网点", vo.getLines().get(0).getStartOrgName());
        assertEquals("武汉武昌网点", vo.getLines().get(0).getEndOrgName());
        // 统计：2 单 / 1 条启用线路 / 2 个覆盖网点
        assertEquals(2, vo.getSummary().getPendingOrderCount());
        assertEquals(1, vo.getSummary().getLineCount());
        assertEquals(2, vo.getSummary().getOrgCount());
    }

    @Test
    @DisplayName("board 机构维度去重：同机构多单只查一次机构（避免 N+1）")
    public void testBoardOrgLookupDedup() {
        when(orderFeign.list(any(OrderSearchDTO.class)))
                .thenReturn(List.of(order("9001", "1001"), order("9002", "1001"), order("9003", "1001")));
        when(lineFeign.findAll(null, null, null)).thenReturn(List.of());
        when(orgFeign.list(any(), anyList(), any(), any(), any()))
                .thenReturn(List.of(org(1001L, "武汉江岸网点", "114.316", "30.595")));

        DispatchBoardVO vo = controller.board(null);

        assertEquals(3, vo.getOrders().size());
        // 防 N+1 回归：3 个订单同机构，机构只能批量查一次
        verify(orgFeign, times(1)).list(any(), anyList(), any(), any(), any());
    }

    @Test
    @DisplayName("线路方案：只返回起点→终点匹配的线路，无匹配返回空")
    public void testLineFilter() {
        when(lineFeign.findAll(null, null, null)).thenReturn(Arrays.asList(
                line("301", "武汉江岸-武昌干线", "1001", "1002"),
                line("302", "京沪干线", "201", "202")));
        when(orgFeign.list(any(), anyList(), any(), any(), any())).thenAnswer(inv -> {
            List<Long> ids = inv.getArgument(1);
            return ids.stream().map(id -> org(id, "机构", "1", "1")).collect(java.util.stream.Collectors.toList());
        });

        List<DispatchBoardVO.Line> hit = controller.line("1001", "1002");
        assertEquals(1, hit.size());
        assertEquals("武汉江岸-武昌干线", hit.get(0).getName());

        assertTrue(controller.line("1001", "9999").isEmpty());
    }

    @Test
    @DisplayName("一键派单：走配载确认链路，入参带线路/车辆/准载/逐单货量，返回裸 Map 由 Advice 包装")
    public void testAssignHappyPath() {
        when(orderFeign.findByIds(anyList())).thenReturn(List.of(order("9001", "1001")));
        mockLinesAndOrgs();
        when(truckFeign.fineById("501")).thenReturn(truck("501", "60", "鄂A10001"));
        TruckTypeDto type = new TruckTypeDto();
        type.setId("60");
        type.setMeasureLong(new BigDecimal("620"));
        type.setMeasureWidth(new BigDecimal("240"));
        type.setMeasureHigh(new BigDecimal("240"));
        when(truckTypeFeign.fineById("60")).thenReturn(type);
        when(loadPlanFeign.confirm(any(LoadPlanConfirmDTO.class))).thenReturn(confirmOk(12345L, 8888L));
        when(orderFeign.updateById(any(), any())).thenAnswer(inv -> order(inv.getArgument(0), "1001"));

        DispatchAssignForm form = new DispatchAssignForm();
        form.setOrderIds(List.of("9001"));
        form.setTruckId("501");

        Object result = controller.assign(form);

        // 契约回归：成功必须返回「不含 code 的裸 Map」，由 GlobalResponseAdvice 包成 {code,msg,data}；
        // 若这里带了 code，Advice 会原样放行，前端取 body.data 得 undefined
        assertTrue(result instanceof Map, "应返回 Map");
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result;
        assertFalse(data.containsKey("code"), "成功响应不得自带 code，否则不会被包装成 data");
        assertEquals(12345L, data.get("planId"));
        assertEquals(8888L, data.get("taskId"));
        assertEquals(1, data.get("orderCount"));
        assertEquals("1001", data.get("startOrgId"));
        assertEquals("1002", data.get("endOrgId"));

        // WORK confirm 入参契约：起止机构、车辆准载、逐单货量一个不少
        ArgumentCaptor<LoadPlanConfirmDTO> captor = ArgumentCaptor.forClass(LoadPlanConfirmDTO.class);
        verify(loadPlanFeign).confirm(captor.capture());
        LoadPlanConfirmDTO dto = captor.getValue();
        assertEquals(301L, dto.getTransportLineId());
        assertEquals(501L, dto.getTruckId());
        // 未指定车次时按车辆绑定兜底，司机必须落到配载入参（否则 WORK 不建司机作业单）
        assertEquals(401L, dto.getTripsId());
        assertEquals(9111L, dto.getDriverId());
        assertEquals(1001L, dto.getStartOrgId());
        assertEquals(1002L, dto.getEndOrgId());
        assertEquals(Integer.valueOf(LoadPlanSource.MANUAL.getCode()), dto.getSource());
        assertEquals(new BigDecimal("5000"), dto.getAllowableLoad());
        assertEquals(new BigDecimal("20"), dto.getAllowableVolume());
        assertEquals(new BigDecimal("620"), dto.getMeasureLong());
        assertEquals(1, dto.getOrders().size());
        assertEquals(9001L, dto.getOrders().get(0).getOrderId());
        assertEquals(10, dto.getOrders().get(0).getQuantity());
        assertEquals(new BigDecimal("500"), dto.getOrders().get(0).getWeight());
        assertEquals(new BigDecimal("2"), dto.getOrders().get(0).getVolume());
        assertEquals(1, dto.getOrders().get(0).getLoadSeq());

        // 派单后必须把订单从网点入库(4)推到待装车(5)，否则交付时 4→6 会被状态机拒绝
        ArgumentCaptor<OrderDTO> orderCaptor = ArgumentCaptor.forClass(OrderDTO.class);
        verify(orderFeign).updateById(any(), orderCaptor.capture());
        assertEquals(OrderStatus.FOR_LOADING.getCode(), orderCaptor.getValue().getStatus());
    }

    @Test
    @DisplayName("一键派单前置校验：空订单 / 无车辆 / 车辆不存在 / 订单查不到 / 无可用线路 / 货量缺失")
    public void testAssignGuards() {
        // 1) 空订单
        DispatchAssignForm empty = new DispatchAssignForm();
        empty.setOrderIds(List.of());
        empty.setTruckId("501");
        assertEquals(400, ((Map<?, ?>) controller.assign(empty)).get("code"));

        // 2) 未选车辆
        DispatchAssignForm noTruck = new DispatchAssignForm();
        noTruck.setOrderIds(List.of("9001"));
        assertEquals(400, ((Map<?, ?>) controller.assign(noTruck)).get("code"));

        // 3) 车辆不存在
        DispatchAssignForm badTruck = new DispatchAssignForm();
        badTruck.setOrderIds(List.of("9001"));
        badTruck.setTruckId("999");
        when(truckFeign.fineById("999")).thenReturn(null);
        assertEquals(400, ((Map<?, ?>) controller.assign(badTruck)).get("code"));

        // 4) 订单不存在
        when(truckFeign.fineById("501")).thenReturn(truck("501", null, "鄂A10001"));
        when(orderFeign.findByIds(anyList())).thenReturn(List.of());
        DispatchAssignForm noOrder = new DispatchAssignForm();
        noOrder.setOrderIds(List.of("9001"));
        noOrder.setTruckId("501");
        assertEquals(404, ((Map<?, ?>) controller.assign(noOrder)).get("code"));

        // 5) 起始网点无可用线路：不建单不建任务
        when(orderFeign.findByIds(anyList())).thenReturn(List.of(order("9001", "1001")));
        when(lineFeign.findAll(null, null, null)).thenReturn(List.of());
        DispatchAssignForm noLine = new DispatchAssignForm();
        noLine.setOrderIds(List.of("9001"));
        noLine.setTruckId("501");
        assertEquals(400, ((Map<?, ?>) controller.assign(noLine)).get("code"));

        // 6) 订单货量缺失：后端必须拦在 confirm 之前，不允许带残缺清单进 WORK
        mockLinesAndOrgs();
        OrderDTO missing = new OrderDTO();
        missing.setId("9002");
        missing.setCurrentAgencyId("1001");
        when(orderFeign.findByIds(anyList())).thenReturn(List.of(missing));
        DispatchAssignForm noMeasure = new DispatchAssignForm();
        noMeasure.setOrderIds(List.of("9002"));
        noMeasure.setTruckId("501");
        Map<?, ?> blocked = (Map<?, ?>) controller.assign(noMeasure);
        assertEquals(400, blocked.get("code"));
        assertTrue(String.valueOf(blocked.get("msg")).contains("补录货量"));

        // 以上分支均不得触发配载确认
        verify(loadPlanFeign, never()).confirm(any(LoadPlanConfirmDTO.class));
    }

    @Test
    @DisplayName("一键派单前置校验：车辆未绑定司机时拒绝派单，不得建出无司机方案")
    public void testAssignRequiresDriverBinding() {
        when(orderFeign.findByIds(anyList())).thenReturn(List.of(order("9001", "1001")));
        mockLinesAndOrgs();
        when(truckFeign.fineById("501")).thenReturn(truck("501", null, "鄂A10001"));
        when(tripsFeign.findAllTruckDriverTransportTrips(any(), any(), any(), any())).thenReturn(List.of());

        DispatchAssignForm form = new DispatchAssignForm();
        form.setOrderIds(List.of("9001"));
        form.setTruckId("501");

        Map<?, ?> blocked = (Map<?, ?>) controller.assign(form);
        assertEquals(400, blocked.get("code"));
        assertTrue(String.valueOf(blocked.get("msg")).contains("绑定司机"));
        verify(loadPlanFeign, never()).confirm(any(LoadPlanConfirmDTO.class));
    }

    @Test
    @DisplayName("WORK confirm 失败时透传错误结果，不抛异常（避免误判成功）")
    public void testAssignWorkFailurePassesThrough() {
        when(orderFeign.findByIds(anyList())).thenReturn(List.of(order("9001", "1001")));
        mockLinesAndOrgs();
        when(truckFeign.fineById("501")).thenReturn(truck("501", null, "鄂A10001"));
        when(loadPlanFeign.confirm(any(LoadPlanConfirmDTO.class))).thenReturn(Result.error(500, "容量校验不通过"));

        DispatchAssignForm form = new DispatchAssignForm();
        form.setOrderIds(List.of("9001"));
        form.setTruckId("501");

        Map<?, ?> result = (Map<?, ?>) controller.assign(form);
        assertEquals(500, result.get("code"));
        assertEquals("容量校验不通过", result.get("msg"));
    }

    @Test
    @DisplayName("派单带车次：tripsId 透传到 WORK 配载确认入参")
    public void testAssignWithTrips() {
        when(orderFeign.findByIds(anyList())).thenReturn(List.of(order("9001", "1001")));
        mockLinesAndOrgs();
        when(truckFeign.fineById("501")).thenReturn(truck("501", null, "鄂A10001"));
        when(loadPlanFeign.confirm(any(LoadPlanConfirmDTO.class))).thenReturn(confirmOk(12345L, 8888L));
        when(orderFeign.updateById(any(), any())).thenAnswer(inv -> order(inv.getArgument(0), "1001"));

        DispatchAssignForm form = new DispatchAssignForm();
        form.setOrderIds(List.of("9001"));
        form.setTruckId("501");
        form.setTripsId("407");

        controller.assign(form);

        ArgumentCaptor<LoadPlanConfirmDTO> captor = ArgumentCaptor.forClass(LoadPlanConfirmDTO.class);
        verify(loadPlanFeign).confirm(captor.capture());
        assertEquals(407L, captor.getValue().getTripsId());
    }

    @Test
    @DisplayName("批量派单：逐条返回成功/失败、单项失败不回滚成功项；空列表与超上限拦截")
    @SuppressWarnings("unchecked")
    public void testAssignBatchPartialFailure() {
        mockLinesAndOrgs();
        when(truckFeign.fineById("501")).thenReturn(truck("501", "60", "鄂A10001"));
        TruckTypeDto type = new TruckTypeDto();
        type.setId("60");
        type.setMeasureLong(new BigDecimal("620"));
        type.setMeasureWidth(new BigDecimal("240"));
        type.setMeasureHigh(new BigDecimal("240"));
        when(truckTypeFeign.fineById("60")).thenReturn(type);
        when(loadPlanFeign.confirm(any(LoadPlanConfirmDTO.class))).thenReturn(confirmOk(12345L, 8888L));
        when(orderFeign.updateById(any(), any())).thenAnswer(inv -> order(inv.getArgument(0), "1001"));
        // 第 2 单缺货量：assign 在 confirm 前拦截，验证失败项不拖垮第 1 单
        when(orderFeign.findByIds(anyList())).thenAnswer(inv -> {
            Collection<String> ids = inv.getArgument(0);
            if (ids.contains("9002")) {
                OrderDTO missing = new OrderDTO();
                missing.setId("9002");
                missing.setCurrentAgencyId("1001");
                return List.of(missing);
            }
            return List.of(order("9001", "1001"));
        });

        DispatchAssignForm ok = new DispatchAssignForm();
        ok.setOrderIds(List.of("9001"));
        ok.setTruckId("501");
        DispatchAssignForm bad = new DispatchAssignForm();
        bad.setOrderIds(List.of("9002"));
        bad.setTruckId("501");

        Map<String, Object> result = (Map<String, Object>) controller.assignBatch(List.of(ok, bad));

        assertEquals(2, result.get("total"));
        assertEquals(1, result.get("successCount"));
        assertEquals(1, result.get("failCount"));
        List<Map<String, Object>> items = (List<Map<String, Object>>) result.get("items");
        assertEquals(2, items.size());
        assertEquals(Boolean.TRUE, items.get(0).get("success"));
        assertEquals(12345L, items.get(0).get("planId"));
        assertEquals(Boolean.FALSE, items.get(1).get("success"));
        assertNotNull(items.get(1).get("error"));
        // 只有成功项走到配载确认，失败项不得建单
        verify(loadPlanFeign, times(1)).confirm(any(LoadPlanConfirmDTO.class));

        // 空列表栏截
        assertEquals(400, ((Map<?, ?>) controller.assignBatch(Collections.emptyList())).get("code"));
        // 超上限栏截（上限 +1）
        List<DispatchAssignForm> tooMany = new ArrayList<>();
        for (int i = 0; i < DispatchBoardController.BATCH_ASSIGN_LIMIT + 1; i++) {
            tooMany.add(ok);
        }
        assertEquals(400, ((Map<?, ?>) controller.assignBatch(tooMany)).get("code"));
    }
}
