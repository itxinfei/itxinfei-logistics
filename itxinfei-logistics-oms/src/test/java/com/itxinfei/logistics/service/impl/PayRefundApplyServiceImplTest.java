package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.PayRefundApply;
import com.itxinfei.logistics.entity.PaymentOrder;
import com.itxinfei.logistics.entity.SettlementOrder;
import com.itxinfei.logistics.mapper.PayRefundApplyMapper;
import com.itxinfei.logistics.mapper.SettlementOrderMapper;
import com.itxinfei.logistics.service.IPayService;
import com.itxinfei.logistics.service.IPaymentOrderService;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PAY-03 退款两级审批登记态单测（《137》SPEC-6.2）。
 *
 * <p>纯 Mockito，不启容器、不连库：覆盖发起三项校验（重复在途 / 金额超限 / 冲正缺失）、
 * 两级审批与自审自批拦截、驳回原因必填、终审后登记线下退款（含渠道本地写失败回滚）、
 * CAS 未抢到分支、作废仅限申请人本人。</p>
 *
 * <p>口径提醒：{@code recordOffline} 的用例只验证「不调用支付渠道」，
 * 不证明任何资金动作；登记完成仅代表线下退款已登记。</p>
 */
public class PayRefundApplyServiceImplTest {

    private static final long ORDER_ID = 970001L;
    private static final long APPLY_ID = 970010L;
    private static final String PAY_ID = "PAY202612300001";
    private static final long OPERATOR = 1000L;
    private static final long OTHER = 2000L;

