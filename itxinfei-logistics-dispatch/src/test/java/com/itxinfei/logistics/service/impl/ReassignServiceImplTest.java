package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.loadplan.model.LoadVehicleCandidate;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignTaskView;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import com.itxinfei.logistics.service.LoadCandidateAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 自动改派编排单测（《85》批 16 · CAP-02）。
 *
 * <p>覆盖状态机四分支：未发车 DRAFT/CONFIRMED 自动改绑、LOADING 转人工、在途 PROCESSING 转人工、
 * 司机离岗同车换人、无备用车转人工、work 返回 NEED_MANUAL/SKIPPED_NO_CHANGE 的处置、Feign 异常兜底。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
class ReassignServiceImplTest {

    private static final Long TRUCK = 100L;
    private static final Long OLD_DRIVER = 300L;
    private static final Long NEW_TRUCK = 200L;
    private static final Long NEW_DRIVER = 400L;
    private static final Long LINE = 55L;
    private static final Long TASK = 9002L;
    private static final Long PLAN = 9001L;
    private static final Long ORG = 11L;

    private LoadPlanFeign loadPlanFeign;
    private IScheduleExceptionOrderService exceptionOrderService;
    private LoadCandidateAssembler assembler;
    private ReassignServiceImpl service;

    @BeforeEach
    void setUp() {
        loadPlanFeign = mock(LoadPlanFeign.class);
        exceptionOrderService = mock(IScheduleExceptionOrderService.class);
        assembler = mock(LoadCandidateAssembler.class);
        service = new ReassignServiceImpl(loadPlanFeign, exceptionOrderService, assembler);

        when(loadPlanFeign.reassignTasks(any(), any()))
                .thenReturn(Result.ok().put("data", List.of(toMap(view()))));
    }

    /**
     * 模拟 Feign 反序列化后的线格式：Result.data 是 List&lt;LinkedHashMap&gt;，不是强类型对象。
     */
    private Map<String, Object> toMap(ReassignTaskView v) {
        Map<String, Object> m = new HashMap<>();
        m.put("planId", v.getPlanId());
        m.put("taskId", v.getTaskId());
        m.put("transportLineId", v.getTransportLineId());
        m.put("tripsId", v.getTripsId());
        m.put("truckTypeId", v.getTruckTypeId());
        m.put("truckId", v.getTruckId());
        m.put("driverId", v.getDriverId());
        m.put("startOrgId", v.getStartOrgId());
        m.put("endOrgId", v.getEndOrgId());
        m.put("planStatus", v.getPlanStatus());
        m.put("taskStatus", v.getTaskStatus());
        m.put("taskReassignPending", v.getTaskReassignPending());
        m.put("orderIds", v.getOrderIds());
        return m;
    }

    private ReassignTaskView view() {
        return view(2, 1); // CONFIRMED + PENDING
    }

    private ReassignTaskView view(Integer planStatus, Integer taskStatus) {
        ReassignTaskView v = new ReassignTaskView();
        v.setPlanId(PLAN);
        v.setTaskId(TASK);
        v.setTransportLineId(LINE);
        v.setTruckTypeId(77L);
        v.setTruckId(TRUCK);
        v.setDriverId(OLD_DRIVER);
        v.setStartOrgId(ORG);
        v.setEndOrgId(22L);
        v.setPlanStatus(planStatus);
        v.setTaskStatus(taskStatus);
        v.setOrderIds(List.of(8001L));
        return v;
    }

    /** 过门禁的候选车：可用、未占用、两小时后发车 */
    private LoadVehicleCandidate candidate(Long truckId, Long driverId, Long typeId) {
        return LoadVehicleCandidate.builder()
                .truckId(truckId)
                .driverId(driverId)
                .truckTypeId(typeId)
                .transportLineId(LINE)
                .truckStatus(1)
                .fault(0)
                .onlineStatus(1)
                .driverStatus(1)
                .dutyStatus(1)
                .occupied(false)
                .departureTime(LocalDateTime.now().plusHours(2))
                .build();
    }

    private void stubCandidates(LoadVehicleCandidate... list) {
        Map<Long, List<LoadVehicleCandidate>> map = new HashMap<>();
        map.put(LINE, List.of(list));
        when(assembler.assembleBatch(any(), any(), any())).thenReturn(map);
    }

    private void stubReassignResult(String outcome) {
        Map<String, Object> data = new HashMap<>();
        data.put("outcome", outcome);
        when(loadPlanFeign.internalReassign(anyLong(), any())).thenReturn(Result.ok().put("data", data));
    }

    @Test
    @DisplayName("车辆故障·方案已确认未发车：选备用车自动改绑，原因码 VEHICLE_FAULT")
    void shouldAutoRebindWhenConfirmedAndPending() {
        stubCandidates(candidate(NEW_TRUCK, NEW_DRIVER, 77L));
        stubReassignResult("REASSIGNED");

        int handled = service.reassignByTruck(TRUCK, "车辆异响");

        assertEquals(1, handled);
        ArgumentCaptor<LoadPlanReassignDTO> dtoCaptor = ArgumentCaptor.forClass(LoadPlanReassignDTO.class);
        verify(loadPlanFeign).internalReassign(eq(PLAN), dtoCaptor.capture());
        assertEquals(NEW_TRUCK, dtoCaptor.getValue().getTruckId());
        assertNull(dtoCaptor.getValue().getDriverId()); // 只换车不换人
        assertEquals("VEHICLE_FAULT", dtoCaptor.getValue().getReasonEnum());
        verify(exceptionOrderService, never()).registerExceptionOrder(any(), any(), any());
    }

