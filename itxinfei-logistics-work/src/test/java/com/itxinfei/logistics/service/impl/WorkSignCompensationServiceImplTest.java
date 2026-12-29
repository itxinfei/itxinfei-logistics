package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.itxinfei.logistics.DTO.SignApplyDTO;
import com.itxinfei.logistics.common.context.TenantContextHolder;
import com.itxinfei.logistics.common.context.TenantResolver;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.WorkSignCompensation;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskSignStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.mapper.WorkSignCompensationMapper;
import com.itxinfei.logistics.service.ITaskPickupDispatchService;
import com.itxinfei.logistics.service.ITransportOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 妥投签收编排补偿（C2 / SIG-006）单元测试。
 *
 * <p>覆盖：参数校验、首次三方写全链路、幂等命中已成功、失败登记退避、oms 终态冲突(409)不可重试转人工、
 * 多实例租约抢占失败跳过、断点续跑、重试超限转 FAILED。</p>
 *
 * <p>纯 Mockito，不依赖 Spring 容器与数据库；{@link TenantResolver#getTenantId()} 为静态方法，
 * 用 mockStatic 固定当前租户。</p>
 */
class WorkSignCompensationServiceImplTest {

    private static final Long TENANT_ID = 7L;
    private static final Long TRANSPORT_ORDER_ID = 4001L;
    private static final Long TASK_ID = 5001L;
    private static final String ORDER_ID = "915001";
    private static final String REQUEST_NO = TRANSPORT_ORDER_ID + ":1";

    private WorkSignCompensationMapper mapper;
    private ITransportOrderService transportOrderService;
    private ITaskPickupDispatchService taskPickupDispatchService;
    private OrderFeign orderFeign;
    private WorkSignCompensationServiceImpl service;

    @BeforeEach
    void setUp() {
        mapper = mock(WorkSignCompensationMapper.class);
        transportOrderService = mock(ITransportOrderService.class);
        taskPickupDispatchService = mock(ITaskPickupDispatchService.class);
        orderFeign = mock(OrderFeign.class);

        service = new WorkSignCompensationServiceImpl();
        org.springframework.test.util.ReflectionTestUtils.setField(service, "signCompensationMapper", mapper);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "transportOrderService", transportOrderService);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "taskPickupDispatchService", taskPickupDispatchService);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "orderFeign", orderFeign);

        // MyBatis-Plus lambda 列缓存：无 Spring 容器时需手动初始化，否则 wrapper.set(实体::getField) 报
        // "can not find lambda cache for this entity"（仅影响单测装配，不改变被测逻辑）
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkSignCompensation.class);

        when(mapper.updateById(any(WorkSignCompensation.class))).thenReturn(1);
        when(mapper.insert(any(WorkSignCompensation.class))).thenReturn(1);
        when(transportOrderService.updateById(any())).thenReturn(true);
        when(taskPickupDispatchService.updateById(any())).thenReturn(true);
    }

    // ==================== apply：入口校验与幂等 ====================

    @Test
    void apply_参数不全_抛400() {
        SignApplyDTO dto = new SignApplyDTO();
        dto.setRequestNo(REQUEST_NO);

        XfException ex = assertThrows(XfException.class, () -> service.apply(dto));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMsg().contains("参数不完整"), ex.getMsg());
        verify(mapper, never()).insert(any(WorkSignCompensation.class));
    }

    @Test
    void apply_首次成功_三方写入且置成功() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            when(mapper.selectOne(any())).thenReturn(null);
            when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
            when(orderFeign.signForDelivery(eq(ORDER_ID), any())).thenReturn(Result.ok());
            when(taskPickupDispatchService.getById(TASK_ID)).thenReturn(task(PickupDispatchTaskStatus.PROCESSING.getCode()));

            service.apply(signDto(true));

            // 运单 → 已签收(5)
            ArgumentCaptor<TransportOrder> toCap = ArgumentCaptor.forClass(TransportOrder.class);
            verify(transportOrderService).updateById(toCap.capture());
            assertEquals(TransportOrderStatus.RECEIVED.getCode(), toCap.getValue().getStatus());
            // 订单走 oms 内部端点
            verify(orderFeign).signForDelivery(eq(ORDER_ID), any());
            // 派件任务 → 已完成 + 签收标记
            ArgumentCaptor<TaskPickupDispatch> taskCap = ArgumentCaptor.forClass(TaskPickupDispatch.class);
            verify(taskPickupDispatchService).updateById(taskCap.capture());
            assertEquals(PickupDispatchTaskStatus.COMPLETED.getCode(), taskCap.getValue().getStatus());
            assertEquals(PickupDispatchTaskSignStatus.RECEIVED.getCode(), taskCap.getValue().getSignStatus());

            // 最终落库状态 SUCCESS
            ArgumentCaptor<WorkSignCompensation> rowCap = ArgumentCaptor.forClass(WorkSignCompensation.class);
            verify(mapper, times(4)).updateById(rowCap.capture()); // markStep×3 + 收尾
            List<WorkSignCompensation> rows = rowCap.getAllValues();
            assertEquals(WorkSignCompensation.STATUS_SUCCESS, rows.get(rows.size() - 1).getStatus());
            assertNull(rows.get(rows.size() - 1).getNextRetryTime());
            assertNotNull(rows.get(rows.size() - 1).getFinishTime());
        }
    }

    @Test
    void apply_重复提交已成功_幂等直接返回() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            WorkSignCompensation done = pendingRow();
            done.setStatus(WorkSignCompensation.STATUS_SUCCESS);
            done.setStep(WorkSignCompensation.STEP_TASK);
            when(mapper.selectOne(any())).thenReturn(done);

            service.apply(signDto(true));

            verify(orderFeign, never()).signForDelivery(anyString(), any());
            verify(transportOrderService, never()).updateById(any());
        }
    }

    @Test
    void apply_记录已FAILED_拒绝并提示人工() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            WorkSignCompensation failed = pendingRow();
            failed.setStatus(WorkSignCompensation.STATUS_FAILED);
            when(mapper.selectOne(any())).thenReturn(failed);

            XfException ex = assertThrows(XfException.class, () -> service.apply(signDto(true)));
            assertEquals(500, ex.getCode());
            assertTrue(ex.getMsg().contains("人工核对"), ex.getMsg());
        }
    }

    @Test
    void apply_并发同键抢插_复用已存在行() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            when(mapper.selectOne(any()))
                    .thenReturn(null)              // 首次查无
                    .thenReturn(pendingRow());     // 抢插冲突后回查命中
            when(mapper.insert(any(WorkSignCompensation.class))).thenThrow(new DuplicateKeyException("uk_tenant_request"));
            when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
            when(orderFeign.signForDelivery(eq(ORDER_ID), any())).thenReturn(Result.ok());
            when(taskPickupDispatchService.getById(TASK_ID)).thenReturn(task(PickupDispatchTaskStatus.PROCESSING.getCode()));

            // 不应抛出并发异常
            service.apply(signDto(true));
            verify(mapper, times(2)).selectOne(any());
        }
    }

    // ==================== apply：失败登记与不可重试 ====================

    @Test
    void apply_首次失败可重试_登记PENDING并提示稍后查看() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            when(mapper.selectOne(any())).thenReturn(null);
            when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
            when(transportOrderService.updateById(any())).thenReturn(false); // 运单写失败

            XfException ex = assertThrows(XfException.class, () -> service.apply(signDto(true)));
            assertEquals(500, ex.getCode());
            assertTrue(ex.getMsg().contains("正在确认三方状态"), ex.getMsg());

            ArgumentCaptor<WorkSignCompensation> cap = ArgumentCaptor.forClass(WorkSignCompensation.class);
            verify(mapper).updateById(cap.capture());
            assertEquals(WorkSignCompensation.STATUS_PENDING, cap.getValue().getStatus());
            assertEquals(1, cap.getValue().getRetryCount());
            assertNotNull(cap.getValue().getNextRetryTime(), "应进入退避等待");
            assertEquals(WorkSignCompensation.STEP_NONE, cap.getValue().getStep(), "第一步失败，游标不动");
        }
    }

    @Test
    void apply_oms返回409_不可重试_直接转FAILED() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            when(mapper.selectOne(any())).thenReturn(null);
            when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
            Result conflict = Result.error(409, "订单已是终态[10]，不能拒收");
            when(orderFeign.signForDelivery(eq(ORDER_ID), any())).thenReturn(conflict);

            XfException ex = assertThrows(XfException.class, () -> service.apply(signDto(false)));
            assertEquals(500, ex.getCode());
            assertTrue(ex.getMsg().contains("终态"), ex.getMsg());

            ArgumentCaptor<WorkSignCompensation> cap = ArgumentCaptor.forClass(WorkSignCompensation.class);
            verify(mapper, times(2)).updateById(cap.capture()); // markStep(运单) + persistFailure
            WorkSignCompensation last = cap.getAllValues().get(cap.getAllValues().size() - 1);
            assertEquals(WorkSignCompensation.STATUS_FAILED, last.getStatus(), "确定性冲突不应耗尽补偿次数");
            assertEquals(WorkSignCompensation.STEP_TRANSPORT_ORDER, last.getStep(), "运单已成功，游标停在第1步");
        }
    }

    @Test
    void apply_运单已在相反终态_不可重试() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            when(mapper.selectOne(any())).thenReturn(null);
            // 本次 signed=true（目标已签收），但运单已是拒收(6)
            when(transportOrderService.getById(TRANSPORT_ORDER_ID))
                    .thenReturn(transportOrder(TransportOrderStatus.REJECTED.getCode()));

            XfException ex = assertThrows(XfException.class, () -> service.apply(signDto(true)));
            assertEquals(500, ex.getCode());

            ArgumentCaptor<WorkSignCompensation> cap = ArgumentCaptor.forClass(WorkSignCompensation.class);
            verify(mapper).updateById(cap.capture());
            assertEquals(WorkSignCompensation.STATUS_FAILED, cap.getValue().getStatus());
            verify(orderFeign, never()).signForDelivery(anyString(), any());
        }
    }

    // ==================== retryPending：扫描/租约/续跑/超限 ====================

    @Test
    void retryPending_无待处理_直接返回0() {
        when(mapper.selectPendingAcrossTenants(any(), anyInt())).thenReturn(Collections.emptyList());
        assertEquals(0, service.retryPending());
        verify(mapper, never()).update(isNull(), any());
    }

    @Test
    void retryPending_跨租户扫描_先绑定行租户再领租约() {
        WorkSignCompensation row = pendingRow();
        row.setTenantId(999L);
        when(mapper.selectPendingAcrossTenants(any(), anyInt())).thenReturn(Collections.singletonList(row));
        when(mapper.update(isNull(), any())).thenAnswer(inv -> {
            // claim（租户隔离更新）执行前必须已绑定补偿行所属租户，否则更新 0 行
            assertEquals(999L, TenantContextHolder.getTenantId());
            return 0;
        });

        assertEquals(0, service.retryPending());
        assertNull(TenantContextHolder.getTenantId());
    }

    @Test
    void retryPending_抢不到租约_跳过不执行() {
        when(mapper.selectPendingAcrossTenants(any(), anyInt())).thenReturn(Collections.singletonList(pendingRow()));
        when(mapper.update(isNull(), any())).thenReturn(0); // 别的实例已抢

        assertEquals(0, service.retryPending());
        verify(transportOrderService, never()).getById(any());
    }

    @Test
    void retryPending_从断点续跑_跳过已完成步骤() {
        WorkSignCompensation row = pendingRow();
        row.setStep(WorkSignCompensation.STEP_TRANSPORT_ORDER); // 运单已完成
        row.setRetryCount(1);
        when(mapper.selectPendingAcrossTenants(any(), anyInt())).thenReturn(Collections.singletonList(row));
        when(mapper.update(isNull(), any())).thenReturn(1); // claim 成功
        when(orderFeign.signForDelivery(eq(ORDER_ID), any())).thenReturn(Result.ok());
        when(taskPickupDispatchService.getById(TASK_ID)).thenReturn(task(PickupDispatchTaskStatus.PROCESSING.getCode()));

        assertEquals(1, service.retryPending());

        verify(transportOrderService, never()).updateById(any());
        verify(orderFeign).signForDelivery(eq(ORDER_ID), any());
        verify(taskPickupDispatchService).updateById(any());
        assertEquals(WorkSignCompensation.STATUS_SUCCESS, row.getStatus());
    }

    @Test
    void retryPending_重试超限_转FAILED待人工() {
        WorkSignCompensation row = pendingRow();
        row.setRetryCount(4); // 本次将第 5 次
        when(mapper.selectPendingAcrossTenants(any(), anyInt())).thenReturn(Collections.singletonList(row));
        when(mapper.update(isNull(), any())).thenReturn(1);
        when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
        when(transportOrderService.updateById(any())).thenReturn(false); // 一直失败

        assertEquals(0, service.retryPending());
        assertEquals(WorkSignCompensation.STATUS_FAILED, row.getStatus());
        assertEquals(5, row.getRetryCount());
        assertNull(row.getNextRetryTime());
    }

    @Test
    void retryPending_未超限失败_退避时间递增() {
        WorkSignCompensation row = pendingRow();
        row.setRetryCount(0);
        when(mapper.selectPendingAcrossTenants(any(), anyInt())).thenReturn(Collections.singletonList(row));
        when(mapper.update(isNull(), any())).thenReturn(1);
        when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
        when(transportOrderService.updateById(any())).thenReturn(false);

        service.retryPending();
        assertEquals(WorkSignCompensation.STATUS_PENDING, row.getStatus());
        assertEquals(1, row.getRetryCount());
        // 第 1 次退避基数 30s
        assertTrue(row.getNextRetryTime().isAfter(LocalDateTime.now().plusSeconds(25)));
    }

    // ==================== C20 部分签收（stepTask） ====================

    @Test
    void apply_部分签收_写PARTIAL与数量() {
        try (MockedStatic<TenantResolver> tenant = mockStatic(TenantResolver.class)) {
            tenant.when(TenantResolver::getTenantId).thenReturn(TENANT_ID);
            when(mapper.selectOne(any())).thenReturn(null);
            when(transportOrderService.getById(TRANSPORT_ORDER_ID)).thenReturn(transportOrder(TransportOrderStatus.ARRIVED_END.getCode()));
            when(orderFeign.signForDelivery(eq(ORDER_ID), any())).thenReturn(Result.ok());
            when(taskPickupDispatchService.getById(TASK_ID)).thenReturn(task(PickupDispatchTaskStatus.PROCESSING.getCode()));

            SignApplyDTO dto = signDto(true);
            dto.setPlanQuantity(5);
            dto.setReceivedCount(3);
            dto.setPartialReason("外包装破损少收1件");

            service.apply(dto);

            ArgumentCaptor<TaskPickupDispatch> taskCap = ArgumentCaptor.forClass(TaskPickupDispatch.class);
            verify(taskPickupDispatchService).updateById(taskCap.capture());
            TaskPickupDispatch t = taskCap.getValue();
            assertEquals(PickupDispatchTaskStatus.COMPLETED.getCode(), t.getStatus());
            assertEquals(PickupDispatchTaskSignStatus.PARTIAL_RECEIVED.getCode(), t.getSignStatus());
            assertEquals(5, t.getPlanQuantity().intValue());
            assertEquals(3, t.getReceivedCount().intValue());
            assertEquals("外包装破损少收1件", t.getPartialReason());
            assertNotNull(t.getPartialSignTime());
        }
    }

    // ==================== 辅助 ====================

    private SignApplyDTO signDto(boolean signed) {
        SignApplyDTO dto = new SignApplyDTO();
        dto.setRequestNo(REQUEST_NO);
        dto.setOrderId(ORDER_ID);
        dto.setTransportOrderId(TRANSPORT_ORDER_ID);
        dto.setTaskId(TASK_ID);
        dto.setSigned(signed);
        dto.setSignRemark("放门卫");
        return dto;
    }

    private WorkSignCompensation pendingRow() {
        WorkSignCompensation row = new WorkSignCompensation();
        row.setId(9001L);
        row.setTenantId(TENANT_ID);
        row.setRequestNo(REQUEST_NO);
        row.setOrderId(ORDER_ID);
        row.setTransportOrderId(TRANSPORT_ORDER_ID);
        row.setTaskId(TASK_ID);
        row.setSigned(1);
        row.setStatus(WorkSignCompensation.STATUS_PENDING);
        row.setStep(WorkSignCompensation.STEP_NONE);
        row.setRetryCount(0);
        row.setNextRetryTime(LocalDateTime.now().minusMinutes(1));
        row.setCreateTime(LocalDateTime.now());
        row.setUpdateTime(LocalDateTime.now());
        return row;
    }

    private TransportOrder transportOrder(Integer status) {
        TransportOrder to = new TransportOrder();
        to.setId(TRANSPORT_ORDER_ID);
        to.setOrderId(Long.valueOf(ORDER_ID));
        to.setStatus(status);
        return to;
    }

    private TaskPickupDispatch task(Integer status) {
        TaskPickupDispatch task = new TaskPickupDispatch();
        task.setId(TASK_ID);
        task.setStatus(status);
        task.setSignStatus(null);
        return task;
    }
}
