package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderLineSimpleDTO;
import com.itxinfei.logistics.DTO.OrderLineTripsTruckDriverDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.common.loadplan.model.LoadPlanIssueType;
import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.entity.CacheLineDetailEntity;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.LoadCandidateAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link TaskTripsSchedulingServiceImpl} 单测（《65》Layer 1 · C8 配载调度编排）。
 *
 * <p>只测「编排层」自己的决策，不重复 common 引擎的装箱断言（那些在 work 模块
 * {@code LoadPlanEngineTest}）：</p>
 * <ul>
 *   <li>线路缓存缺失/货量未装配时按分组登记异常单，禁止静默丢弃订单；</li>
 *   <li>同一 job 内 {@code reservedTruckIds} 跨线路生效，已分配车辆不得被第二条线路再用；</li>
 *   <li>分配项字段映射（车次/车辆/司机/分组/机构/尺寸/发车时间）逐项透传；</li>
 *   <li>未分配订单取引擎原因码转人工；登记异常单自身抛异常不得影响其余订单。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class TaskTripsSchedulingServiceImplTest {

    private static final Long AGENCY_ID = 7L;
    private static final Long LINE_ID_1 = 1001L;
    private static final Long LINE_ID_2 = 1002L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 13, 12, 0);

    @Mock
    private LoadCandidateAssembler loadCandidateAssembler;
    @Mock
    private IScheduleExceptionOrderService scheduleExceptionOrderService;
    @Mock
    private DynamicConfigService dynamicConfigService;

    private TaskTripsSchedulingServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new TaskTripsSchedulingServiceImpl();
        ReflectionTestUtils.setField(service, "loadCandidateAssembler", loadCandidateAssembler);
        ReflectionTestUtils.setField(service, "scheduleExceptionOrderService", scheduleExceptionOrderService);
        ReflectionTestUtils.setField(service, "dynamicConfigService", dynamicConfigService);
        // Q-X39：编排器用可注入业务时钟取 now，单测须显式给 Asia/Shanghai
        ReflectionTestUtils.setField(service, "bizClock",
                Clock.system(ZoneId.of("Asia/Shanghai")));
        // 动态配置五个键每次 execute 都会读；用 lenient 避免空入参用例报未使用桩
        lenient().when(dynamicConfigService.get(eq("dispatch.load.weight-safety-factor"), anyString()))
                .thenReturn("0.98");
        lenient().when(dynamicConfigService.get(eq("dispatch.load.volume-fill-factor"), anyString()))
                .thenReturn("0.85");
        lenient().when(dynamicConfigService.getInt(eq("dispatch.load.full-threshold-percent"), anyInt()))
                .thenReturn(90);
        lenient().when(dynamicConfigService.getInt(eq("dispatch.load.min-departure-lead-minutes"), anyInt()))
                .thenReturn(30);
        lenient().when(dynamicConfigService.getBoolean(eq("dispatch.load.auto-confirm"), any(Boolean.TYPE)))
                .thenReturn(true);
    }

    // ==================== 入参与前置校验 ====================

    @Test
    @DisplayName("空线路列表：直接返回空，不碰装配器与异常单服务")
    void testEmptyInputReturnsEmptyWithoutSideEffect() {
        List<OrderLineTripsTruckDriverDTO> result =
                service.execute(Collections.emptyList(), 1L, 1L, 1L, AGENCY_ID);

        assertTrue(result.isEmpty());
        verifyNoInteractions(loadCandidateAssembler, scheduleExceptionOrderService);
    }

    @Test
    @DisplayName("null 线路列表：同样返回空且不抛异常")
    void testNullInputReturnsEmpty() {
        assertTrue(service.execute(null, 1L, 1L, 1L, AGENCY_ID).isEmpty());
    }

    @Test
    @DisplayName("线路缓存缺失：按分组登记 NO_TRIP_BINDING 异常单，订单不静默丢弃")
    void testMissingLineCacheRegistersManual() {
        OrderClassifyGroupDTO group = group("1001");
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(null, List.of(group));

        List<OrderLineTripsTruckDriverDTO> result =
                service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        assertTrue(result.isEmpty());
        verify(scheduleExceptionOrderService).registerExceptionOrder(
                eq("1001"), eq(AGENCY_ID), contains("NO_TRIP_BINDING"));
        // 缓存缺失不进 allLineIds，装配器以空列表被调用一次（3 参重载：线路、时刻、规则配置）
        verify(loadCandidateAssembler).assembleBatch(eq(Collections.emptyList()), any(), any());
    }

    @Test
    @DisplayName("线路ID为空：同样登记 NO_TRIP_BINDING")
    void testBlankTransportLineIdRegistersManual() {
        CacheLineDetailEntity cache = cache(null);
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(group("1002")));

        service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        verify(scheduleExceptionOrderService).registerExceptionOrder(
                eq("1002"), eq(AGENCY_ID), contains("NO_TRIP_BINDING"));
    }

    @Test
    @DisplayName("货量未装配且连订单号都没有：无人可登记，只告警不报错")
    void testNoCargoAndNoOrdersRegistersNothing() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        OrderClassifyGroupDTO emptyGroup = new OrderClassifyGroupDTO();
        emptyGroup.setId(5L);
        // cargoItems 默认空列表、orders 为 null —— 既无货量也无订单号
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(emptyGroup));

        List<OrderLineTripsTruckDriverDTO> result =
                service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        assertTrue(result.isEmpty());
        verify(scheduleExceptionOrderService, never())
                .registerExceptionOrder(anyString(), anyLong(), anyString());
    }

    @Test
    @DisplayName("货量未装配但有订单号：兜底构造空货量项，由引擎记 MISSING_CARGO_MEASURE 转人工")
    void testFallbackEmptyItemReportsMissingMeasure() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        OrderClassifyGroupDTO group = group("1003");
        group.setCargoItems(new ArrayList<>());
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(group));
        stubBatch(Map.of(LINE_ID_1, List.of(truck(1L))));

        service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        verify(scheduleExceptionOrderService).registerExceptionOrder(
                eq("1003"), eq(AGENCY_ID), contains("MISSING_CARGO_MEASURE"));
    }

    @Test
    @DisplayName("线路无可用车次/车辆：登记 NO_TRIP_BINDING 转人工")
    void testNoCandidatesRegistersManual() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(groupWithItem("1004")));
        stubBatch(Collections.emptyMap());

        List<OrderLineTripsTruckDriverDTO> result =
                service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        assertTrue(result.isEmpty());
        verify(scheduleExceptionOrderService).registerExceptionOrder(
                eq("1004"), eq(AGENCY_ID), contains("NO_TRIP_BINDING"));
    }

    // ==================== 批次预留车辆 ====================

    @Test
    @DisplayName("同一 job 内同一台车不得被两条线路重复占用")
    void testReservedTruckNotReusedAcrossLines() {
        LoadVehicleCandidate truck = truck(1L);
        CacheLineDetailEntity cache1 = cache(LINE_ID_1);
        CacheLineDetailEntity cache2 = cache(LINE_ID_2);

        stubBatch(Map.of(LINE_ID_1, List.of(truck), LINE_ID_2, List.of(truck)));

        List<OrderLineTripsTruckDriverDTO> result = service.execute(
                List.of(new OrderLineSimpleDTO(cache1, List.of(groupWithItem("2001"))),
                        new OrderLineSimpleDTO(cache2, List.of(groupWithItem("2002")))),
                1L, 1L, 1L, AGENCY_ID);

        assertEquals(1, result.size(), "第二条线路应因车辆已被预留而无分配项");
        String assigned = result.get(0).getCargoItems().get(0).getOrderId();
        assertTrue(assigned.equals("2001") || assigned.equals("2002"), "实际分配到：" + assigned);

        ArgumentCaptor<String> registered = ArgumentCaptor.forClass(String.class);
        verify(scheduleExceptionOrderService).registerExceptionOrder(
                registered.capture(), eq(AGENCY_ID), contains("NO_FEASIBLE_VEHICLE"));
        assertFalse(registered.getValue().equals(assigned),
                "被登记转人工的必须是没拿到车的订单");
        verify(scheduleExceptionOrderService, never())
                .registerExceptionOrder(eq(assigned), anyLong(), anyString());
    }

    @Test
    @DisplayName("装配器返回不可变列表（List.of）：不得抛 UnsupportedOperationException")
    void testImmutableCandidateListHandled() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(groupWithItem("2003")));
        stubBatch(Map.of(LINE_ID_1, List.of(truck(1L))));   // 不可变

        List<OrderLineTripsTruckDriverDTO> result =
                assertDoesNotThrow(() -> service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID));

        assertEquals(1, result.size());
        assertEquals("1", result.get(0).getTripsTruckDriverDTO().getTruckId());
    }

    // ==================== 正常路径字段映射 ====================

    @Test
    @DisplayName("分配项字段逐项映射：车次/车辆/司机/分组/机构/车型/尺寸/发车时间/货量")
    void testAssignmentFieldsMapped() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        cache.setStartOrgId(11L);
        cache.setEndOrgId(22L);
        OrderClassifyGroupDTO group = groupWithItem("3001");
        group.setId(88L);
        group.setStartOrgId(11L);
        group.setEndOrgId(22L);
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(group));

        LocalDateTime future = LocalDateTime.now().plusDays(30);
        LoadVehicleCandidate candidate = LoadVehicleCandidate.builder()
                .tripsId(500L)
                .truckId(1L)
                .driverId(200L)
                .truckTypeId(9L)
                .transportLineId(LINE_ID_1)
                .departureTime(future)
                .allowableLoad(bd("2000"))
                .allowableVolume(bd("10"))
                .measureLong(bd("4.2"))
                .measureWidth(bd("1.8"))
                .measureHigh(bd("1.8"))
                .truckStatus(1)
                .onlineStatus(1)
                .driverStatus(1)
                .occupied(false)
                .build();
        stubBatch(Map.of(LINE_ID_1, List.of(candidate)));

        List<OrderLineTripsTruckDriverDTO> result =
                service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        assertEquals(1, result.size());
        OrderLineTripsTruckDriverDTO a = result.get(0);
        assertEquals("500", a.getTripsTruckDriverDTO().getTripsId());
        assertEquals("1", a.getTripsTruckDriverDTO().getTruckId());
        assertEquals(200L, a.getTripsTruckDriverDTO().getDriverId());
        assertEquals("1001", a.getTransportLineId());
        assertEquals(88L, a.getClassifyId(), "分类ID 取本线首个分组");
        assertEquals(11L, a.getStartOrgId());
        assertEquals(22L, a.getEndOrgId());
        assertEquals(9L, a.getTruckTypeId());
        assertEquals(0, bd("2000").compareTo(a.getAllowableLoad()));
        assertEquals(0, bd("10").compareTo(a.getAllowableVolume()));
        assertEquals(0, bd("4.2").compareTo(a.getMeasureLong()));
        assertEquals(future, a.getDepartureTime());
        assertEquals(1, a.getCargoItems().size());
        assertEquals("3001", a.getCargoItems().get(0).getOrderId());
        verify(scheduleExceptionOrderService, never())
                .registerExceptionOrder(anyString(), anyLong(), anyString());
    }

    // ==================== 未分配转人工 ====================

    @Test
    @DisplayName("单票超所有候选车容量：登记 OVERSIZE_SINGLE_ORDER 且该单不进方案")
    void testOversizeOrderRegisteredWithType() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        OrderClassifyGroupDTO group = groupWithItem("4001");
        // 货重 5000kg 远超 1000kg 的车
        group.getCargoItems().get(0).setWeight(bd("5000"));
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(group));
        stubBatch(Map.of(LINE_ID_1, List.of(truck(1L))));

        List<OrderLineTripsTruckDriverDTO> result =
                service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID);

        assertTrue(result.isEmpty());
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(scheduleExceptionOrderService).registerExceptionOrder(
                eq("4001"), eq(AGENCY_ID), reason.capture());
        assertTrue(reason.getValue().contains("OVERSIZE_SINGLE_ORDER"),
                () -> "实际原因：" + reason.getValue());
    }

    @Test
    @DisplayName("登记异常单本身抛异常：被吞掉，不影响其它订单与返回结果")
    void testRegisterFailureSwallowed() {
        CacheLineDetailEntity cache = cache(LINE_ID_1);
        OrderClassifyGroupDTO group = groupWithItem("5001");
        OrderLineSimpleDTO line = new OrderLineSimpleDTO(cache, List.of(group));
        stubBatch(Collections.emptyMap());
        org.mockito.Mockito.doThrow(new RuntimeException("db down"))
                .when(scheduleExceptionOrderService)
                .registerExceptionOrder(eq("5001"), eq(AGENCY_ID), anyString());

        assertDoesNotThrow(() -> service.execute(List.of(line), 1L, 1L, 1L, AGENCY_ID));
    }

    // ==================== 辅助 ====================

    /** 桩：批量装配返回按线路分组的候选池 */
    private void stubBatch(Map<Long, List<LoadVehicleCandidate>> pool) {
        when(loadCandidateAssembler.assembleBatch(anyList(), any(), any())).thenReturn(pool);
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    private static String contains(String s) {
        return org.mockito.ArgumentMatchers.contains(s);
    }

    private static CacheLineDetailEntity cache(Long transportLineId) {
        CacheLineDetailEntity c = new CacheLineDetailEntity();
        c.setTransportLineId(transportLineId);
        return c;
    }

    /** 分组：仅含订单号，cargoItems 为空 */
    private static OrderClassifyGroupDTO group(String orderId) {
        OrderClassifyGroupDTO g = new OrderClassifyGroupDTO();
        g.setOrders(List.of(orderId));
        return g;
    }

    /** 分组：带一条完整货量项（100kg / 1m³ / 1 件） */
    private static OrderClassifyGroupDTO groupWithItem(String orderId) {
        OrderClassifyGroupDTO g = new OrderClassifyGroupDTO();
        g.setCargoItems(new ArrayList<>(List.of(item(orderId))));
        return g;
    }

    private static LoadCargoItem item(String orderId) {
        return LoadCargoItem.builder()
                .orderId(orderId)
                .quantity(1)
                .weight(bd("100"))
                .volume(bd("1"))
                .build();
    }

    private static LoadVehicleCandidate truck(Long truckId) {
        // departureTime 设得足够远（30 天后），确保任何运行时间都 ≥ minDepartureLeadMinutes 门槛，
        // 避免因 execute() 用实时 LocalDateTime.now() 导致 flaky（DEPARTURE_TOO_SOON 淘汰）。
        LocalDateTime farFuture = LocalDateTime.now().plusDays(30);
        return LoadVehicleCandidate.builder()
                .tripsId(500L + truckId)
                .truckId(truckId)
                .driverId(200L + truckId)
                .transportLineId(LINE_ID_1)
                .departureTime(farFuture)
                .allowableLoad(bd("1000"))
                .allowableVolume(bd("5"))
                .truckStatus(1)
                .onlineStatus(1)
                .driverStatus(1)
                .occupied(false)
                .build();
    }
}