    @Test
    @DisplayName("车辆故障·任务在途（PROCESSING）：不换车，登记异常单转人工")
    void shouldRegisterExceptionWhenTaskOnTheWay() {
        when(loadPlanFeign.reassignTasks(any(), any()))
                .thenReturn(Result.ok().put("data", List.of(toMap(view(2, 2)))));
        stubCandidates(candidate(NEW_TRUCK, NEW_DRIVER, 77L));

        service.reassignByTruck(TRUCK, "车辆故障");

        verify(loadPlanFeign, never()).internalReassign(anyLong(), any());
        verify(exceptionOrderService).registerExceptionOrder(eq("8001"), eq(ORG), any());
    }

    @Test
    @DisplayName("车辆故障·方案装车中（LOADING）：保守转人工，不自动换车")
    void shouldRegisterExceptionWhenLoading() {
        when(loadPlanFeign.reassignTasks(any(), any()))
                .thenReturn(Result.ok().put("data", List.of(toMap(view(3, 1)))));

        service.reassignByTruck(TRUCK, "车辆故障");

        verify(loadPlanFeign, never()).internalReassign(anyLong(), any());
        verify(exceptionOrderService).registerExceptionOrder(eq("8001"), eq(ORG), any());
    }

    @Test
    @DisplayName("车辆故障·同线路无合格备用车：转人工")
    void shouldRegisterExceptionWhenNoCandidate() {
        stubCandidates(); // 空候选

        service.reassignByTruck(TRUCK, "车辆故障");

        verify(loadPlanFeign, never()).internalReassign(anyLong(), any());
        verify(exceptionOrderService).registerExceptionOrder(eq("8001"), eq(ORG), any());
    }

    @Test
    @DisplayName("work 返回 NEED_MANUAL：补异常单，不让任务漏跟进")
    void shouldRegisterExceptionWhenWorkNeedManual() {
        stubCandidates(candidate(NEW_TRUCK, NEW_DRIVER, 77L));
        stubReassignResult("NEED_MANUAL");

        service.reassignByTruck(TRUCK, "车辆故障");

        verify(exceptionOrderService).registerExceptionOrder(eq("8001"), eq(ORG), any());
    }

    @Test
    @DisplayName("重复事件重放（SKIPPED_NO_CHANGE）：幂等跳过，不重复登记")
    void shouldSkipWhenNoChange() {
        stubCandidates(candidate(NEW_TRUCK, NEW_DRIVER, 77L));
        stubReassignResult("SKIPPED_NO_CHANGE");

        service.reassignByTruck(TRUCK, "车辆故障");

        verify(exceptionOrderService, never()).registerExceptionOrder(any(), any(), any());
    }

    @Test
    @DisplayName("司机离岗·同车有替班：换人不换车")
    void shouldReplaceDriverOnSameTruck() {
        // 同车替班：本方案正占用这辆车，候选 occupied=true，需放行 TRUCK_OCCUPIED
        LoadVehicleCandidate sameTruck = LoadVehicleCandidate.builder()
                .truckId(TRUCK)
                .driverId(NEW_DRIVER)
                .truckTypeId(77L)
                .transportLineId(LINE)
                .truckStatus(1)
                .fault(0)
                .onlineStatus(1)
                .driverStatus(1)
                .dutyStatus(1)
                .occupied(true)
                .departureTime(LocalDateTime.now().plusHours(2))
                .build();
        stubCandidates(sameTruck);
        stubReassignResult("REASSIGNED");

        service.reassignByDriver(OLD_DRIVER, TRUCK, "司机离岗");

        ArgumentCaptor<LoadPlanReassignDTO> dtoCaptor = ArgumentCaptor.forClass(LoadPlanReassignDTO.class);
        verify(loadPlanFeign).internalReassign(eq(PLAN), dtoCaptor.capture());
        assertEquals(TRUCK, dtoCaptor.getValue().getTruckId());
        assertEquals(NEW_DRIVER, dtoCaptor.getValue().getDriverId());
        assertEquals("DRIVER_OFFLINE", dtoCaptor.getValue().getReasonEnum());
    }

    @Test
    @DisplayName("司机离岗·在途：不动（等 work 宽限到期转人工）")
    void shouldDoNothingWhenDriverOffDutyOnTheWay() {
        when(loadPlanFeign.reassignTasks(any(), any()))
                .thenReturn(Result.ok().put("data", List.of(toMap(view(2, 2)))));

        service.reassignByDriver(OLD_DRIVER, TRUCK, "司机离岗");

        verify(loadPlanFeign, never()).internalReassign(anyLong(), any());
        verify(exceptionOrderService, never()).registerExceptionOrder(any(), any(), any());
    }

    @Test
    @DisplayName("Feign 调用异常：兜底登记异常单，不抛出")
    void shouldRegisterExceptionWhenFeignThrows() {
        stubCandidates(candidate(NEW_TRUCK, NEW_DRIVER, 77L));
        when(loadPlanFeign.internalReassign(anyLong(), any())).thenThrow(new RuntimeException("work down"));

        service.reassignByTruck(TRUCK, "车辆故障");

        verify(exceptionOrderService).registerExceptionOrder(eq("8001"), eq(ORG), any());
    }

    @Test
    @DisplayName("受影响任务查询失败/为空：安全返回，不误登记")
    void shouldDoNothingWhenQueryFails() {
        when(loadPlanFeign.reassignTasks(any(), any())).thenReturn(Result.error("降级"));

        assertEquals(0, service.reassignByTruck(TRUCK, "车辆故障"));
        verify(loadPlanFeign, never()).internalReassign(anyLong(), any());
        verify(exceptionOrderService, never()).registerExceptionOrder(any(), any(), any());
    }
}