    private PayRefundApplyMapper mapper;
    private IOrderService orderService;
    private IPaymentOrderService paymentOrderService;
    private SettlementOrderMapper settlementOrderMapper;
    private IPayService payService;
    private PayRefundApplyServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, PayRefundApply.class);
    }

    @BeforeEach
    void setUp() {
        mapper = mock(PayRefundApplyMapper.class);
        orderService = mock(IOrderService.class);
        paymentOrderService = mock(IPaymentOrderService.class);
        settlementOrderMapper = mock(SettlementOrderMapper.class);
        payService = mock(IPayService.class);

        service = spy(new PayRefundApplyServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        ReflectionTestUtils.setField(service, "paymentOrderService", paymentOrderService);
        ReflectionTestUtils.setField(service, "settlementOrderMapper", settlementOrderMapper);
        ReflectionTestUtils.setField(service, "payService", payService);
        // 状态机用真实实现：流转合法性本身就是被测对象之一
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());

        // 默认：查无记录、无在途、无已登记、无结算单、CAS 命中
        doReturn(null).when(service).getById(any());
        doReturn(List.of()).when(service).list(any(LambdaQueryWrapper.class));
        when(orderService.getById(ORDER_ID)).thenReturn(new Order());
        when(paymentOrderService.getOne(any(LambdaQueryWrapper.class))).thenReturn(paidOrder());
        when(paymentOrderService.getById(PAY_ID)).thenReturn(paidOrder());
        when(settlementOrderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(mapper.insert(any(PayRefundApply.class))).thenAnswer(inv -> {
            inv.getArgument(0, PayRefundApply.class).setId(APPLY_ID);
            return 1;
        });
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    private PaymentOrder paidOrder() {
        PaymentOrder order = new PaymentOrder();
        order.setId(PAY_ID);
        order.setOrderId(ORDER_ID);
        order.setPayNo("PAYNO-" + PAY_ID);
        order.setPayChannel(PaymentOrder.CHANNEL_MOCK);
        order.setAmount(new BigDecimal("100.00"));
        order.setStatus(PaymentOrder.STATUS_PAID);
        return order;
    }

    private PayRefundApply apply(int status) {
        PayRefundApply entity = new PayRefundApply();
        entity.setId(APPLY_ID);
        entity.setApplyNo("RF202612300001");
        entity.setOrderId(ORDER_ID);
        entity.setPaymentOrderId(PAY_ID);
        entity.setRefundAmount(new BigDecimal("50.00"));
        entity.setStatus(status);
        entity.setCreateBy(OPERATOR);
        return entity;
    }

    private Map<String, Object> submitBody(String amount) {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", ORDER_ID);
        body.put("refundAmount", amount);
        body.put("refundReason", "客户取消下单");
        return body;
    }

    /**
     * 模拟 MP 的 update(entity, wrapper)：把补丁实体的非空字段写回被跟踪实体，
     * 使 CAS 之后的 mustGet 能反映本次更新结果。
     */
    private void applyPatch(PayRefundApply target, PayRefundApply patch) {
        target.setStatus(patch.getStatus());
        target.setFirstReviewer(patch.getFirstReviewer());
        target.setFirstReviewTime(patch.getFirstReviewTime());
        target.setFirstReviewRemark(patch.getFirstReviewRemark());
        target.setFinalReviewer(patch.getFinalReviewer());
        target.setFinalReviewTime(patch.getFinalReviewTime());
        target.setFinalReviewRemark(patch.getFinalReviewRemark());
        target.setRejectReason(patch.getRejectReason());
        target.setVoucherNo(patch.getVoucherNo());
        target.setVoucherUrl(patch.getVoucherUrl());
        target.setActualRefundAmount(patch.getActualRefundAmount());
        target.setReverseAmount(patch.getReverseAmount());
        target.setReverseReason(patch.getReverseReason());
        target.setRefundFinishTime(patch.getRefundFinishTime());
        target.setUpdateBy(patch.getUpdateBy());
        target.setUpdateTime(patch.getUpdateTime());
    }

    // ==================== 发起校验 ====================

    @Test
    @DisplayName("发起成功：落库为待初审，单号 RF+日期 前缀")
    void testSubmitSuccess() {
        PayRefundApply result = service.submit(submitBody("50"), OPERATOR);

        assertNotNull(result.getId());
        assertEquals(PayRefundApply.STATUS_PENDING_FIRST, result.getStatus());
        assertTrue(result.getApplyNo().startsWith("RF"));
        assertEquals(PAY_ID, result.getPaymentOrderId());
        assertEquals(OPERATOR, result.getCreateBy());
        assertEquals(0, new BigDecimal("50").compareTo(result.getRefundAmount()));
        verify(mapper).insert(any(PayRefundApply.class));
    }

    @Test
    @DisplayName("重复在途：同订单已有待初审/待终审时拒绝发起")
    void testSubmitRejectWhenInFlight() {
        doReturn(List.of(apply(PayRefundApply.STATUS_PENDING_FIRST)))
                .when(service).list(any(LambdaQueryWrapper.class));

        XfException e = assertThrows(XfException.class, () -> service.submit(submitBody("10"), OPERATOR));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("在途"));
    }

    @Test
    @DisplayName("金额超限：申请额 > 支付单金额 − 已登记合计 时拒绝")
    void testSubmitRejectWhenAmountExceedsAvailable() {
        // 第一次 list=在途查询（空），第二次 list=已登记合计（80 元），第三次=单号序号（空）
        PayRefundApply recorded = apply(PayRefundApply.STATUS_REFUND_RECORDED);
        recorded.setActualRefundAmount(new BigDecimal("80.00"));
        Mockito.lenient().doReturn(List.of())
                .doReturn(List.of(recorded))
                .doReturn(List.of())
                .when(service).list(any(LambdaQueryWrapper.class));

        XfException e = assertThrows(XfException.class, () -> service.submit(submitBody("30"), OPERATOR));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("可退余额"));
    }

    @Test
    @DisplayName("冲正前置：账单已对账时必须填冲正金额与原因")
    void testSubmitRejectWhenReverseMissing() {
        SettlementOrder bill = new SettlementOrder();
        bill.setOrderId(ORDER_ID);
        bill.setStatus(SettlementOrder.STATUS_RECONCILED);
        when(settlementOrderMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(bill));

        XfException noAmount = assertThrows(XfException.class,
                () -> service.submit(submitBody("10"), OPERATOR));
        assertEquals(400, noAmount.getCode());
        assertTrue(noAmount.getMessage().contains("冲正金额"));

        Map<String, Object> body = submitBody("10");
        body.put("reverseAmount", "10");
        XfException noReason = assertThrows(XfException.class,
                () -> service.submit(body, OPERATOR));
        assertEquals(400, noReason.getCode());
        assertTrue(noReason.getMessage().contains("冲正原因"));
    }

    @Test
    @DisplayName("发起并发撞号：唯一键冲突重试后仍失败给出可读错误")
    void testSubmitDuplicateKeyRejected() {
        when(mapper.insert(any(PayRefundApply.class))).thenThrow(new DuplicateKeyException("uk_tenant_apply_no"));

        XfException e = assertThrows(XfException.class, () -> service.submit(submitBody("10"), OPERATOR));
        assertEquals(409, e.getCode());
    }

    // ==================== 两级审批 ====================

    @Test
    @DisplayName("初审通过转待终审；驳回原因为空直接拒绝")
    void testFirstReviewPassAndRejectValidation() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_PENDING_FIRST);
        doReturn(entity).when(service).getById(APPLY_ID);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenAnswer(inv -> {
            PayRefundApply patch = inv.getArgument(0, PayRefundApply.class);
            applyPatch(entity, patch);
            return 1;
        });

        PayRefundApply passed = service.firstReview(APPLY_ID, true, null, OPERATOR);
        assertEquals(PayRefundApply.STATUS_PENDING_FINAL, passed.getStatus());
        assertEquals(OPERATOR, passed.getFirstReviewer());
        assertNotNull(passed.getFirstReviewTime());

        XfException e = assertThrows(XfException.class,
                () -> service.firstReview(APPLY_ID, false, "  ", OPERATOR));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("驳回原因"));
    }

    @Test
    @DisplayName("禁止自审自批：初审人与终审人不得为同一人")
    void testFinalReviewRejectSelfApproval() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_PENDING_FINAL);
        entity.setFirstReviewer(OPERATOR);
        doReturn(entity).when(service).getById(APPLY_ID);

        XfException self = assertThrows(XfException.class,
                () -> service.finalReview(APPLY_ID, true, null, OPERATOR));
        assertEquals(400, self.getCode());
        assertTrue(self.getMessage().contains("同一人"));

        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenAnswer(inv -> {
            PayRefundApply patch = inv.getArgument(0, PayRefundApply.class);
            applyPatch(entity, patch);
            return 1;
        });
        PayRefundApply passed = service.finalReview(APPLY_ID, true, null, OTHER);
        assertEquals(PayRefundApply.STATUS_APPROVED, passed.getStatus());
        assertEquals(OTHER, passed.getFinalReviewer());
    }

    @Test
    @DisplayName("CAS 未抢到：并发下审批影响行数为 0 时报状态已变更")
    void testReviewCasMissRejected() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_PENDING_FIRST);
        doReturn(entity).when(service).getById(APPLY_ID);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        XfException e = assertThrows(XfException.class,
                () -> service.firstReview(APPLY_ID, true, null, OPERATOR));
        assertEquals(409, e.getCode());
        assertTrue(e.getMessage().contains("状态已变更"));
    }

    // ==================== 登记线下退款 ====================

    @Test
    @DisplayName("终审通过后登记：置已完成并联动本地支付单（不调渠道）")
    void testRecordOfflineAfterApproved() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_APPROVED);
        doReturn(entity).when(service).getById(APPLY_ID);
        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenAnswer(inv -> {
            PayRefundApply patch = inv.getArgument(0, PayRefundApply.class);
            applyPatch(entity, patch);
            return 1;
        });
        when(payService.recordOfflineRefund(any(PaymentOrder.class), any(BigDecimal.class), eq(OPERATOR)))
                .thenReturn(true);

        Map<String, Object> body = new HashMap<>();
        body.put("voucherNo", "BK20261230001");
        body.put("actualRefundAmount", "50");

        PayRefundApply done = service.recordOffline(APPLY_ID, body, OPERATOR);
        assertEquals(PayRefundApply.STATUS_REFUND_RECORDED, done.getStatus());
        assertNotNull(done.getRefundFinishTime());
        assertEquals("BK20261230001", done.getVoucherNo());
        verify(payService).recordOfflineRefund(any(PaymentOrder.class), any(BigDecimal.class), eq(OPERATOR));
    }

    @Test
    @DisplayName("登记失败：本地支付单写入未成功时整体拒绝，不留半更新")
    void testRecordOfflineLocalWriteFailedRejected() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_APPROVED);
        doReturn(entity).when(service).getById(APPLY_ID);
        when(payService.recordOfflineRefund(any(PaymentOrder.class), any(BigDecimal.class), eq(OPERATOR)))
                .thenReturn(false);

        Map<String, Object> body = new HashMap<>();
        body.put("voucherNo", "BK20261230002");
        body.put("actualRefundAmount", "50");

        XfException e = assertThrows(XfException.class,
                () -> service.recordOffline(APPLY_ID, body, OPERATOR));
        assertEquals(409, e.getCode());
        assertTrue(e.getMessage().contains("登记未生效"));
    }

    @Test
    @DisplayName("登记缺凭证号：拒绝且不触碰支付单")
    void testRecordOfflineRequireVoucher() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_APPROVED);
        doReturn(entity).when(service).getById(APPLY_ID);

        Map<String, Object> body = new HashMap<>();
        body.put("actualRefundAmount", "50");

        XfException e = assertThrows(XfException.class,
                () -> service.recordOffline(APPLY_ID, body, OPERATOR));
        assertEquals(400, e.getCode());
        assertTrue(e.getMessage().contains("凭证"));
    }

    // ==================== 作废 ====================

    @Test
    @DisplayName("作废仅限申请人本人，且原因必填")
    void testCancelOnlyByCreator() {
        PayRefundApply entity = apply(PayRefundApply.STATUS_PENDING_FIRST);
        doReturn(entity).when(service).getById(APPLY_ID);

        XfException other = assertThrows(XfException.class,
                () -> service.cancel(APPLY_ID, "填错了", OTHER));
        assertEquals(400, other.getCode());
        assertTrue(other.getMessage().contains("本人"));

        XfException blank = assertThrows(XfException.class,
                () -> service.cancel(APPLY_ID, "  ", OPERATOR));
        assertEquals(400, blank.getCode());
        assertTrue(blank.getMessage().contains("作废原因"));

        when(mapper.update(any(), any(LambdaUpdateWrapper.class))).thenAnswer(inv -> {
            entity.setStatus(PayRefundApply.STATUS_CANCELLED);
            return 1;
        });
        assertEquals(1, service.cancel(APPLY_ID, "重复发起", OPERATOR));
        assertEquals(PayRefundApply.STATUS_CANCELLED, entity.getStatus());
    }
}
