package com.itxinfei.logistics.service.impl.loadplan;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.DTO.LoadPlanScanDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.entity.TransportOrder;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import com.itxinfei.logistics.entity.loadplan.WorkLoadScanEvent;
import com.itxinfei.logistics.enums.transportorder.TransportOrderStatus;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.mapper.TransportOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadPlanOrderMapper;
import com.itxinfei.logistics.mapper.loadplan.WorkLoadScanEventMapper;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ASS-04② 装车扫码回写运单装载状态单测（纯 Mockito，不启容器、不连库）。
 *
 * <p>覆盖的不变量：①装车扫码成功 → 运单置已装车（LOADED），走事务提交后回调（单测无事务立即执行）；
 * ②运单已是 LOADED 幂等跳过；③卸车扫码不回写；④运单不存在告警跳过不抛错。
 * 发运 syncDepartureRemoteState 仍兜底回写，两处幂等互不影响。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
class LoadPlanScanLoadedWritebackTest {

    private static final Long PLAN_ID = 14572438294530L;
    private static final Long TO_ID = 501L;

    private WorkLoadPlanMapper planMapper;
    private WorkLoadPlanOrderMapper planOrderMapper;
    private WorkLoadScanEventMapper scanEventMapper;
    private TransportOrderMapper transportOrderMapper;
    private TransportOrderFeign transportOrderFeign;
    private StateTransitionValidator stateTransitionValidator;
    private LoadPlanServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlan.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadPlanOrder.class);
        TableInfoHelper.initTableInfo(assistant, TransportOrder.class);
        TableInfoHelper.initTableInfo(assistant, WorkLoadScanEvent.class);
    }

    @BeforeEach
    void setUp() {
        planMapper = mock(WorkLoadPlanMapper.class);
        planOrderMapper = mock(WorkLoadPlanOrderMapper.class);
        scanEventMapper = mock(WorkLoadScanEventMapper.class);
        transportOrderMapper = mock(TransportOrderMapper.class);
        transportOrderFeign = mock(TransportOrderFeign.class);
        stateTransitionValidator = mock(StateTransitionValidator.class);

        service = new LoadPlanServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", planMapper);
        ReflectionTestUtils.setField(service, "planOrderMapper", planOrderMapper);
        ReflectionTestUtils.setField(service, "scanEventMapper", scanEventMapper);
        ReflectionTestUtils.setField(service, "transportOrderMapper", transportOrderMapper);
        ReflectionTestUtils.setField(service, "transportOrderFeign", transportOrderFeign);
        ReflectionTestUtils.setField(service, "stateTransitionValidator", stateTransitionValidator);
    }

    private WorkLoadPlan plan(int status) {
        WorkLoadPlan plan = new WorkLoadPlan();
        plan.setId(PLAN_ID);
        plan.setPlanNo("PL-SCAN-01");
        plan.setStatus(status);
        plan.setAllowableLoad(new BigDecimal("10000"));
        plan.setAllowableVolume(new BigDecimal("40"));
        return plan;
    }

    private WorkLoadPlanOrder orderRow() {
        WorkLoadPlanOrder row = new WorkLoadPlanOrder();
        row.setId(1L);
        row.setPlanId(PLAN_ID);
        row.setTransportOrderId(TO_ID);
        row.setOrderId(90101L);
        row.setPlannedQuantity(10);
        row.setPlannedWeight(new BigDecimal("100"));
        row.setLoadStatus(WorkLoadPlanOrder.STATUS_PENDING);
        row.setUnloadStatus(WorkLoadPlanOrder.STATUS_PENDING);
        return row;
    }

    private TransportOrder transportOrder(Integer status) {
        TransportOrder to = new TransportOrder();
        to.setId(TO_ID);
        to.setOrderId(90101L);
        to.setStatus(status);
        return to;
    }

    private LoadPlanScanDTO scanDto(int eventType) {
        LoadPlanScanDTO dto = new LoadPlanScanDTO();
        dto.setEventType(eventType);
        dto.setTransportOrderId(TO_ID);
        dto.setScanCode("BC-90101");
        return dto;
    }

    @Test
    @DisplayName("装车扫码成功 → 运单置已装车（LOADED）")
    void loadScanWritesBackTransportOrderLoaded() {
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan(2));
        when(planOrderMapper.selectOne(any())).thenReturn(orderRow());
        when(planOrderMapper.update(isNull(), any())).thenReturn(1);
        when(planMapper.update(isNull(), any())).thenReturn(1);
        when(scanEventMapper.insert(any(WorkLoadScanEvent.class))).thenReturn(1);
        when(stateTransitionValidator.validateLoadPlanTransition(2, 3)).thenReturn(true);
        when(planOrderMapper.selectList(any())).thenReturn(List.of(orderRow()));
        when(transportOrderMapper.selectById(TO_ID)).thenReturn(transportOrder(1));
        TransportOrderDTO ok = new TransportOrderDTO();
        ok.setId(TO_ID);
        ok.setStatus(TransportOrderStatus.LOADED.getCode());
        when(transportOrderFeign.updateById(eq(TO_ID), any(TransportOrderDTO.class))).thenReturn(ok);

        assertTrue(service.scan(PLAN_ID, scanDto(1)));

        ArgumentCaptor<TransportOrderDTO> captor = ArgumentCaptor.forClass(TransportOrderDTO.class);
        verify(transportOrderFeign, times(1)).updateById(eq(TO_ID), captor.capture());
        assertEquals(TransportOrderStatus.LOADED.getCode(), captor.getValue().getStatus());
    }

    @Test
    @DisplayName("运单已是 LOADED → 幂等跳过不重复回写")
    void alreadyLoadedSkipsWriteback() {
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan(3));
        when(planOrderMapper.selectOne(any())).thenReturn(orderRow());
        when(planOrderMapper.update(isNull(), any())).thenReturn(1);
        when(scanEventMapper.insert(any(WorkLoadScanEvent.class))).thenReturn(1);
        when(planOrderMapper.selectList(any())).thenReturn(List.of(orderRow()));
        when(transportOrderMapper.selectById(TO_ID)).thenReturn(transportOrder(2));

        assertTrue(service.scan(PLAN_ID, scanDto(1)));
        verify(transportOrderFeign, never()).updateById(any(), any());
    }

    @Test
    @DisplayName("卸车扫码 → 不回写运单装载状态")
    void unloadScanDoesNotWriteBack() {
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan(4));
        when(planOrderMapper.selectOne(any())).thenReturn(orderRow());
        when(planOrderMapper.update(isNull(), any())).thenReturn(1);
        when(scanEventMapper.insert(any(WorkLoadScanEvent.class))).thenReturn(1);
        when(planOrderMapper.selectList(any())).thenReturn(List.of(orderRow()));
        when(transportOrderMapper.selectById(TO_ID)).thenReturn(transportOrder(2));

        assertTrue(service.scan(PLAN_ID, scanDto(2)));
        verify(transportOrderFeign, never()).updateById(any(), any());
    }

    @Test
    @DisplayName("运单不存在 → 告警跳过，不抛错不阻断扫码结果")
    void missingTransportOrderSkipsWriteback() {
        when(planMapper.selectById(PLAN_ID)).thenReturn(plan(2));
        when(planOrderMapper.selectOne(any())).thenReturn(orderRow());
        when(planOrderMapper.update(isNull(), any())).thenReturn(1);
        when(planMapper.update(isNull(), any())).thenReturn(1);
        when(scanEventMapper.insert(any(WorkLoadScanEvent.class))).thenReturn(1);
        when(stateTransitionValidator.validateLoadPlanTransition(2, 3)).thenReturn(true);
        when(planOrderMapper.selectList(any())).thenReturn(List.of(orderRow()));
        when(transportOrderMapper.selectById(TO_ID)).thenReturn(null);

        assertTrue(service.scan(PLAN_ID, scanDto(1)));
        verify(transportOrderFeign, never()).updateById(any(), any());
    }
}
