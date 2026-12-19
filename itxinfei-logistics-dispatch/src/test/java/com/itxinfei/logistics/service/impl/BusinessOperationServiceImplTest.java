package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.loadplan.model.LoadCargoItem;
import com.itxinfei.logistics.DTO.OrderClassifyGroupDTO;
import com.itxinfei.logistics.DTO.OrderLineTripsTruckDriverDTO;
import com.itxinfei.logistics.DTO.TripsTruckDriverDTO;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.enums.transportorder.TransportOrderSchedulingStatus;
import com.itxinfei.logistics.feign.LoadPlanFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.transportline.TransportLineFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.service.IScheduleExceptionOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link BusinessOperationServiceImpl} 补偿分支单测（《65》Layer 1 · 台账 ba54624 未覆盖项）。
 *
 * <p>补偿要解决的是「WORK 已派车、OMS 仍显示入库」这类跨服务不一致：</p>
 * <ul>
 *   <li>OMS 回写失败 → 必须取消 WORK 方案并复位运单调度标记，然后才允许转人工；</li>
 *   <li>补偿自身失败不得掩盖原始故障（不再二次抛出）；</li>
 *   <li>Feign fallback 返回 {@code Result.error} 不抛错，所以补偿是否成功必须看 {@code code}，
 *       否则会出现“假补偿成功”。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class BusinessOperationServiceImplTest {

    private static final Long ORG_ID = 42L;
    private static final String ORDER_ID = "1001";
    private static final long PLAN_ID = 9001L;
    private static final long TASK_ID = 8001L;
    private static final long TRANSPORT_ORDER_ID = 77L;

    @Mock
    private LoadPlanFeign loadPlanFeign;
    @Mock
    private TransportOrderFeign transportOrderFeign;
    @Mock
    private OrderFeign orderFeign;
    @Mock
    private TransportTaskFeign transportTaskFeign;
    @Mock
    private TransportLineFeign transportLineFeign;
    @Mock
    private IScheduleExceptionOrderService scheduleExceptionOrderService;

    private BusinessOperationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new BusinessOperationServiceImpl();
        ReflectionTestUtils.setField(service, "loadPlanFeign", loadPlanFeign);
        ReflectionTestUtils.setField(service, "transportOrderFeign", transportOrderFeign);
        ReflectionTestUtils.setField(service, "orderFeign", orderFeign);
        ReflectionTestUtils.setField(service, "transportTaskFeign", transportTaskFeign);
        ReflectionTestUtils.setField(service, "transportLineFeign", transportLineFeign);
        ReflectionTestUtils.setField(service, "scheduleExceptionOrderService", scheduleExceptionOrderService);
    }

    /** 构造一条分配项：含订单 + 分组新单标记 + 司机 */
    private static OrderLineTripsTruckDriverDTO assignment(String... orderIds) {
        TripsTruckDriverDTO truck = new TripsTruckDriverDTO("trip-1", "t-1", 1L);
        OrderClassifyGroupDTO group = new OrderClassifyGroupDTO();
        group.setOrders(orderIds.length == 0 ? List.of(ORDER_ID) : List.of(orderIds));
        OrderLineTripsTruckDriverDTO a =
                new OrderLineTripsTruckDriverDTO(truck, "5", List.of(group));

        LoadCargoItem item = new LoadCargoItem();
        item.setOrderId(orderIds.length > 0 ? orderIds[0] : ORDER_ID);
        a.setCargoItems(List.of(item));
        return a;
    }

    private static Result workConfirmed() {
        return Result.ok(Map.of("data", Map.of("id", PLAN_ID, "taskId", TASK_ID)));
    }

    @Test
    @DisplayName("正常路径：WORK 确认 + OMS 推进 + 任务 enrichment，无补偿无异常单")
    void testHappyPathNoCompensation() {
        when(loadPlanFeign.confirm(any())).thenReturn(workConfirmed());
        when(transportOrderFeign.findByOrderIds(anyList())).thenReturn(Collections.emptyList());
        when(orderFeign.updateById(eq(ORDER_ID), any())).thenReturn(new com.itxinfei.logistics.DTO.OrderDTO());
        // 正常路径必须把「运输任务计划信息回写」mock 成成功：G-5 起该调用返回 null 会抛错转人工，
        // 漏 mock 会让本用例走进补偿分支（见 c18019c7）
        when(transportTaskFeign.updateById(anyLong(), any()))
                .thenReturn(new com.itxinfei.logistics.DTO.TaskTransportDTO());

        assertDoesNotThrow(() -> service.confirmLoadPlans(List.of(assignment()), ORG_ID));

        verify(orderFeign).updateById(eq(ORDER_ID), any());
        verify(loadPlanFeign, never()).cancel(anyLong(), any());
        verify(scheduleExceptionOrderService, never()).registerExceptionOrder(any(), anyLong(), any());
    }

    @Test
    @DisplayName("OMS 回写失败：取消 WORK 方案 + 复位运单调度状态 + 登记异常单")
    void testOmsFailureTriggersCompensation() {
        when(loadPlanFeign.confirm(any())).thenReturn(workConfirmed());
        // 首次查复用任务为空；补偿时返回待复位的运单
        when(transportOrderFeign.findByOrderIds(anyList()))
                .thenReturn(Collections.emptyList())
                .thenReturn(List.of(transportOrder()));
        // OMS 不可用：fallback 吞错返回 null → advanceNewOrders 显式转错
        when(orderFeign.updateById(eq(ORDER_ID), any())).thenReturn(null);
        when(loadPlanFeign.cancel(eq(PLAN_ID), any())).thenReturn(Result.ok());
        when(transportOrderFeign.updateById(eq(TRANSPORT_ORDER_ID), any()))
                .thenReturn(new com.itxinfei.logistics.DTO.TransportOrderDTO());

        assertDoesNotThrow(() -> service.confirmLoadPlans(List.of(assignment()), ORG_ID),
                "补偿完成后不应把异常再抛给调用方");

        verify(loadPlanFeign).cancel(eq(PLAN_ID),
                eq("OMS 订单状态回写失败，自动补偿取消"));

        ArgumentCaptor<com.itxinfei.logistics.DTO.TransportOrderDTO> resetCaptor =
                ArgumentCaptor.forClass(com.itxinfei.logistics.DTO.TransportOrderDTO.class);
        verify(transportOrderFeign).updateById(eq(TRANSPORT_ORDER_ID), resetCaptor.capture());
        assertEquals(TransportOrderSchedulingStatus.TO_BE_SCHEDULED.getCode(),
                resetCaptor.getValue().getSchedulingStatus(), "补偿必须把运单复位为待调度");

        verify(scheduleExceptionOrderService).registerExceptionOrder(eq(ORDER_ID), eq(ORG_ID), any());
    }

    @Test
    @DisplayName("补偿取消返回失败 code（fallback 假成功）：不复位失败即止，仍登记人工")
    void testCancelReturnsErrorStillCompensatesRest() {
        when(loadPlanFeign.confirm(any())).thenReturn(workConfirmed());
        when(transportOrderFeign.findByOrderIds(anyList()))
                .thenReturn(Collections.emptyList())
                .thenReturn(List.of(transportOrder()));
        when(orderFeign.updateById(eq(ORDER_ID), any())).thenReturn(null);
        when(loadPlanFeign.cancel(eq(PLAN_ID), any())).thenReturn(Result.error("work 无响应"));
        when(transportOrderFeign.updateById(eq(TRANSPORT_ORDER_ID), any()))
                .thenReturn(new com.itxinfei.logistics.DTO.TransportOrderDTO());

        assertDoesNotThrow(() -> service.confirmLoadPlans(List.of(assignment()), ORG_ID));

        // 关键：不能因补偿取消失败就跳过后续复位与人工登记
        verify(transportOrderFeign).updateById(eq(TRANSPORT_ORDER_ID), any());
        verify(scheduleExceptionOrderService).registerExceptionOrder(eq(ORDER_ID), eq(ORG_ID), any());
    }

    @Test
    @DisplayName("补偿动作自身抛异常：被吞掉，不掩盖原始故障，后续复位/登记照常")
    void testCancelThrowsStillCompletesCompensation() {
        when(loadPlanFeign.confirm(any())).thenReturn(workConfirmed());
        when(transportOrderFeign.findByOrderIds(anyList()))
                .thenReturn(Collections.emptyList())
                .thenReturn(List.of(transportOrder()));
        when(orderFeign.updateById(eq(ORDER_ID), any())).thenReturn(null);
        when(loadPlanFeign.cancel(eq(PLAN_ID), any())).thenThrow(new RuntimeException("work 超时"));
        when(transportOrderFeign.updateById(eq(TRANSPORT_ORDER_ID), any()))
                .thenReturn(new com.itxinfei.logistics.DTO.TransportOrderDTO());

        assertDoesNotThrow(() -> service.confirmLoadPlans(List.of(assignment()), ORG_ID));

        verify(transportOrderFeign).updateById(eq(TRANSPORT_ORDER_ID), any());
        verify(scheduleExceptionOrderService).registerExceptionOrder(eq(ORDER_ID), eq(ORG_ID), any());
    }

    @Test
    @DisplayName("WORK 确认拿不到 planId/taskId：登记人工，不触碰 OMS")
    void testWorkConfirmWithoutIdsRegistersManual() {
        when(loadPlanFeign.confirm(any())).thenReturn(Result.error("work 无响应"));
        when(transportOrderFeign.findByOrderIds(anyList())).thenReturn(Collections.emptyList());

        assertDoesNotThrow(() -> service.confirmLoadPlans(List.of(assignment()), ORG_ID));

        verify(scheduleExceptionOrderService).registerExceptionOrder(eq(ORDER_ID), eq(ORG_ID), any());
        verify(orderFeign, never()).updateById(any(), any());
        verify(loadPlanFeign, never()).cancel(anyLong(), any());
    }

    @Test
    @DisplayName("分配项缺订单ID：退到分组订单兜底登记，不静默丢弃")
    void testMissingOrderIdFallsBackToGroups() {
        OrderClassifyGroupDTO group = new OrderClassifyGroupDTO();
        group.setOrders(List.of("2002"));
        OrderLineTripsTruckDriverDTO a = new OrderLineTripsTruckDriverDTO(
                new TripsTruckDriverDTO("trip-1", "t-1", 1L), "5", List.of(group));
        LoadCargoItem item = new LoadCargoItem();
        item.setOrderId("   ");
        a.setCargoItems(List.of(item));

        assertDoesNotThrow(() -> service.confirmLoadPlans(List.of(a), ORG_ID));

        verify(scheduleExceptionOrderService).registerExceptionOrder(eq("2002"), eq(ORG_ID), any());
        verify(loadPlanFeign, never()).confirm(any());
    }

    @Test
    @DisplayName("空分配列表：不做任何远程调用")
    void testEmptyAssignmentsNoInteraction() {
        assertDoesNotThrow(() -> service.confirmLoadPlans(Collections.emptyList(), ORG_ID));
        verify(loadPlanFeign, times(0)).confirm(any());
        verify(orderFeign, never()).updateById(any(), any());
    }

    private static com.itxinfei.logistics.DTO.TransportOrderDTO transportOrder() {
        com.itxinfei.logistics.DTO.TransportOrderDTO dto = new com.itxinfei.logistics.DTO.TransportOrderDTO();
        dto.setId(TRANSPORT_ORDER_ID);
        dto.setSchedulingStatus(TransportOrderSchedulingStatus.SCHEDULED.getCode());
        return dto;
    }
}
