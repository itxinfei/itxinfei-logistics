package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link ReassignHandoverServiceImpl} 单测（《85》批 20 · CAP-02 第 9 步）。
 *
 * <p>重点覆盖「转人工」的安全边界：只要有一单没登记上就不清宽限（否则该单漏跟进）、
 * Feign 降级视为未处理、单任务异常不连坐其他任务。</p>
 *
 * @author itxinfei（心飞为你飞）
 */
@ExtendWith(MockitoExtension.class)
class ReassignHandoverServiceImplTest {

    private static final Long TASK_ID = 9002L;
    private static final Long ORG_ID = 7L;

    @Mock
    private TransportTaskFeign transportTaskFeign;
    @Mock
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    private ReassignHandoverServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ReassignHandoverServiceImpl(transportTaskFeign, scheduleExceptionOrderService);
        lenient().when(transportTaskFeign.reassignHandover(anyLong()))
                .thenReturn(Result.ok().put("data", true));
    }

    private Map<String, Object> row(Long taskId, Long orgId, List<Object> orderIds) {
        Map<String, Object> row = new HashMap<>(8);
        row.put("taskId", taskId);
        row.put("startOrgId", orgId);
        row.put("pauseReason", "司机下班");
        row.put("orderIds", orderIds);
        return row;
    }

    @Test
    @DisplayName("无到期任务：直接返回 0，不登记不清宽限")
    void shouldReturnZeroWhenNoOverdue() {
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(List.of());

        assertEquals(0, service.handoverOverdue(null));
        verify(scheduleExceptionOrderService, never()).registerExceptionOrder(anyString(), anyLong(), anyString());
        verify(transportTaskFeign, never()).reassignHandover(anyLong());
    }

    @Test
    @DisplayName("正常：逐单登记异常单，全部成功后清宽限并计数")
    void shouldRegisterEachOrderThenClearGrace() {
        when(transportTaskFeign.reassignOverdue(eq(200))).thenReturn(
                List.of(row(TASK_ID, ORG_ID, List.of(555L, 556L))));

        int ok = service.handoverOverdue(200);

        assertEquals(1, ok);
        ArgumentCaptor<String> orderCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(scheduleExceptionOrderService, times(2))
                .registerExceptionOrder(orderCaptor.capture(), eq(ORG_ID), reasonCaptor.capture());
        assertEquals(List.of("555", "556"), orderCaptor.getAllValues());
        assertTrue(reasonCaptor.getValue().contains("司机下班"), reasonCaptor.getValue());
        assertTrue(reasonCaptor.getValue().contains("30分钟"), reasonCaptor.getValue());
        verify(transportTaskFeign).reassignHandover(TASK_ID);
    }

    @Test
    @DisplayName("缺起始机构：跳过该任务，保留宽限（下轮重试）")
    void shouldSkipWhenOrgMissing() {
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(
                List.of(row(TASK_ID, null, List.of(555L))));

        assertEquals(0, service.handoverOverdue(null));
        verify(scheduleExceptionOrderService, never()).registerExceptionOrder(anyString(), any(), anyString());
        verify(transportTaskFeign, never()).reassignHandover(anyLong());
    }

    @Test
    @DisplayName("名下无货单：跳过该任务，保留宽限")
    void shouldSkipWhenNoOrders() {
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(
                List.of(row(TASK_ID, ORG_ID, List.of())));

        assertEquals(0, service.handoverOverdue(null));
        verify(transportTaskFeign, never()).reassignHandover(anyLong());
    }

    @Test
    @DisplayName("一单登记失败：不清宽限——避免该货单永远无人跟进")
    void shouldNotClearGraceWhenAnyOrderFailed() {
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(
                List.of(row(TASK_ID, ORG_ID, List.of(555L, 556L))));
        when(scheduleExceptionOrderService.registerExceptionOrder(eq("555"), eq(ORG_ID), anyString()))
                .thenThrow(new IllegalStateException("db down"));

        assertEquals(0, service.handoverOverdue(null));
        // 556 仍要尝试登记；但宽限不能清
        verify(scheduleExceptionOrderService).registerExceptionOrder(eq("556"), eq(ORG_ID), contains("司机下班"));
        verify(transportTaskFeign, never()).reassignHandover(anyLong());
    }

    @Test
    @DisplayName("单任务异常被隔离：另一任务照常转人工")
    void shouldIsolateFailurePerTask() {
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(List.of(
                row(9002L, ORG_ID, List.of(555L)),
                row(9003L, ORG_ID, List.of(556L))));
        when(scheduleExceptionOrderService.registerExceptionOrder(eq("555"), eq(ORG_ID), anyString()))
                .thenThrow(new IllegalStateException("db down"));

        int ok = service.handoverOverdue(null);

        assertEquals(1, ok);
        verify(transportTaskFeign).reassignHandover(9003L);
        verify(transportTaskFeign, never()).reassignHandover(9002L);
    }

    @Test
    @DisplayName("Feign 降级（code=503）：视为未标记，不清宽限计数")
    void shouldTreatFallbackAsNotHandled() {
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(
                List.of(row(TASK_ID, ORG_ID, List.of(555L))));
        when(transportTaskFeign.reassignHandover(TASK_ID))
                .thenReturn(Result.error(503, "itxinfei-logistics-work 不可用"));

        assertEquals(0, service.handoverOverdue(null));
        verify(scheduleExceptionOrderService).registerExceptionOrder(eq("555"), eq(ORG_ID), anyString());
    }

    @Test
    @DisplayName("扫描调用抛异常：本轮不推进，返回 0")
    void shouldSwallowScanError() {
        when(transportTaskFeign.reassignOverdue(any())).thenThrow(new RuntimeException("timeout"));

        assertEquals(0, service.handoverOverdue(null));
        verify(transportTaskFeign, never()).reassignHandover(anyLong());
    }

    @Test
    @DisplayName("taskId 缺失或非法：跳过该行，不影响其他任务")
    void shouldSkipMalformedRow() {
        Map<String, Object> bad = new HashMap<>();
        bad.put("startOrgId", ORG_ID);
        bad.put("orderIds", List.of(555L));
        when(transportTaskFeign.reassignOverdue(any())).thenReturn(List.of(bad));

        assertEquals(0, service.handoverOverdue(null));
        verify(scheduleExceptionOrderService, never()).registerExceptionOrder(anyString(), anyLong(), anyString());
    }
}
