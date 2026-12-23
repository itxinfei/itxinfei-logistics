package com.itxinfei.logistics.controller;

import com.itxinfei.logistics.DTO.OrderCargoDto;
import com.itxinfei.logistics.DTO.OrderDTO;
import com.itxinfei.logistics.DTO.PickupDispatchDetailDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.common.config.dynamic.DynamicConfigService;
import com.itxinfei.logistics.common.utils.Result;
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
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P0-4 收寄验视留痕（PI-05）后端硬闸门。
 *
 * <p>验收对照：① 未勾验视直接提交揽收 → 后端拒绝（不是前端拦一下）；② 验视记录可查
 * （谁/何时/内件/实重随订单更新落库）；③ 拒收结论不得继续揽收。禁止事项对照：
 * 不许纯前端勾选、不许默认 inspected=1、不许把身份证号塞附件。</p>
 */
public class CourierControllerInspectGateTest {

    private static final String COURIER_ID = "9001";
    private static final long ORDER_ID = 888L;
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

    private TaskPickupDispatchDTO ownedTask() {
        TaskPickupDispatchDTO task = new TaskPickupDispatchDTO();
        task.setId(TASK_ID);
        task.setOrderId(ORDER_ID);
        task.setCourierId(Long.valueOf(COURIER_ID));
        return task;
    }

    private PickupDispatchDetailDTO body(Integer inspected, Integer inspectResult) {
        PickupDispatchDetailDTO dto = new PickupDispatchDetailDTO();
        dto.setOrderNumber(String.valueOf(ORDER_ID));
        dto.setInspected(inspected);
        dto.setInspectResult(inspectResult);
        dto.setInnerGoods("衣物三件");
        dto.setActualWeight(new BigDecimal("2.35"));
        return dto;
    }

    private int code(Result result) {
        return (Integer) result.get("code");
    }

    /** 只挂到归属校验为止的前置桩，确保闸门在写入之前生效 */
    private void stubBeforeGate() {
        when(pickupDispatchTaskFeign.findById(TASK_ID)).thenReturn(ownedTask());
        // 支付闸门默认关（灰度开关默认 false），不让 PAY-005 干扰本用例
        when(dynamicConfigService.getBoolean("pay.gate.enabled", false)).thenReturn(false);
    }

    /** 放行路径所需的写入桩 */
    private void stubWrites() {
        OrderDTO orderUpdated = new OrderDTO();
        orderUpdated.setId(String.valueOf(ORDER_ID));
        when(orderFeign.updateById(eq(String.valueOf(ORDER_ID)), any(OrderDTO.class))).thenReturn(orderUpdated);

        OrderCargoDto cargo = new OrderCargoDto();
        cargo.setId("cargo-1");
        cargo.setQuantity(1);
        when(cargoFeign.findAll(any(), eq(String.valueOf(ORDER_ID)))).thenReturn(Collections.singletonList(cargo));
        when(cargoFeign.update(anyString(), any(OrderCargoDto.class))).thenReturn(cargo);

        TaskPickupDispatchDTO taskUpdated = new TaskPickupDispatchDTO();
        taskUpdated.setId(TASK_ID);
        when(pickupDispatchTaskFeign.updateById(eq(TASK_ID), any())).thenReturn(taskUpdated);

        when(transportOrderFeign.findByOrderId(ORDER_ID)).thenReturn(null);
        TransportOrderDTO saved = new TransportOrderDTO();
        saved.setId(7001L);
        when(transportOrderFeign.save(any(TransportOrderDTO.class))).thenReturn(saved);
    }

    private void assertNoWrites() {
        verify(orderFeign, never()).updateById(anyString(), any());
        verify(cargoFeign, never()).update(anyString(), any());
        verify(pickupDispatchTaskFeign, never()).updateById(anyLong(), any());
        verify(transportOrderFeign, never()).updateById(anyLong(), any());
        verify(transportOrderFeign, never()).save(any());
    }

    @Test
    @DisplayName("未传 inspected（null）：后端拒绝揽收且零写入")
    public void pickup_inspectedNull_rejectedWithoutWrites() {
        stubBeforeGate();
        Result result = controller.detail(String.valueOf(TASK_ID), body(null, 1));

        assertEquals(400, code(result));
        assertEquals("未完成开箱验视，不得揽收", result.get("msg"));
        assertNoWrites();
    }

