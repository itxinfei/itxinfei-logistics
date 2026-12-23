package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.DeliveredSignDTO;
import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.PickupDispatchDetailDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.utils.Result;
import com.itxinfei.logistics.enums.pickuptask.PickupDispatchTaskType;
import com.itxinfei.logistics.feign.AreaFeign;
import com.itxinfei.logistics.feign.CargoFeign;
import com.itxinfei.logistics.feign.ExceptionReportFeign;
import com.itxinfei.logistics.feign.MemberFeign;
import com.itxinfei.logistics.feign.OrderFeign;
import com.itxinfei.logistics.feign.OrgFeign;
import com.itxinfei.logistics.feign.PickupDispatchTaskFeign;
import com.itxinfei.logistics.feign.TransportOrderFeign;
import com.itxinfei.logistics.feign.TransportTaskFeign;
import com.itxinfei.logistics.feign.common.GoodsTypeFeign;
import com.itxinfei.logistics.feign.courier.AppCourierFeign;
import com.itxinfei.logistics.mq.EventPublishGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PAY-005 未支付禁止取件与签收（灰度开关 pay.gate.enabled 默认 false）。
 *
 * <p>业务口径 D1=C：散客预付、签约月结+授信、无 COD。覆盖：开闸时预付未付的揽收 / 签收 / 入自提点
 * 均返回业务错误码（402，非 500）且零写入；已付与月结订单正常放行；关闸时保持改造前行为；
 * 拒收不拦（允许异常件退回）。</p>
 */
public class CourierControllerPayGateTest {

    private static final String COURIER_ID = "9001";
    private static final long ORDER_ID = 888L;
    private static final long TRAN_ORDER_ID = 7001L;
    private static final long TASK_ID = 501L;

    private AppCourierFeign appCourierFeign;
    private MemberFeign memberFeign;
    private OrgFeign orgFeign;
    private TransportTaskFeign transportTaskFeign;
    private TransportOrderFeign transportOrderFeign;
    private GoodsTypeFeign goodsTypeFeign;
    private PickupDispatchTaskFeign pickupDispatchTaskFeign;
    private OrderFeign orderFeign;
    private CargoFeign cargoFeign;
    private AreaFeign areaFeign;
    private EventPublishGateway eventPublishGateway;
    private ExceptionReportFeign exceptionReportFeign;
    private ObjectMapper jacksonJsonMapper;
    private DynamicConfigService dynamicConfigService;
    private com.itxinfei.logistics.util.CourierTaskAccess courierTaskAccess;
    private CourierController controller;

