package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.OmsCustomerCreditAccount;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.enums.OrderPaymentStatus;
import com.itxinfei.logistics.enums.OrderStatus;
import com.itxinfei.logistics.mapper.OmsCustomerCreditAccountMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * C1 支付闸门单元测试（3PL 口径，D1=C，不含 COD）
 *
 * <p>覆盖：预付未支付拒绝、已支付放行、签约未超授信放行、超授信拒绝、超账期拒绝、
 * 开关关闭回退，以及默认授信 5 万 / 账期 30 天的兜底口径。</p>
 */
public class OrderPaymentGateServiceImplTest {

    private OrderPaymentGateServiceImpl gateService;
    private OmsCustomerCreditAccountMapper creditAccountMapper;

    @BeforeEach
    public void setUp() {
        gateService = new OrderPaymentGateServiceImpl();
        creditAccountMapper = mock(OmsCustomerCreditAccountMapper.class);
        ReflectionTestUtils.setField(gateService, "enabled", true);
        ReflectionTestUtils.setField(gateService, "defaultCreditLimit", new BigDecimal("50000"));
        ReflectionTestUtils.setField(gateService, "defaultCreditTerm", 30);
        ReflectionTestUtils.setField(gateService, "creditAccountMapper", creditAccountMapper);
    }

    /** 散客预付订单构造（memberId 为空） */
    private Order prepaidOrder(Integer paymentStatus) {
        Order order = new Order();
        order.setId(1001L);
        order.setMemberId(null);
        order.setAmount(new BigDecimal("120.00"));
        order.setPaymentStatus(paymentStatus);
        return order;
    }

    /** 签约客户订单构造（memberId 非空） */
    private Order postpaidOrder(Integer paymentStatus) {
        Order order = new Order();
        order.setId(2002L);
        order.setMemberId(9001L);
        order.setAmount(new BigDecimal("1000.00"));
        order.setPaymentStatus(paymentStatus);
        return order;
    }

    /** 月结信用账户构造 */
    private OmsCustomerCreditAccount postpaidAccount(BigDecimal limit, BigDecimal used,
                                                     Integer term, LocalDate periodStart) {
        OmsCustomerCreditAccount account = new OmsCustomerCreditAccount();
        account.setMemberId(9001L);
        account.setSettleType(OmsCustomerCreditAccount.SETTLE_TYPE_POSTPAID);
        account.setStatus(OmsCustomerCreditAccount.STATUS_ENABLED);
        account.setCreditLimit(limit);
        account.setCreditUsed(used);
        account.setCreditTerm(term);
        account.setPeriodStart(periodStart);
        return account;
    }

    @Test
    public void prepaidUnpaidShouldBeRejected() {
        when(creditAccountMapper.selectOne(any())).thenReturn(null);

        XfException ex = assertThrows(XfException.class, () ->
                gateService.assertTransitionAllowed(prepaidOrder(OrderPaymentStatus.UNPAID.getStatus()),
                        OrderStatus.PICKED_UP.getCode()));

        assertTrue(ex.getMessage().contains("预付"), "拦截原因应说明是预付/散客订单: " + ex.getMessage());
    }

    @Test
    public void prepaidRefundedShouldBeRejected() {
        when(creditAccountMapper.selectOne(any())).thenReturn(null);

        assertThrows(XfException.class, () ->
                gateService.assertTransitionAllowed(prepaidOrder(OrderPaymentStatus.REFUNDED.getStatus()),
                        OrderStatus.RECEIVED.getCode()));
    }

    @Test
    public void prepaidPaidShouldPass() {
        assertDoesNotThrow(() ->
                gateService.assertTransitionAllowed(prepaidOrder(OrderPaymentStatus.PAID.getStatus()),
                        OrderStatus.PICKED_UP.getCode()));
        verify(creditAccountMapper, never()).selectOne(any());
    }

