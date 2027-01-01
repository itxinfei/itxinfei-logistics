package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.OrderException;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.mapper.OrderExceptionMapper;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ORD-04 异常订单人工干预流转单测。
 *
 * <p>纯 Mockito：mapper / orderService 走 mock，状态机用真实 {@link StateTransitionValidator}，
 * 校验合法流转留痕、非法流转拦截、原因必填、已处理拒绝、订单不存在与可流转列表。</p>
 */
public class OrderExceptionInterveneTest {

    private OrderExceptionMapper mapper;
    private IOrderService orderService;
    private OrderExceptionServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OrderException.class);
    }

    @BeforeEach
    public void setUp() {
        mapper = mock(OrderExceptionMapper.class);
        orderService = mock(IOrderService.class);
        service = new OrderExceptionServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());
    }

    private OrderException exceptionRecord(Integer handleStatus) {
        OrderException e = new OrderException();
        e.setId(2001L);
        e.setOrderId(9001L);
        e.setExceptionType(1);
        e.setDescription("快件滞留网点超过 24 小时");
        e.setHandleStatus(handleStatus);
        return e;
    }

    private Order order(Integer status) {
        Order o = new Order();
        o.setId(9001L);
        o.setStatus(status);
        return o;
    }

    @Test
    @DisplayName("合法流转：待派送8→派送中9 成功，订单状态推进且异常记录留痕")
    void interveneSuccess() {
        when(mapper.selectById(2001L)).thenReturn(exceptionRecord(1));
        when(orderService.getById(9001L)).thenReturn(order(OrderStatus.TO_BE_DISPATCHED.getCode()));
        when(orderService.updateById(any(Order.class))).thenReturn(true);
        when(mapper.updateById(any(OrderException.class))).thenReturn(1);

        OrderException result = service.intervene(2001L, OrderStatus.DISPATCHING.getCode(),
                "客户改约今日派送", 11L, "admin");

        assertNotNull(result);
        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderService).updateById(orderCaptor.capture());
        assertEquals(OrderStatus.DISPATCHING.getCode(), orderCaptor.getValue().getStatus());
        assertEquals(9001L, orderCaptor.getValue().getId());

        ArgumentCaptor<OrderException> exCaptor = ArgumentCaptor.forClass(OrderException.class);
        verify(mapper).updateById(exCaptor.capture());
        OrderException updated = exCaptor.getValue();
        assertEquals(2, updated.getHandleStatus());
        assertEquals(OrderStatus.TO_BE_DISPATCHED.getCode(), updated.getFromStatus());
        assertEquals(OrderStatus.DISPATCHING.getCode(), updated.getToStatus());
        assertEquals("客户改约今日派送", updated.getInterveneReason());
        assertEquals("admin", updated.getInterveneBy());
        assertEquals(11L, updated.getUpdateBy());
        assertNotNull(updated.getInterveneTime());
    }

    @Test
    @DisplayName("非法流转：待派送8→已签收10 被状态机拒绝，不修改订单")
    void illegalTransitionRejected() {
        when(mapper.selectById(2001L)).thenReturn(exceptionRecord(1));
        when(orderService.getById(9001L)).thenReturn(order(OrderStatus.TO_BE_DISPATCHED.getCode()));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                service.intervene(2001L, OrderStatus.RECEIVED.getCode(), "试图直接签收", 11L, "admin"));

        assertTrue(ex.getMessage().contains("不能流转到"));
        assertTrue(ex.getMessage().contains("派送中"));
        verify(orderService, never()).updateById(any(Order.class));
        verify(mapper, never()).updateById(any(OrderException.class));
    }

    @Test
    @DisplayName("干预原因为空被拒绝")
    void blankReasonRejected() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                service.intervene(2001L, OrderStatus.DISPATCHING.getCode(), "   ", 11L, "admin"));
        assertEquals("干预原因不能为空", ex.getMessage());
        verify(orderService, never()).updateById(any(Order.class));
    }

    @Test
    @DisplayName("已处理记录拒绝重复干预")
    void alreadyHandledRejected() {
        when(mapper.selectById(2001L)).thenReturn(exceptionRecord(2));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                service.intervene(2001L, OrderStatus.DISPATCHING.getCode(), "再次流转", 11L, "admin"));
        assertTrue(ex.getMessage().contains("已处理"));
        verify(orderService, never()).updateById(any(Order.class));
    }

    @Test
    @DisplayName("订单不存在时拒绝")
    void orderNotFoundRejected() {
        when(mapper.selectById(2001L)).thenReturn(exceptionRecord(1));
        when(orderService.getById(9001L)).thenReturn(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                service.intervene(2001L, OrderStatus.DISPATCHING.getCode(), "流转", 11L, "admin"));
        assertEquals("订单不存在", ex.getMessage());
        verify(orderService, never()).updateById(any(Order.class));
    }

    @Test
    @DisplayName("可流转列表：待派送8只给派送中9与已取消12，终态已签收10为空")
    void allowedTransitionsList() {
        when(orderService.getById(9001L)).thenReturn(order(OrderStatus.TO_BE_DISPATCHED.getCode()));
        Map<String, Object> data = service.allowedTransitions(9001L);
        assertEquals(9001L, data.get("orderId"));
        assertEquals(OrderStatus.TO_BE_DISPATCHED.getCode(), data.get("currentStatus"));
        assertEquals("待派送", data.get("currentStatusName"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> allowed = (List<Map<String, Object>>) data.get("allowed");
        assertEquals(2, allowed.size());
        assertEquals(OrderStatus.DISPATCHING.getCode(), allowed.get(0).get("code"));
        assertEquals("派送中", allowed.get(0).get("name"));
        assertEquals(OrderStatus.CANCELLED.getCode(), allowed.get(1).get("code"));
        assertEquals("已取消", allowed.get(1).get("name"));

        when(orderService.getById(9001L)).thenReturn(order(OrderStatus.RECEIVED.getCode()));
        Map<String, Object> terminal = service.allowedTransitions(9001L);
        assertEquals("已签收", terminal.get("currentStatusName"));
        assertTrue(((List<?>) terminal.get("allowed")).isEmpty());
    }
}
