package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.enums.driverjob.DriverJobStatus;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.enums.transporttask.TransportTaskStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.mapper.DriverJobMapper;
import com.itxinfei.logistics.mapper.TaskTransportMapper;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.service.station.IStationOpsService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 配载方案「发运门禁」单元测试（C8《77》§8.7 / §11.2 WORK 集成测试）
 *
 * <p>被测方法 {@link LoadPlanServiceImpl#departure(Long)}：必须 SEALED(4) 且交接单双方已确认才能发运；
 * DEPARTED(7) 拒绝重复；随后推进运输任务 → 司机作业单 → 方案 DEPARTED。
 * 运单 LOADED、订单 5→6 属跨服务回写，已移出本地事务、提交后逐条容错（P1-#8）：
 * 单条远程缺失或失败只告警待人工核查，不回滚本地发运结果，故相关用例断言「照常发车」而非抛异常。</p>
 *
 * <p>纯 Mockito + 反射注入，不依赖 Spring 容器与数据库；状态机用真实 {@link StateTransitionValidator}
 * （静态初始化，可直接 new）。</p>
 */
class LoadPlanServiceImplDepartureTest {

    private static final Long PLAN_ID = 1001L;
    private static final Long TASK_ID = 2001L;
    private static final Long DRIVER_ID = 3001L;
    private static final Long TRANSPORT_ORDER_ID = 4001L;
    private static final String ORDER_ID = "915001";
    private static final String SEAL_NO = "SL20261128001";

    private LoadPlanServiceImpl service;

    private WorkLoadPlanMapper baseMapper;
    private WorkLoadPlanOrderMapper planOrderMapper;
    private TaskTransportMapper taskTransportMapper;
    private TransportOrderMapper transportOrderMapper;
    private DriverJobMapper driverJobMapper;
    private TransportOrderFeign transportOrderFeign;
    private OrderFeign orderFeign;
    private IStationOpsService stationOpsService;

    @BeforeEach
    void setUp() {
        baseMapper = mock(WorkLoadPlanMapper.class);
        planOrderMapper = mock(WorkLoadPlanOrderMapper.class);
        taskTransportMapper = mock(TaskTransportMapper.class);
        transportOrderMapper = mock(TransportOrderMapper.class);
        driverJobMapper = mock(DriverJobMapper.class);
        transportOrderFeign = mock(TransportOrderFeign.class);
        orderFeign = mock(OrderFeign.class);
        stationOpsService = mock(IStationOpsService.class);
        // 默认已交接双方确认：既有用例聚焦发运链路本身，交接门禁用专门用例覆盖
        when(stationOpsService.isHandoverConfirmed(anyLong())).thenReturn(true);
        // transitionPlan 的 CAS 更新必须返回 1 才算生效；既有用例默认放行状态流转
        when(baseMapper.update(isNull(), any())).thenReturn(1);

        service = new LoadPlanServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", baseMapper);
        ReflectionTestUtils.setField(service, "planOrderMapper", planOrderMapper);
        ReflectionTestUtils.setField(service, "taskTransportMapper", taskTransportMapper);
        ReflectionTestUtils.setField(service, "transportOrderMapper", transportOrderMapper);
        ReflectionTestUtils.setField(service, "driverJobMapper", driverJobMapper);
        ReflectionTestUtils.setField(service, "transportOrderFeign", transportOrderFeign);
        ReflectionTestUtils.setField(service, "orderFeign", orderFeign);
        ReflectionTestUtils.setField(service, "stationOpsService", stationOpsService);
        // 真实状态机（静态初始化），保证门禁判定与生产一致
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());
        // MyBatis-Plus lambda 列缓存：无 Spring 容器时需手动初始化，否则 wrapper.set(实体::getField) 报
        // "can not find lambda cache for this entity"（仅影响单测装配，不改变被测逻辑）
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlan.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanOrder.class);
        TableInfoHelper.initTableInfo(assistant, TaskTransport.class);
        TableInfoHelper.initTableInfo(assistant, DriverJob.class);
    }

    // ==================== 门禁：状态不合法一律 400 ====================

    @Test
    void departure_方案不存在_抛400() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(null);
        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("配载方案不存在"));
    }

    @Test
    void departure_草稿未封签_拒绝() {
        assertRejectedWhenNotSealed(LoadPlanStatus.DRAFT.getCode());
    }

    @Test
    void departure_已确认未封签_拒绝() {
        assertRejectedWhenNotSealed(LoadPlanStatus.CONFIRMED.getCode());
    }

    @Test
    void departure_装车中未封签_拒绝() {
        assertRejectedWhenNotSealed(LoadPlanStatus.LOADING.getCode());
    }

    @Test
    void departure_已发车_拒绝重复发运() {
        WorkLoadPlan plan = sealedPlan();
        plan.setStatus(LoadPlanStatus.DEPARTED.getCode());
        when(baseMapper.selectById(PLAN_ID)).thenReturn(plan);

        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("方案已发车"), ex.getMsg());
        // 门禁在最前，不得触碰任务
        verify(taskTransportMapper, never()).selectById(anyLong());
    }

    @Test
    void departure_未交接双确认_拒绝() {
        WorkLoadPlan plan = sealedPlan();
        when(baseMapper.selectById(PLAN_ID)).thenReturn(plan);
        when(stationOpsService.isHandoverConfirmed(PLAN_ID)).thenReturn(false);

        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("未完成交接双方确认"), ex.getMsg());
        // 交接门禁在任务推进之前，不得触碰任务
        verify(taskTransportMapper, never()).selectById(anyLong());
        verify(taskTransportMapper, never()).update(isNull(), any());
    }

    private void assertRejectedWhenNotSealed(Integer status) {
        WorkLoadPlan plan = sealedPlan();
        plan.setStatus(status);
        when(baseMapper.selectById(PLAN_ID)).thenReturn(plan);

        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("请先完成装车核验并封签"), ex.getMsg());
        verify(taskTransportMapper, never()).update(isNull(), any());
    }

    // ==================== 门禁：任务侧前置校验 ====================

    @Test
    void departure_关联任务不存在_拒绝() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(null);

        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("运输任务不存在"), ex.getMsg());
    }

    @Test
    void departure_任务状态不允许发运_拒绝() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        // COMPLETED(4) → PROCESSING(2) 不在状态机允许集内
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.COMPLETED.getCode()));

        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("运输任务状态不允许发运"), ex.getMsg());
        verify(taskTransportMapper, never()).update(isNull(), any());
    }

    @Test
    void departure_任务并发更新失败_拒绝() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        // 乐观更新影响行数为 0：任务已被其他线程推进
        when(taskTransportMapper.update(isNull(), any())).thenReturn(0);

        XfException ex = assertThrows(XfException.class, () -> service.departure(PLAN_ID));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("运输任务状态已变化"), ex.getMsg());
        // 方案不得流转到已发车
        verify(baseMapper, never()).update(isNull(), any());
    }

    @Test
    void departure_清单运单不存在_告警跳过不阻断发运() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(driverJobMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        // 跨服务回写改为提交后逐条容错：运单查不到只告警跳过，不回滚本地发运
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(null);

        assertTrue(service.departure(PLAN_ID));

        ArgumentCaptor<LambdaUpdateWrapper> planCap = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(baseMapper).update(isNull(), planCap.capture());
        assertTrue(planCap.getValue().getParamNameValuePairs().values()
                        .contains(LoadPlanStatus.DEPARTED.getCode()),
                "远程回写缺口不得阻断本地发运，方案应照常流转已发车");
    }

    // ==================== 成功路径：全链路推进 ====================

    @Test
    void departure_已封签_全链路推进并置方案已发车() {
        WorkLoadPlan plan = sealedPlan();
        when(baseMapper.selectById(PLAN_ID)).thenReturn(plan);
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(driverJobMapper.selectList(any())).thenReturn(Collections.singletonList(driverJob()));
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder());
        when(transportOrderFeign.updateById(anyLong(), any())).thenReturn(updatedTransportOrder());
        when(orderFeign.findById(ORDER_ID)).thenReturn(order(OrderStatus.FOR_LOADING.getCode()));
        when(orderFeign.updateById(anyString(), any())).thenReturn(updatedOrder());

        assertTrue(service.departure(PLAN_ID));

        // 1) 运输任务 → PROCESSING，并回写封签号
        ArgumentCaptor<LambdaUpdateWrapper> taskCap = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(taskTransportMapper).update(isNull(), taskCap.capture());
        Collection<Object> taskValues = taskCap.getValue().getParamNameValuePairs().values();
        assertTrue(taskValues.contains(TransportTaskStatus.PROCESSING.getCode()),
                "运输任务应推进到 PROCESSING");
        assertTrue(taskValues.contains(SEAL_NO), "发运应回写封签号");

        // 2) 司机作业单 PENDING → PROCESSING
        ArgumentCaptor<LambdaUpdateWrapper> jobCap = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(driverJobMapper).update(isNull(), jobCap.capture());
        assertTrue(jobCap.getValue().getParamNameValuePairs().values()
                        .contains(DriverJobStatus.PROCESSING.getCode()),
                "司机作业单应推进到 PROCESSING");

        // 3) 运单非 LOADED 时回写 LOADED
        ArgumentCaptor<TransportOrderDTO> toCap = ArgumentCaptor.forClass(TransportOrderDTO.class);
        verify(transportOrderFeign).updateById(eq(TRANSPORT_ORDER_ID), toCap.capture());
        assertEquals(TransportOrderStatus.LOADED.getCode(), toCap.getValue().getStatus());

        // 4) 订单 待装车(5) → 运输中(6)
        ArgumentCaptor<OrderDTO> orderCap = ArgumentCaptor.forClass(OrderDTO.class);
        verify(orderFeign).updateById(eq(ORDER_ID), orderCap.capture());
        assertEquals(OrderStatus.IN_TRANSIT.getCode(), orderCap.getValue().getStatus());

        // 5) 方案 SEALED → DEPARTED（内存态同步更新）
        ArgumentCaptor<LambdaUpdateWrapper> planCap = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(baseMapper).update(isNull(), planCap.capture());
        assertTrue(planCap.getValue().getParamNameValuePairs().values()
                        .contains(LoadPlanStatus.DEPARTED.getCode()),
                "方案应流转到 DEPARTED");
        assertEquals(LoadPlanStatus.DEPARTED.getCode(), plan.getStatus(),
                "transitionPlan 需同步内存态，避免同事务后续读取旧状态");
    }

    @Test
    void departure_无司机_跳过司机作业单推进() {
        WorkLoadPlan plan = sealedPlan();
        plan.setDriverId(null);
        when(baseMapper.selectById(PLAN_ID)).thenReturn(plan);
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(transportOrderAlreadyLoaded());
        when(orderFeign.findById(ORDER_ID)).thenReturn(order(OrderStatus.IN_TRANSIT.getCode()));

        assertTrue(service.departure(PLAN_ID));
        verify(driverJobMapper, never()).selectList(any());
        verify(driverJobMapper, never()).update(isNull(), any());
        // 订单已在途则不重复推进 OMS
        verify(orderFeign, never()).updateById(anyString(), any());
    }

    @Test
    void departure_运单已装车_跳过Feign回写() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(driverJobMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(transportOrderAlreadyLoaded());
        when(orderFeign.findById(ORDER_ID)).thenReturn(order(OrderStatus.IN_TRANSIT.getCode()));

        assertTrue(service.departure(PLAN_ID));
        verify(transportOrderFeign, never()).updateById(anyLong(), any());
    }

    @Test
    void departure_订单已在途_跳过OMS重复推进() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(driverJobMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(transportOrderAlreadyLoaded());
        when(orderFeign.findById(ORDER_ID)).thenReturn(order(OrderStatus.IN_TRANSIT.getCode()));

        assertTrue(service.departure(PLAN_ID));
        verify(orderFeign).findById(ORDER_ID);
        verify(orderFeign, never()).updateById(anyString(), any());
    }

    @Test
    void departure_订单推进失败_告警但方案照常发车() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(driverJobMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(transportOrderAlreadyLoaded());
        when(orderFeign.findById(ORDER_ID)).thenReturn(order(OrderStatus.FOR_LOADING.getCode()));
        // OMS 失败：返回无 id 的 DTO（Feign 解析错误体的情形）
        when(orderFeign.updateById(anyString(), any())).thenReturn(new OrderDTO());

        assertTrue(service.departure(PLAN_ID));

        // P1-#8 逐条容错：远程推进失败仅告警待人工核查，本地发运结果不回滚
        ArgumentCaptor<LambdaUpdateWrapper> planCap = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(baseMapper).update(isNull(), planCap.capture());
        assertTrue(planCap.getValue().getParamNameValuePairs().values()
                        .contains(LoadPlanStatus.DEPARTED.getCode()),
                "OMS 回写失败不得回滚本地发运");
    }

    @Test
    void departure_订单查询为空_不推进但不阻断发运() {
        when(baseMapper.selectById(PLAN_ID)).thenReturn(sealedPlan());
        when(taskTransportMapper.selectById(TASK_ID)).thenReturn(task(TransportTaskStatus.PENDING.getCode()));
        when(taskTransportMapper.update(isNull(), any())).thenReturn(1);
        when(driverJobMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(planOrderMapper.selectList(any())).thenReturn(Collections.singletonList(planOrder()));
        when(transportOrderMapper.selectById(TRANSPORT_ORDER_ID)).thenReturn(transportOrderAlreadyLoaded());
        when(orderFeign.findById(ORDER_ID)).thenReturn(null);

        assertTrue(service.departure(PLAN_ID));
        verify(orderFeign, never()).updateById(anyString(), any());
    }

    // ==================== 辅助 ====================

    private WorkLoadPlan sealedPlan() {
        WorkLoadPlan plan = new WorkLoadPlan();
        plan.setId(PLAN_ID);
        plan.setPlanNo("PD20261128001");
        plan.setTaskId(TASK_ID);
        plan.setDriverId(DRIVER_ID);
        plan.setSealNo(SEAL_NO);
        plan.setStatus(LoadPlanStatus.SEALED.getCode());
        return plan;
    }

    private TaskTransport task(Integer status) {
        TaskTransport task = new TaskTransport();
        task.setId(TASK_ID);
        task.setStatus(status);
        return task;
    }

    private DriverJob driverJob() {
        DriverJob job = new DriverJob();
        job.setId(5001L);
        job.setDriverId(DRIVER_ID);
        job.setStatus(DriverJobStatus.PENDING.getCode());
        return job;
    }

    private WorkLoadPlanOrder planOrder() {
        WorkLoadPlanOrder po = new WorkLoadPlanOrder();
        po.setId(6001L);
        po.setPlanId(PLAN_ID);
        po.setTransportOrderId(TRANSPORT_ORDER_ID);
        po.setLoadSeq(1);
        return po;
    }

    /** 运单 CREATED(1)：需要 Feign 回写 LOADED */
    private TransportOrder transportOrder() {
        TransportOrder to = new TransportOrder();
        to.setId(TRANSPORT_ORDER_ID);
        to.setOrderId(Long.valueOf(ORDER_ID));
        to.setStatus(TransportOrderStatus.CREATED.getCode());
        return to;
    }

    /** 运单已 LOADED(2)：跳过 Feign 回写 */
    private TransportOrder transportOrderAlreadyLoaded() {
        TransportOrder to = transportOrder();
        to.setStatus(TransportOrderStatus.LOADED.getCode());
        return to;
    }

    private TransportOrderDTO updatedTransportOrder() {
        TransportOrderDTO dto = new TransportOrderDTO();
        dto.setId(TRANSPORT_ORDER_ID);
        dto.setStatus(TransportOrderStatus.LOADED.getCode());
        return dto;
    }

    private OrderDTO order(Integer status) {
        OrderDTO dto = new OrderDTO();
        dto.setId(ORDER_ID);
        dto.setStatus(status);
        return dto;
    }

    private OrderDTO updatedOrder() {
        OrderDTO dto = new OrderDTO();
        dto.setId(ORDER_ID);
        dto.setStatus(OrderStatus.IN_TRANSIT.getCode());
        return dto;
    }
}
