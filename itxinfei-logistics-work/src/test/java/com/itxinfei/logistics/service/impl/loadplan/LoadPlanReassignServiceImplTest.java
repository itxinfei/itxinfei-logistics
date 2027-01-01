package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.LoadPlanReassignDTO;
import com.itxinfei.logistics.DTO.ReassignResultDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.DecisionLogFeign;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 配载改派单测（《85》批 16）：纯 Mockito，不启容器、不连库。
 *
 * <p>覆盖：DRAFT/CONFIRMED 直接改绑（含只换车）、LOADING 与在途强制改绑并留痕、
 * 原因码非法拒绝、留痕失败不回滚、封签后跳过、无任务跳过、重复请求幂等、入参校验。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
class LoadPlanReassignServiceImplTest {

    private static final Long PLAN_ID = 9001L;
    private static final Long TASK_ID = 9002L;
    private static final Long OLD_TRUCK = 100L;
    private static final Long NEW_TRUCK = 200L;
    private static final Long OLD_DRIVER = 300L;
    private static final Long NEW_DRIVER = 400L;

    private WorkLoadPlanMapper planMapper;
    private TaskTransportMapper taskMapper;
    private DriverJobMapper jobMapper;
    private DecisionLogFeign decisionLogFeign;
    private WorkLoadPlanOrderMapper orderMapper;
    private LoadPlanReassignServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlan.class);
        TableInfoHelper.initTableInfo(assistant, TaskTransport.class);
        TableInfoHelper.initTableInfo(assistant, DriverJob.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanOrder.class);
    }

    @BeforeEach
    void setUp() {
        planMapper = mock(WorkLoadPlanMapper.class);
        taskMapper = mock(TaskTransportMapper.class);
        jobMapper = mock(DriverJobMapper.class);
        decisionLogFeign = mock(DecisionLogFeign.class);
        orderMapper = mock(WorkLoadPlanOrderMapper.class);
        service = new LoadPlanReassignServiceImpl(
                planMapper, taskMapper, jobMapper, decisionLogFeign, orderMapper);

        WorkLoadPlan plan = new WorkLoadPlan();
        plan.setId(PLAN_ID);
        plan.setPlanNo("PLAN_TEST");
        plan.setTaskId(TASK_ID);
        plan.setStatus(1);
        plan.setTruckId(OLD_TRUCK);
        plan.setDriverId(OLD_DRIVER);
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan);

        TaskTransport task = new TaskTransport();
        task.setId(TASK_ID);
        task.setTruckId(OLD_TRUCK);
        task.setStatus(TransportTaskStatus.PENDING.getCode());
        when(taskMapper.selectById(TASK_ID)).thenReturn(task);

        // mock 不会触发 MyBatis 的 ASSIGN_ID 回填，这里手工补 id
        doAnswer(invocation -> {
            invocation.getArgument(0, DriverJob.class).setId(7001L);
            return 1;
        }).when(jobMapper).insert(any(DriverJob.class));
    }

    /** 默认带合法原因码，便于只关注状态机的用例；要断言原因码本身时用下面的重载 */
    private LoadPlanReassignDTO dto(Long truckId, Long driverId, String reason) {
        return dto(truckId, driverId, "VEHICLE_FAULT", reason);
    }

    private LoadPlanReassignDTO dto(Long truckId, Long driverId, String reasonEnum, String reason) {
        LoadPlanReassignDTO dto = new LoadPlanReassignDTO();
        dto.setTruckId(truckId);
        dto.setDriverId(driverId);
        dto.setReasonEnum(reasonEnum);
        dto.setReason(reason);
        return dto;
    }

    @Test
    @DisplayName("CONFIRMED+未发车：直接改绑，作废旧作业单并新建")
    void shouldRebindWhenConfirmedAndPending() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(2); // CONFIRMED

        ReassignResultDTO r = service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, "车辆故障"));

        assertEquals(ReassignResultDTO.REASSIGNED, r.getOutcome());
        assertEquals(TASK_ID, r.getTaskId());
        assertEquals(OLD_TRUCK, r.getOldTruckId());
        assertEquals(NEW_TRUCK, r.getNewTruckId());
        assertEquals(NEW_DRIVER, r.getNewDriverId());

        // 任务与方案各更新一次
        ArgumentCaptor<Wrapper<TaskTransport>> taskWrap = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), taskWrap.capture());
        assertTrue(taskWrap.getValue().getSqlSet().contains("truck_id"));
        assertTrue(taskWrap.getValue().getSqlSet().contains("reassign_pending"));

        ArgumentCaptor<Wrapper<WorkLoadPlan>> planWrap = ArgumentCaptor.forClass(Wrapper.class);
        verify(planMapper).update(any(), planWrap.capture());
        assertTrue(planWrap.getValue().getSqlSet().contains("truck_id"));
        assertTrue(planWrap.getValue().getSqlSet().contains("driver_id"));

        // 旧作业单置「改派」，新作业单落库
        verify(jobMapper).update(any(), any());
        ArgumentCaptor<DriverJob> jobCaptor = ArgumentCaptor.forClass(DriverJob.class);
        verify(jobMapper).insert(jobCaptor.capture());
        assertEquals(NEW_DRIVER, jobCaptor.getValue().getDriverId());
        assertEquals(TASK_ID, jobCaptor.getValue().getTaskTransportId());
        assertNotNull(r.getNewJobId());
    }

    @Test
    @DisplayName("只换车不换人：driverId 留空则沿用方案现司机")
    void shouldKeepDriverWhenOnlyTruckGiven() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(1); // DRAFT

        ReassignResultDTO r = service.reassign(PLAN_ID, dto(NEW_TRUCK, null, null));

        assertEquals(ReassignResultDTO.REASSIGNED, r.getOutcome());
        assertEquals(OLD_DRIVER, r.getNewDriverId());
        ArgumentCaptor<DriverJob> jobCaptor = ArgumentCaptor.forClass(DriverJob.class);
        verify(jobMapper).insert(jobCaptor.capture());
        assertEquals(OLD_DRIVER, jobCaptor.getValue().getDriverId());
    }

    @Test
    @DisplayName("任务在途（PROCESSING）：填原因码后强制改绑，并写合规留痕")
    void shouldForceRebindWhenTaskOnTheWay() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(2); // CONFIRMED
        TaskTransport task = taskMapper.selectById(TASK_ID);
        task.setStatus(TransportTaskStatus.PROCESSING.getCode()); // 2

        ReassignResultDTO r = service.reassign(PLAN_ID,
                dto(NEW_TRUCK, NEW_DRIVER, "VEHICLE_FAULT", "车辆故障"));

        assertEquals(ReassignResultDTO.REASSIGNED, r.getOutcome());
        ArgumentCaptor<Wrapper<TaskTransport>> taskWrap = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskMapper).update(any(), taskWrap.capture());
        assertTrue(taskWrap.getValue().getSqlSet().contains("truck_id"));
        verify(planMapper).update(any(), any());
        verify(jobMapper).insert(any(DriverJob.class));
        verify(decisionLogFeign).apply(eq("REASSIGN"), eq(TASK_ID), eq("VEHICLE_FAULT"), contains("车辆故障"));
    }

    @Test
    @DisplayName("已扫码装车（LOADING）：人工填原因码后同样强制改绑")
    void shouldForceRebindWhenLoading() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(3); // LOADING

        ReassignResultDTO r = service.reassign(PLAN_ID,
                dto(NEW_TRUCK, NEW_DRIVER, "CUSTOMER_REQUEST", "客户临时换车"));

        assertEquals(ReassignResultDTO.REASSIGNED, r.getOutcome());
        assertEquals(NEW_TRUCK, r.getNewTruckId());
        verify(jobMapper).insert(any(DriverJob.class));
        verify(decisionLogFeign).apply(eq("REASSIGN"), eq(TASK_ID), eq("CUSTOMER_REQUEST"), any(String.class));
    }

    @Test
    @DisplayName("已封签：跳过，不触碰任何数据")
    void shouldSkipWhenSealed() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(4); // SEALED

        ReassignResultDTO r = service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, "车辆故障"));

        assertEquals(ReassignResultDTO.SKIPPED_NOT_REASSIGNABLE, r.getOutcome());
        verify(taskMapper, never()).update(any(), any());
        verify(planMapper, never()).update(any(), any());
        verify(jobMapper, never()).insert(any(DriverJob.class));
    }

    @Test
    @DisplayName("方案未绑定运输任务：跳过")
    void shouldSkipWhenNoTask() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setTaskId(null);

        ReassignResultDTO r = service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, null));

        assertEquals(ReassignResultDTO.SKIPPED_NO_TASK, r.getOutcome());
        verify(taskMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("目标车辆与原车一致且未换人：幂等跳过，不重复建作业单")
    void shouldSkipWhenNoChange() {
        ReassignResultDTO r = service.reassign(PLAN_ID, dto(OLD_TRUCK, null, null));

        assertEquals(ReassignResultDTO.SKIPPED_NO_CHANGE, r.getOutcome());
        assertNull(r.getNewJobId());
        verify(taskMapper, never()).update(any(), any());
        verify(jobMapper, never()).insert(any(DriverJob.class));
    }

    @Test
    @DisplayName("原因码缺失或不在白名单：拒绝改派，不落任何库、不写留痕")
    void shouldRejectInvalidReasonEnum() {
        assertThrows(XfException.class,
                () -> service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, null, "车辆故障")));
        assertThrows(XfException.class,
                () -> service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, "NOT_A_REASON", "车辆故障")));

        verify(taskMapper, never()).update(any(), any());
        verify(planMapper, never()).update(any(), any());
        verify(jobMapper, never()).insert(any(DriverJob.class));
        verify(decisionLogFeign, never()).apply(any(), any(), any(), any());
    }

    @Test
    @DisplayName("合规留痕失败（oms 抖动）：不影响改派结果")
    void shouldSucceedWhenDecisionLogFails() {
        when(decisionLogFeign.apply(any(), any(), any(), any())).thenThrow(new RuntimeException("oms down"));

        ReassignResultDTO r = service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, "VEHICLE_FAULT", "车辆故障"));

        assertEquals(ReassignResultDTO.REASSIGNED, r.getOutcome());
        verify(jobMapper).insert(any(DriverJob.class));
    }

    @Test
    @DisplayName("入参缺失：抛 XfException")
    void shouldRejectInvalidArgs() {
        assertThrows(XfException.class, () -> service.reassign(PLAN_ID, dto(null, NEW_DRIVER, null)));
        assertThrows(XfException.class, () -> service.reassign(PLAN_ID, null));
        when(planMapper.selectById(PLAN_ID)).thenReturn(null);
        assertThrows(XfException.class, () -> service.reassign(PLAN_ID, dto(NEW_TRUCK, NEW_DRIVER, null)));
    }

    // ==================== listActiveReassignTasks（第 8 步编排数据源） ====================

    @Test
    @DisplayName("受影响任务查询：按车命中，带出任务状态与货单ID")
    void shouldListActiveTasksByTruck() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(2); // CONFIRMED
        plan.setTransportLineId(55L);
        plan.setTripsId(66L);
        plan.setTruckTypeId(77L);
        plan.setStartOrgId(11L);
        plan.setEndOrgId(22L);
        when(planMapper.selectList(any())).thenReturn(java.util.List.of(plan));

        WorkLoadPlanOrder o1 = new WorkLoadPlanOrder();
        o1.setPlanId(PLAN_ID);
        o1.setOrderId(8001L);
        WorkLoadPlanOrder o2 = new WorkLoadPlanOrder();
        o2.setPlanId(PLAN_ID);
        o2.setOrderId(8002L);
        when(orderMapper.selectList(any())).thenReturn(java.util.List.of(o1, o2));

        var views = service.listActiveReassignTasks(OLD_TRUCK, null);

        assertEquals(1, views.size());
        var view = views.get(0);
        assertEquals(PLAN_ID, view.getPlanId());
        assertEquals(TASK_ID, view.getTaskId());
        assertEquals(55L, view.getTransportLineId());
        assertEquals(OLD_TRUCK, view.getTruckId());
        assertEquals(2, view.getOrderIds().size());
    }

    @Test
    @DisplayName("受影响任务查询：任务已完成/已取消不进列表（货已离手）")
    void shouldExcludeFinishedTask() {
        WorkLoadPlan plan = planMapper.selectById(PLAN_ID);
        plan.setStatus(2);
        when(planMapper.selectList(any())).thenReturn(java.util.List.of(plan));

        TaskTransport task = taskMapper.selectById(TASK_ID);
        task.setStatus(TransportTaskStatus.COMPLETED.getCode());

        assertTrue(service.listActiveReassignTasks(OLD_TRUCK, null).isEmpty());
        verify(orderMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("受影响任务查询：两个ID都空返回空列表，不查库")
    void shouldReturnEmptyWhenNoIdGiven() {
        assertTrue(service.listActiveReassignTasks(null, null).isEmpty());
        verify(planMapper, never()).selectList(any());
    }
}