    @Test
    @DisplayName("inspected=0（历史未验视）：后端拒绝揽收且零写入")
    public void pickup_inspectedZero_rejectedWithoutWrites() {
        stubBeforeGate();
        Result result = controller.detail(String.valueOf(TASK_ID), body(0, 1));

        assertEquals(400, code(result));
        assertNoWrites();
    }

    @Test
    @DisplayName("已验视但未给结论：后端拒绝并提示选择验视结论")
    public void pickup_inspectedButNoResult_rejected() {
        stubBeforeGate();
        Result result = controller.detail(String.valueOf(TASK_ID), body(1, null));

        assertEquals(400, code(result));
        assertEquals("请选择验视结论", result.get("msg"));
        assertNoWrites();
    }

    @Test
    @DisplayName("验视结论为拒收（2）：拒绝揽收，须走拒收流程")
    public void pickup_inspectRejected_rejectedWithoutWrites() {
        stubBeforeGate();
        Result result = controller.detail(String.valueOf(TASK_ID), body(1, 2));

        assertEquals(400, code(result));
        assertEquals("验视结论为拒收，不得揽收，请走拒收流程", result.get("msg"));
        assertNoWrites();
    }

    @Test
    @DisplayName("验视通过（1）+ 需复核（3）：正常揽收，且订单更新体携带完整验视留痕")
    public void pickup_inspectedPassed_writesInspectTrace() {
        stubBeforeGate();
        stubWrites();

        Result result = controller.detail(String.valueOf(TASK_ID), body(1, 1));

        assertEquals(0, code(result));

        ArgumentCaptor<OrderDTO> captor = ArgumentCaptor.forClass(OrderDTO.class);
        verify(orderFeign).updateById(eq(String.valueOf(ORDER_ID)), captor.capture());
        OrderDTO sent = captor.getValue();
        assertEquals(Integer.valueOf(1), sent.getInspected(), "orders.inspected 必须落 1");
        assertEquals(COURIER_ID, sent.getInspectBy(), "验视人必须是当前登录快递员");
        assertNotNull(sent.getInspectTime(), "验视时间必须落库");
        assertEquals(Integer.valueOf(1), sent.getInspectResult());
        assertEquals("衣物三件", sent.getInnerGoods());
        assertEquals(new BigDecimal("2.35"), sent.getActualWeight());
    }

    @Test
    @DisplayName("需开箱复核（3）也允许继续揽收，结论原样落库")
    public void pickup_inspectedNeedReview_allowedWithResult3() {
        stubBeforeGate();
        stubWrites();

        Result result = controller.detail(String.valueOf(TASK_ID), body(1, 3));

        assertEquals(0, code(result));
        ArgumentCaptor<OrderDTO> captor = ArgumentCaptor.forClass(OrderDTO.class);
        verify(orderFeign).updateById(eq(String.valueOf(ORDER_ID)), captor.capture());
        assertEquals(Integer.valueOf(3), captor.getValue().getInspectResult());
    }

    @Test
    @DisplayName("闸门先于支付闸门：验视未过时不调用订单查询（未付也不会有二次写）")
    public void inspectGateRunsBeforePayGate() {
        stubBeforeGate();
        when(dynamicConfigService.getBoolean("pay.gate.enabled", false)).thenReturn(true);

        Result result = controller.detail(String.valueOf(TASK_ID), body(null, 1));

        assertEquals(400, code(result));
        verify(orderFeign, never()).findById(anyString());
        assertNoWrites();
    }

    @Test
    @DisplayName("验视入参不接收身份证号类字段：DTO 无 idCardNo 属性可写")
    public void bodyHasNoIdCardField() {
        List<String> forbidden = List.of("idCardNo", "idCardNoVerify", "idCardImages");
        for (String name : forbidden) {
            boolean exists = false;
            for (java.lang.reflect.Field f : PickupDispatchDetailDTO.class.getDeclaredFields()) {
                if (f.getName().equals(name)) {
                    exists = true;
                    break;
                }
            }
            // idCardNoVerify 是既有只读回显位（详情下发核验状态），允许存在但不承载证件号原文
            if ("idCardNoVerify".equals(name)) {
                continue;
            }
            org.junit.jupiter.api.Assertions.assertFalse(exists, "验视 DTO 不得引入证件号字段: " + name);
        }
    }
}