    @Test
    public void postpaidWithinCreditShouldPass() {
        // 已用 1 万 + 本单 1000 ≤ 5 万，账期起 2026-12-01 + 30 天未过期
        when(creditAccountMapper.selectOne(any())).thenReturn(postpaidAccount(
                new BigDecimal("50000"), new BigDecimal("10000"), 30, LocalDate.now().minusDays(5)));

        assertDoesNotThrow(() ->
                gateService.assertTransitionAllowed(postpaidOrder(OrderPaymentStatus.UNPAID.getStatus()),
                        OrderStatus.FOR_LOADING.getCode()));
    }

    @Test
    public void postpaidOverCreditLimitShouldBeRejected() {
        // 已用 4.95 万 + 本单 1000 = 5.05 万 > 5 万
        when(creditAccountMapper.selectOne(any())).thenReturn(postpaidAccount(
                new BigDecimal("50000"), new BigDecimal("49500"), 30, LocalDate.now().minusDays(1)));

        XfException ex = assertThrows(XfException.class, () ->
                gateService.assertTransitionAllowed(postpaidOrder(OrderPaymentStatus.UNPAID.getStatus()),
                        OrderStatus.DISPATCHING.getCode()));

        assertTrue(ex.getMessage().contains("授信不足"), "拦截原因应为授信不足: " + ex.getMessage());
    }

    @Test
    public void postpaidOverdueShouldBeRejected() {
        // 账期起 2026-01-01 + 30 天，已超账期（用固定过去日期避免依赖当天）
        when(creditAccountMapper.selectOne(any())).thenReturn(postpaidAccount(
                new BigDecimal("50000"), BigDecimal.ZERO, 30, LocalDate.of(2026, 1, 1)));

        XfException ex = assertThrows(XfException.class, () ->
                gateService.assertTransitionAllowed(postpaidOrder(OrderPaymentStatus.UNPAID.getStatus()),
                        OrderStatus.RECEIVED.getCode()));

        assertTrue(ex.getMessage().contains("超账期"), "拦截原因应为超账期: " + ex.getMessage());
    }

    @Test
    public void gateDisabledShouldFallBackToOriginalBehavior() {
        ReflectionTestUtils.setField(gateService, "enabled", false);

        // 关闭时：预付未支付也放行，且完全不查信用账户（保持原行为，零副作用）
        assertDoesNotThrow(() ->
                gateService.assertTransitionAllowed(prepaidOrder(OrderPaymentStatus.UNPAID.getStatus()),
                        OrderStatus.RECEIVED.getCode()));
        verify(creditAccountMapper, never()).selectOne(any());
    }

    @Test
    public void postpaidMissingCreditFieldsShouldUseDefaults() {
        // credit_limit / credit_term 为空 → 兜底 5 万 / 30 天；periodStart 为空 → 不做账期拦截
        when(creditAccountMapper.selectOne(any())).thenReturn(postpaidAccount(null, null, null, null));

        // 49999.99 ≤ 50000 放行
        Order pass = postpaidOrder(OrderPaymentStatus.UNPAID.getStatus());
        pass.setAmount(new BigDecimal("49999.99"));
        assertDoesNotThrow(() ->
                gateService.assertTransitionAllowed(pass, OrderStatus.TO_BE_DISPATCHED.getCode()));

        // 50000.01 > 50000 拒绝
        Order reject = postpaidOrder(OrderPaymentStatus.UNPAID.getStatus());
        reject.setAmount(new BigDecimal("50000.01"));
        XfException ex = assertThrows(XfException.class, () ->
                gateService.assertTransitionAllowed(reject, OrderStatus.TO_BE_DISPATCHED.getCode()));
        assertTrue(ex.getMessage().contains("50000"), "应按兜底额度 5 万判定: " + ex.getMessage());
    }

    @Test
    public void cancelShouldNotBeGated() {
        // 取消(12) 不在闸门保护集合内：预付未支付也必须允许取消
        assertDoesNotThrow(() ->
                gateService.assertTransitionAllowed(prepaidOrder(OrderPaymentStatus.UNPAID.getStatus()),
                        OrderStatus.CANCELLED.getCode()));
        verify(creditAccountMapper, never()).selectOne(any());
    }
}
