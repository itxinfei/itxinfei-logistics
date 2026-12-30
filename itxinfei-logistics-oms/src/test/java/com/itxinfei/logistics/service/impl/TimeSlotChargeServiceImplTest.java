package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.entity.CostExpense;
import com.itxinfei.logistics.entity.CostTimeSlotRate;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.mapper.CostTimeSlotRateMapper;
import com.itxinfei.logistics.mapper.OrderMapper;
import com.itxinfei.logistics.service.ICostExpenseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 取件时段费生成单测（卡 A-2 / C24，拍板 t1：核销时生成待审 PENDING 记录）。
 *
 * <p>重点验证：未选时段不收费、费率缺失/非法 fail-open 不阻断、bill_no=TS{订单id} 幂等键、
 * costType=TIME_SLOT、异常被吞（核销主流程不受影响）。</p>
 */
public class TimeSlotChargeServiceImplTest {

    private static final long ORDER_ID = 925001L;

    private OrderMapper orderMapper;
    private CostTimeSlotRateMapper rateMapper;
    private ICostExpenseService costExpenseService;
    private TimeSlotChargeServiceImpl service;

    @BeforeEach
    public void setUp() {
        orderMapper = mock(OrderMapper.class);
        rateMapper = mock(CostTimeSlotRateMapper.class);
        costExpenseService = mock(ICostExpenseService.class);
        service = new TimeSlotChargeServiceImpl();
        ReflectionTestUtils.setField(service, "orderMapper", orderMapper);
        ReflectionTestUtils.setField(service, "costTimeSlotRateMapper", rateMapper);
        ReflectionTestUtils.setField(service, "costExpenseService", costExpenseService);
    }

    private static Order orderWithSlot(String slot) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setPickupTimeSlot(slot);
        order.setPickupVerifyTime(LocalDateTime.of(2026, 12, 30, 10, 30, 0));
        return order;
    }

    private static CostTimeSlotRate rate(BigDecimal value) {
        CostTimeSlotRate rate = new CostTimeSlotRate();
        rate.setSlotCode("08-10");
        rate.setRate(value);
        rate.setEnabled(1);
        return rate;
    }

    @Test
    @DisplayName("orderId 为空 → 直接返回，无任何交互")
    public void charge_nullOrderId_noop() {
        service.chargeOnPickupVerify(null, 7L);
        verify(orderMapper, never()).selectById(anyLong());
    }

    @Test
    @DisplayName("订单未选时段 → 不生成时段费")
    public void charge_noSlot_skipped() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(orderWithSlot(null));
        service.chargeOnPickupVerify(ORDER_ID, 7L);
        verify(costExpenseService, never()).submit(any(), any());
    }

    @Test
    @DisplayName("时段未配置费率 → fail-open 跳过，不抛异常")
    public void charge_rateNotConfigured_skipped() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(orderWithSlot("08-10"));
        when(rateMapper.selectOne(any())).thenReturn(null);
        assertDoesNotThrow(() -> service.chargeOnPickupVerify(ORDER_ID, 7L));
        verify(costExpenseService, never()).submit(any(), any());
    }

    @Test
    @DisplayName("费率 <= 0 → 跳过，不生成 0/负金额票据")
    public void charge_invalidRate_skipped() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(orderWithSlot("08-10"));
        when(rateMapper.selectOne(any())).thenReturn(rate(BigDecimal.ZERO));
        service.chargeOnPickupVerify(ORDER_ID, 7L);
        verify(costExpenseService, never()).submit(any(), any());
    }

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("正常生成：bill_no=TS{订单id}、type=TIME_SLOT、金额与费用时间取自订单核销留痕")
    public void charge_happyPath_buildsBody() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(orderWithSlot("08-10"));
        when(rateMapper.selectOne(any())).thenReturn(rate(new BigDecimal("5.50")));

        service.chargeOnPickupVerify(ORDER_ID, 7L);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(costExpenseService).submit(captor.capture(), org.mockito.ArgumentMatchers.eq(7L));
        Map<String, Object> body = captor.getValue();
        assertEquals("TS" + ORDER_ID, body.get("billNo"));
        assertEquals(CostExpense.TYPE_TIME_SLOT, body.get("costType"));
        assertEquals("5.50", body.get("amount"));
        assertEquals("2026-12-30 10:30:00", body.get("expenseTime"));
    }

    @Test
    @DisplayName("下游 submit 抛异常 → 被吞掉（核销主流程不受影响）")
    public void charge_downstreamFailure_swallowed() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(orderWithSlot("08-10"));
        when(rateMapper.selectOne(any())).thenReturn(rate(new BigDecimal("5.50")));
        when(costExpenseService.submit(any(), any())).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> service.chargeOnPickupVerify(ORDER_ID, 7L));
    }
}
