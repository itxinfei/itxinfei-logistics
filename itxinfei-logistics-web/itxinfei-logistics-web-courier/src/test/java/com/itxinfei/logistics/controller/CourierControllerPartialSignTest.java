package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.DeliveredSignDTO;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskSignStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskStatus;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.CourierDispatchEventFeign;
import com.itxinfei.logistics.feign.ExceptionReportFeign;
import com.itxinfei.logistics.feign.MemberFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.ReceiptFeign;
import com.itxinfei.logistics.feign.ReceiptSuspenseFeign;
import com.itxinfei.logistics.feign.SignFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.courier.AppCourierFeign;
import com.itxinfei.logistics.mq.EventPublishGateway;
import com.itxinfei.logistics.util.CourierTaskAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C20 部分签收收口（《87》§SPEC-7 D-1/D-2、§7.1，《133》AC-2）。
 *
 * <p>覆盖：status="2" 白名单与件数必填、plan_quantity 后端权威（App 上报只做差异告警不参与分母）、
 * 无 cargo 兜底基准 1、非法件数/原因缺失 400、全签回归与重复妥投幂等。</p>
 */
public class CourierControllerPartialSignTest {

    private static final String COURIER_ID = "9001";
    private static final long ORDER_ID = 888L;
    private static final long TRAN_ORDER_ID = 7001L;
    private static final long TASK_ID = 501L;

    private TransportOrderFeign transportOrderFeign;
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;
    private OrderFeign orderFeign;
    private DynamicConfigService dynamicConfigService;
    private CourierController controller;

    @BeforeEach
    public void setUp() throws Exception {
        transportOrderFeign = mock(TransportOrderFeign.class);
        pickupDispatchTaskFeign = mock(PickupDispatchTaskFeign.class);
        orderFeign = mock(OrderFeign.class);
        dynamicConfigService = mock(DynamicConfigService.class);
        ObjectMapper jacksonJsonMapper = mock(ObjectMapper.class);
        when(jacksonJsonMapper.writeValueAsString(any())).thenReturn("{}");

        controller = new CourierController(
                mock(AppCourierFeign.class), mock(MemberFeign.class), mock(OrgFeign.class),
                mock(TransportTaskFeign.class), transportOrderFeign, mock(GoodsTypeFeign.class),
                pickupDispatchTaskFeign, orderFeign, mock(CargoFeign.class), mock(AreaFeign.class),
                mock(CourierDispatchEventFeign.class), mock(EventPublishGateway.class),
                mock(ExceptionReportFeign.class), jacksonJsonMapper, mock(CourierTaskAccess.class),
                mock(SignFeign.class), mock(ReceiptFeign.class), mock(ReceiptSuspenseFeign.class));
        Field field = CourierController.class.getDeclaredField("dynamicConfigService");
        field.setAccessible(true);
        field.set(controller, dynamicConfigService);

        TransportOrderDTO tran = new TransportOrderDTO();
        tran.setId(TRAN_ORDER_ID);
        tran.setOrderId(ORDER_ID);
        when(transportOrderFeign.findById(TRAN_ORDER_ID)).thenReturn(tran);

        OrderDTO order = new OrderDTO();
        order.setId(String.valueOf(ORDER_ID));
        order.setStatus(9);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order);

        when(pickupDispatchTaskFeign.findByOrderId(ORDER_ID, PickupDispatchTaskType.DISPATCH.getCode()))
                .thenReturn(ownedTask(PickupDispatchTaskStatus.CONFIRM.getCode()));