    @BeforeEach
    public void setUp() throws Exception {
        appCourierFeign = mock(AppCourierFeign.class);
        memberFeign = mock(MemberFeign.class);
        orgFeign = mock(OrgFeign.class);
        transportTaskFeign = mock(TransportTaskFeign.class);
        transportOrderFeign = mock(TransportOrderFeign.class);
        goodsTypeFeign = mock(GoodsTypeFeign.class);
        pickupDispatchTaskFeign = mock(PickupDispatchTaskFeign.class);
        orderFeign = mock(OrderFeign.class);
        cargoFeign = mock(CargoFeign.class);
        areaFeign = mock(AreaFeign.class);
        eventPublishGateway = mock(EventPublishGateway.class);
        exceptionReportFeign = mock(ExceptionReportFeign.class);
        jacksonJsonMapper = mock(ObjectMapper.class);
        dynamicConfigService = mock(DynamicConfigService.class);
        courierTaskAccess = mock(com.itxinfei.logistics.util.CourierTaskAccess.class);
        when(jacksonJsonMapper.writeValueAsString(any())).thenReturn("{}");

        controller = new CourierController(appCourierFeign, memberFeign, orgFeign, transportTaskFeign,
                transportOrderFeign, goodsTypeFeign, pickupDispatchTaskFeign, orderFeign, cargoFeign, areaFeign,
                mock(com.itxinfei.logistics.feign.CourierDispatchEventFeign.class), eventPublishGateway,
                exceptionReportFeign, jacksonJsonMapper, courierTaskAccess,
                mock(com.itxinfei.logistics.feign.SignFeign.class),
                mock(com.itxinfei.logistics.feign.ReceiptFeign.class),
                mock(com.itxinfei.logistics.feign.ReceiptSuspenseFeign.class));
        Field field = CourierController.class.getDeclaredField("dynamicConfigService");
        field.setAccessible(true);
        field.set(controller, dynamicConfigService);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("userid", COURIER_ID);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    public void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void gate(boolean enabled) {
        when(dynamicConfigService.getBoolean("pay.gate.enabled", false)).thenReturn(enabled);
    }

    private OrderDTO order(Integer paymentMethod, Integer paymentStatus) {
        OrderDTO dto = new OrderDTO();
        dto.setId(String.valueOf(ORDER_ID));
        dto.setPaymentMethod(paymentMethod);
        dto.setPaymentStatus(paymentStatus);
        dto.setStatus(9); // 派送中，避免签收前置流转额外写订单
        return dto;
    }

    private TransportOrderDTO tranOrder() {
        TransportOrderDTO dto = new TransportOrderDTO();
        dto.setId(TRAN_ORDER_ID);
        dto.setOrderId(ORDER_ID);
        return dto;
    }

    private TaskPickupDispatchDTO ownedTask() {
        TaskPickupDispatchDTO task = new TaskPickupDispatchDTO();
        task.setId(TASK_ID);
        task.setOrderId(ORDER_ID);
        task.setCourierId(Long.valueOf(COURIER_ID));
        return task;
    }

    private int code(Result result) {
        return (Integer) result.get("code");
    }

    private void stubDeliveredWrites() {
        TransportOrderDTO updated = new TransportOrderDTO();
        updated.setId(TRAN_ORDER_ID);
        when(transportOrderFeign.updateById(eq(TRAN_ORDER_ID), any())).thenReturn(updated);
        OrderDTO orderUpdated = new OrderDTO();
        orderUpdated.setId(String.valueOf(ORDER_ID));
        when(orderFeign.updateById(eq(String.valueOf(ORDER_ID)), any())).thenReturn(orderUpdated);
        TaskPickupDispatchDTO taskUpdated = new TaskPickupDispatchDTO();
        taskUpdated.setId(TASK_ID);
        when(pickupDispatchTaskFeign.updateById(eq(TASK_ID), any())).thenReturn(taskUpdated);
    }

    private Result callDelivered(String status, DeliveredSignDTO body) {
        when(transportOrderFeign.findById(TRAN_ORDER_ID)).thenReturn(tranOrder());
        when(pickupDispatchTaskFeign.findByOrderId(ORDER_ID, PickupDispatchTaskType.DISPATCH.getCode()))
                .thenReturn(ownedTask());
        stubDeliveredWrites();
        return controller.delivered(String.valueOf(TRAN_ORDER_ID), status, body);
    }

    @Test
    @DisplayName("开闸：预付未付订单揽收（取件）返回 402 业务错误码且零写入")
    public void pickup_unpaidPrepaid_rejectedWithoutWrites() {
        gate(true);
        OrderDTO unpaid = order(1, 1);
        when(pickupDispatchTaskFeign.findById(TASK_ID)).thenReturn(ownedTask());
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(unpaid);

        // C4 Step 2.3 绑定校验：body.orderNumber 必须与 path id 对应任务的订单一致
        // P0-4 前置：验视闸门排在最前，本类只测支付，需先满足验视条件才能走到 PAY-005
        PickupDispatchDetailDTO body = new PickupDispatchDetailDTO();
        body.setOrderNumber(String.valueOf(ORDER_ID));
        body.setInspected(1);
        body.setInspectResult(1);
        Result result = controller.detail(String.valueOf(TASK_ID), body);

        assertEquals(402, code(result));
        assertNotEquals(500, code(result));
        assertTrue(String.valueOf(result.get("msg")).contains("未支付"), "提示应说明未支付: " + result.get("msg"));
        verify(orderFeign, never()).updateById(anyString(), any());
        verify(cargoFeign, never()).update(anyString(), any());
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
        verify(transportOrderFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("开闸：预付未付订单签收返回 402，且运单/订单/任务三连写一次都没发生")
    public void sign_unpaidPrepaid_rejectedWithoutWrites() {
        gate(true);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order(1, 1));
        DeliveredSignDTO body = new DeliveredSignDTO();
        body.setSignSignature("signature.png");

        Result result = callDelivered("1", body);

        assertEquals(402, code(result));
        verify(transportOrderFeign, never()).updateById(anyLong(), any());
        verify(orderFeign, never()).updateById(anyString(), any());
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }

    @Test
    @DisplayName("开闸：预付已付订单签收正常放行")
    public void sign_prepaidPaid_allowed() {
        gate(true);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order(1, 2));
        DeliveredSignDTO body = new DeliveredSignDTO();
        body.setSignSignature("signature.png");

        Result result = callDelivered("1", body);

        assertEquals(0, code(result));
        verify(pickupDispatchTaskFeign).updateById(eq(TASK_ID), any());
    }

    @Test
    @DisplayName("开闸：签约月结（付款方式 2）未付订单签收放行，不依赖在线支付")
    public void sign_postpaidUnpaid_allowed() {
        gate(true);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order(2, 1));
        DeliveredSignDTO body = new DeliveredSignDTO();
        body.setSignSignature("signature.png");

        Result result = callDelivered("1", body);

        assertEquals(0, code(result));
    }

    @Test
    @DisplayName("关闸（默认 false）：预付未付订单签收保持改造前行为，正常完成")
    public void sign_gateOff_legacyBehaviorAllowed() {
        gate(false);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order(1, 1));
        DeliveredSignDTO body = new DeliveredSignDTO();
        body.setSignSignature("signature.png");

        Result result = callDelivered("1", body);

        assertEquals(0, code(result));
        verify(pickupDispatchTaskFeign).updateById(eq(TASK_ID), any());
    }

    @Test
    @DisplayName("开闸：拒收不拦，预付未付订单仍可拒收退回")
    public void reject_unpaidPrepaid_allowed() {
        gate(true);
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(order(1, 1));
        DeliveredSignDTO body = new DeliveredSignDTO();
        body.setSignRemark("客户拒收");

        Result result = callDelivered("0", body);

        assertEquals(0, code(result));
        verify(transportOrderFeign).updateById(eq(TRAN_ORDER_ID), any());
    }

    @Test
    @DisplayName("开闸：预付未付订单入自提点返回 402，oms 标记与任务完成均未写入")
    public void pickupArrive_unpaidPrepaid_rejectedWithoutWrites() {
        gate(true);
        OrderDTO unpaid = order(1, 1);
        unpaid.setDeliveryMode(2);
        unpaid.setPickupOrgId("55");
        when(transportOrderFeign.findById(TRAN_ORDER_ID)).thenReturn(tranOrder());
        when(orderFeign.findById(String.valueOf(ORDER_ID))).thenReturn(unpaid);
        when(pickupDispatchTaskFeign.findByOrderId(ORDER_ID, PickupDispatchTaskType.DISPATCH.getCode()))
                .thenReturn(ownedTask());

        Result result = controller.pickupArrive(String.valueOf(TRAN_ORDER_ID), "55");

        assertEquals(402, code(result));
        verify(orderFeign, never()).markPickupArrive(anyString(), any());
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
    }
}