        TransportOrderDTO updatedTran = new TransportOrderDTO();
        updatedTran.setId(TRAN_ORDER_ID);
        when(transportOrderFeign.updateById(eq(TRAN_ORDER_ID), any())).thenReturn(updatedTran);
        OrderDTO updatedOrder = new OrderDTO();
        updatedOrder.setId(String.valueOf(ORDER_ID));
        when(orderFeign.updateById(eq(String.valueOf(ORDER_ID)), any())).thenReturn(updatedOrder);
        TaskPickupDispatchDTO updatedTask = new TaskPickupDispatchDTO();
        updatedTask.setId(TASK_ID);
        when(pickupDispatchTaskFeign.updateById(eq(TASK_ID), any())).thenReturn(updatedTask);
    }

    @AfterEach
    public void tearDown() {
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }

    private TaskPickupDispatchDTO ownedTask(Integer status) {
        TaskPickupDispatchDTO task = new TaskPickupDispatchDTO();
        task.setId(TASK_ID);
        task.setOrderId(ORDER_ID);
        task.setCourierId(Long.valueOf(COURIER_ID));
        task.setStatus(status);
        return task;
    }

    private DeliveredSignDTO body(Integer receivedCount, Integer planQuantity, String partialReason) {
        DeliveredSignDTO dto = new DeliveredSignDTO();
        dto.setSignSignature("signature.png");
        dto.setReceivedCount(receivedCount);
        dto.setPlanQuantity(planQuantity);
        dto.setPartialReason(partialReason);
        return dto;
    }

    private int code(Result result) {
        return (Integer) result.get("code");
    }

    private void backendPlan(Integer qty) {
        when(orderFeign.getCargoQuantity(String.valueOf(ORDER_ID))).thenReturn(Result.ok().put("data", qty));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturedReductionBody() {
        ArgumentCaptor<Map> captor = ArgumentCaptor.forClass(Map.class);
        verify(orderFeign).applyPartialReduction(eq(String.valueOf(ORDER_ID)), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("D-2：status=2 按部分签收受理，signStatus=4 且四字段落库")
    public void statusTwo_partialSign_writtenWithFourFields() {
        backendPlan(10);
        when(dynamicConfigService.get("sign.partial.settle-mode", "SUSPEND")).thenReturn("PRORATE");

        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "2", body(5, 20, "客户只要5件"));

        assertEquals(0, code(result));
        ArgumentCaptor<TaskPickupDispatchDTO> captor = ArgumentCaptor.forClass(TaskPickupDispatchDTO.class);
        verify(pickupDispatchTaskFeign).updateById(eq(TASK_ID), captor.capture());
        TaskPickupDispatchDTO written = captor.getValue();
        assertEquals(PickupDispatchTaskSignStatus.PARTIAL_RECEIVED.getCode(), written.getSignStatus());
        assertEquals(10, written.getPlanQuantity());
        assertEquals(5, written.getReceivedCount());
        assertEquals("客户只要5件", written.getPartialReason());
        // 篡改用例：App 上报 planQuantity=20，分母仍取后端 10（比例 5/10，不是 5/20）
        Map<String, Object> reduction = capturedReductionBody();
        assertEquals(10, reduction.get("planQuantity"));
        assertEquals(5, reduction.get("receivedCount"));
    }

    @Test
    @DisplayName("D-1 下调用例：App 申报计划 8 不参与分母，后端基准仍为 10")
    public void appPlanLowered_backendPlanStillUsed() {
        backendPlan(10);
        when(dynamicConfigService.get("sign.partial.settle-mode", "SUSPEND")).thenReturn("PRORATE");

        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "2", body(5, 8, "现场短装"));

        assertEquals(0, code(result));
        assertEquals(10, capturedReductionBody().get("planQuantity"));
    }

    @Test
    @DisplayName("兜底用例：无 cargo 明细按基准 1，实收 1 判全签")
    public void noCargo_fallbackPlanOne_fullSign() {
        backendPlan(null);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "1", body(1, null, null));

        assertEquals(0, code(result));
        ArgumentCaptor<TaskPickupDispatchDTO> captor = ArgumentCaptor.forClass(TaskPickupDispatchDTO.class);
        verify(pickupDispatchTaskFeign).updateById(eq(TASK_ID), captor.capture());
        assertEquals(PickupDispatchTaskSignStatus.RECEIVED.getCode(), captor.getValue().getSignStatus());
        verify(orderFeign, never()).applyPartialReduction(anyString(), any());
    }

    @Test
    @DisplayName("receivedCount=0 拒绝，零写入")
    public void receivedCountZero_rejected() {
        backendPlan(10);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "1", body(0, null, null));
        assertEquals(400, code(result));
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("实收大于后端计划件数拒绝，零写入")
    public void receivedCountGreaterThanPlan_rejected() {
        backendPlan(10);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "2", body(11, null, "多件"));
        assertEquals(400, code(result));
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("status=2 未传实收件数拒绝，零写入")
    public void statusTwoMissingReceivedCount_rejected() {
        backendPlan(10);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "2", body(null, null, null));
        assertEquals(400, code(result));
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("status=2 实收等于计划件数拒绝，应走全签")
    public void statusTwoReceivedEqualsPlan_rejected() {
        backendPlan(10);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "2", body(10, null, "无"));
        assertEquals(400, code(result));
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("少收未填原因拒绝，零写入")
    public void partialMissingReason_rejected() {
        backendPlan(10);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "1", body(5, null, null));
        assertEquals(400, code(result));
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("全签回归：status=1 不传件数按全签，不触发部分核减")
    public void fullSign_noReduction() {
        backendPlan(10);
        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "1", body(null, null, null));
        assertEquals(0, code(result));
        ArgumentCaptor<TaskPickupDispatchDTO> captor = ArgumentCaptor.forClass(TaskPickupDispatchDTO.class);
        verify(pickupDispatchTaskFeign).updateById(eq(TASK_ID), captor.capture());
        assertEquals(PickupDispatchTaskSignStatus.RECEIVED.getCode(), captor.getValue().getSignStatus());
        assertNull(captor.getValue().getReceivedCount());
        verify(orderFeign, never()).applyPartialReduction(anyString(), any());
    }

    @Test
    @DisplayName("重复提交：已妥投任务拒绝，不重复核减")
    public void repeatedSubmit_rejectedWithoutReduction() {
        backendPlan(10);
        when(pickupDispatchTaskFeign.findByOrderId(ORDER_ID, PickupDispatchTaskType.DISPATCH.getCode()))
                .thenReturn(ownedTask(PickupDispatchTaskStatus.COMPLETED.getCode()));

        Result result = controller.delivered(String.valueOf(TRAN_ORDER_ID), "2", body(5, null, "少件"));
        assertEquals(400, code(result));
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
        verify(orderFeign, never()).applyPartialReduction(anyString(), any());
    }
}
