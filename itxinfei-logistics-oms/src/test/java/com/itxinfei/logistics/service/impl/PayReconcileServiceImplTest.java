package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.itxinfei.logistics.common.exception.XfException;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.PayReconcileBatch;
import com.itxinfei.logistics.entity.PayReconcileDetail;
import com.itxinfei.logistics.entity.PaymentOrder;
import com.itxinfei.logistics.mapper.PayReconcileBatchMapper;
import com.itxinfei.logistics.mapper.PayReconcileDetailMapper;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IPaymentOrderService;
import com.itxinfei.logistics.state.StateTransitionValidator;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PAY-04 渠道对账导入与差异比对单测（《138》SPEC）。
 *
 * <p>纯 Mockito，不启容器、不连库：覆盖两级匹配（渠道交易号优先、其次我方支付单号）、
 * 三种差异态（金额不符 / 渠道有我方无 / 我方有渠道无）、坏行部分成功、参数校验、
 * 批次确认核对的状态机与 CAS 分支。</p>
 *
 * <p>口径提醒：用例只验证「比对与留痕」，不证明任何资金动作；
 * 登记态不代表资金已到账或已原路退回（D-65 + Q-X46）。</p>
 */
public class PayReconcileServiceImplTest {

    private static final long BATCH_ID = 980001L;
    private static final long ORDER_ID = 980011L;
    private static final String PAY_ID = "PAY202612300099";
    private static final long OPERATOR = 1000L;

    private PayReconcileBatchMapper batchMapper;
    private PayReconcileDetailMapper detailMapper;
    private IPaymentOrderService paymentOrderService;
    private IOrderService orderService;
    private PayReconcileServiceImpl service;

    @BeforeAll
    static void initTableMeta() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, PayReconcileBatch.class);
        TableInfoHelper.initTableInfo(assistant, PayReconcileDetail.class);
        // 候选查询与订单号批量查询会构建 LambdaQueryWrapper，缺 TableInfo 直接抛 MybatisPlusException
        TableInfoHelper.initTableInfo(assistant, PaymentOrder.class);
        TableInfoHelper.initTableInfo(assistant, Order.class);
    }

    @BeforeEach
    void setUp() {
        batchMapper = mock(PayReconcileBatchMapper.class);
        detailMapper = mock(PayReconcileDetailMapper.class);
        paymentOrderService = mock(IPaymentOrderService.class);
        orderService = mock(IOrderService.class);

        service = spy(new PayReconcileServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", batchMapper);
        ReflectionTestUtils.setField(service, "detailMapper", detailMapper);
        ReflectionTestUtils.setField(service, "paymentOrderService", paymentOrderService);
        ReflectionTestUtils.setField(service, "orderService", orderService);
        // 状态机用真实实现：流转合法性本身就是被测对象之一
        ReflectionTestUtils.setField(service, "stateTransitionValidator", new StateTransitionValidator());

        doReturn(null).when(service).getById(any());
        doReturn(List.of()).when(service).list(any(LambdaQueryWrapper.class));
        when(paymentOrderService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(orderService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of());
        when(batchMapper.insert(any(PayReconcileBatch.class))).thenAnswer(inv -> {
            inv.getArgument(0, PayReconcileBatch.class).setId(BATCH_ID);
            return 1;
        });
        when(detailMapper.insert(any(PayReconcileDetail.class))).thenAnswer(inv -> {
            inv.getArgument(0, PayReconcileDetail.class).setId(System.nanoTime());
            return 1;
        });
        when(batchMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(1);
    }

    // ==================== 构造工具 ====================

    private PaymentOrder paidOrder(String tradeNo, String payNo, BigDecimal amount, String channel) {
        PaymentOrder order = new PaymentOrder();
        order.setId(PAY_ID);
        order.setOrderId(ORDER_ID);
        order.setPayNo(payNo);
        order.setChannelTradeNo(tradeNo);
        order.setAmount(amount);
        order.setPayChannel(channel);
        order.setStatus(PaymentOrder.STATUS_PAID);
        order.setPayTime(LocalDateTime.of(2026, 12, 30, 10, 0, 0));
        return order;
    }

    private Map<String, Object> importBody(List<Map<String, Object>> rows) {
        Map<String, Object> body = new HashMap<>();
        body.put("rows", rows);
        body.put("reconcileDate", "2026-12-30");
        body.put("channel", "wechat");
        body.put("fileName", "wechat-20261230.xlsx");
        return body;
    }

    private Map<String, Object> row(String tradeNo, String payNo, String amount) {
        Map<String, Object> item = new HashMap<>();
        item.put("channelTradeNo", tradeNo);
        item.put("payNo", payNo);
        item.put("amount", amount);
        return item;
    }

    // ==================== 匹配规则 ====================

    @Test
    @DisplayName("按渠道交易号命中且金额一致 → 已匹配，并冗余订单号")
    void testImportMatchedByTradeNo() {
        when(paymentOrderService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(paidOrder("T1001", "P1001", new BigDecimal("100.00"), "WECHAT")));
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setOrderNo("XF202612300001");
        when(orderService.list(any(LambdaQueryWrapper.class))).thenReturn(List.of(order));

        Map<String, Object> result = service.importRows(
                importBody(List.of(row("T1001", null, "100"))), OPERATOR);

        assertEquals(1, result.get("matchedCount"));
        assertEquals(0, result.get("diffCount"));
        assertTrue(String.valueOf(result.get("batchNo")).startsWith("RC"));

        ArgumentCaptor<PayReconcileDetail> captor = ArgumentCaptor.forClass(PayReconcileDetail.class);
        verify(detailMapper).insert(captor.capture());
        PayReconcileDetail detail = captor.getValue();
        assertEquals(PayReconcileDetail.MATCH_MATCHED, detail.getMatchStatus());
        assertEquals("XF202612300001", detail.getOrderNo());
        assertEquals(PAY_ID, detail.getOurPayOrderId());
    }

    @Test
    @DisplayName("交易号未命中时回落到我方支付单号匹配")
    void testImportMatchedByPayNo() {
        when(paymentOrderService.list(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(paidOrder("T2002", "P2002", new BigDecimal("88.00"), "wechat")));

        Map<String, Object> result = service.importRows(
                importBody(List.of(row(null, "P2002", "88"))), OPERATOR);

        assertEquals(1, result.get("matchedCount"));
        assertEquals(0, result.get("diffCount"));
    }

    @Test
    @DisplayName("三类差异一次算清：金额不符 / 渠道有我方无 / 我方有渠道无")
    void testImportThreeDiffTypes() {
        List<PaymentOrder> candidates = new ArrayList<>();
        // 金额不符：账单 100，我方 90
        candidates.add(paidOrder("T3001", "P3001", new BigDecimal("90.00"), "wechat"));
        // 我方有渠道无：渠道侧没有 T3003 这笔
        candidates.add(paidOrder("T3003", "P3003", new BigDecimal("60.00"), "wechat"));
        // 其他渠道的支付单不该算进本批「我方有」
        candidates.add(paidOrder("T3004", "P3004", new BigDecimal("70.00"), "alipay"));
        when(paymentOrderService.list(any(LambdaQueryWrapper.class))).thenReturn(candidates);

        List<Map<String, Object>> rows = List.of(
                row("T3001", null, "100"),
                row("T3002", null, "50"));
        Map<String, Object> result = service.importRows(importBody(rows), OPERATOR);

        assertEquals(0, result.get("matchedCount"));
        assertEquals(3, result.get("diffCount"));

        ArgumentCaptor<PayReconcileDetail> captor = ArgumentCaptor.forClass(PayReconcileDetail.class);
        verify(detailMapper, org.mockito.Mockito.times(3)).insert(captor.capture());
        List<Integer> statuses = captor.getAllValues().stream()
                .map(PayReconcileDetail::getMatchStatus).sorted().toList();
        assertEquals(List.of(
                PayReconcileDetail.MATCH_OURS_ONLY,
                PayReconcileDetail.MATCH_CHANNEL_ONLY,
                PayReconcileDetail.MATCH_AMOUNT_MISMATCH), statuses);
    }

    @Test
    @DisplayName("空行跳过、坏行收集：合法行照常入库，不整批回滚")
    void testImportPartialSuccess() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(new HashMap<>());
        rows.add(row("T4001", null, "abc"));
        rows.add(row("T4002", null, "30"));

        Map<String, Object> result = service.importRows(importBody(rows), OPERATOR);

        assertEquals(3, result.get("total"));
        assertEquals(1, result.get("failCount"));
        assertEquals(0, result.get("matchedCount"));
        assertEquals(1, result.get("diffCount"));
        assertEquals(1, ((List<?>) result.get("failRows")).size());
        // 合法行 1 条（T4002），空行不进明细、坏行不入库
        ArgumentCaptor<PayReconcileDetail> captor = ArgumentCaptor.forClass(PayReconcileDetail.class);
        verify(detailMapper).insert(captor.capture());
        assertEquals("T4002", captor.getValue().getChannelTradeNo());
    }

    // ==================== 参数校验 ====================

    @Test
    @DisplayName("缺对账日期 / 不支持渠道 / 空数据一律 400")
    void testImportValidation() {
        Map<String, Object> noDate = importBody(List.of(row("T5001", null, "10")));
        noDate.remove("reconcileDate");
        XfException e1 = assertThrows(XfException.class, () -> service.importRows(noDate, OPERATOR));
        assertTrue(e1.getMessage().contains("对账日期"));

        Map<String, Object> badChannel = importBody(List.of(row("T5002", null, "10")));
        badChannel.put("channel", "unionpay");
        XfException e2 = assertThrows(XfException.class, () -> service.importRows(badChannel, OPERATOR));
        assertEquals(400, e2.getCode());
        assertTrue(e2.getMessage().contains("渠道"));

        XfException e3 = assertThrows(XfException.class,
                () -> service.importRows(importBody(List.of()), OPERATOR));
        assertEquals(400, e3.getCode());
    }

    // ==================== 确认核对 ====================

    private PayReconcileBatch batch(int status) {
        PayReconcileBatch entity = new PayReconcileBatch();
        entity.setId(BATCH_ID);
        entity.setBatchNo("RC202612300001");
        entity.setReconcileDate(LocalDate.of(2026, 12, 30));
        entity.setChannel("wechat");
        entity.setStatus(status);
        return entity;
    }

    @Test
    @DisplayName("确认核对成功：待核对→已核对，记录确认人与时间")
    void testConfirmSuccess() {
        PayReconcileBatch entity = batch(PayReconcileBatch.STATUS_PENDING);
        doReturn(entity).when(service).getById(BATCH_ID);
        when(batchMapper.update(any(), any(LambdaUpdateWrapper.class))).thenAnswer(inv -> {
            PayReconcileBatch patch = inv.getArgument(0, PayReconcileBatch.class);
            entity.setStatus(patch.getStatus());
            entity.setConfirmBy(patch.getConfirmBy());
            entity.setConfirmTime(patch.getConfirmTime());
            entity.setRemark(patch.getRemark());
            return 1;
        });

        PayReconcileBatch done = service.confirm(BATCH_ID, "差异已逐笔核实", OPERATOR);

        assertEquals(PayReconcileBatch.STATUS_CONFIRMED, done.getStatus());
        assertEquals(OPERATOR, done.getConfirmBy());
        assertNotNull(done.getConfirmTime());
        assertEquals("差异已逐笔核实", done.getRemark());
    }

    @Test
    @DisplayName("已核对批次再次确认 → 状态机拒绝")
    void testConfirmRejectedWhenConfirmed() {
        PayReconcileBatch entity = batch(PayReconcileBatch.STATUS_CONFIRMED);
        doReturn(entity).when(service).getById(BATCH_ID);

        XfException e = assertThrows(XfException.class,
                () -> service.confirm(BATCH_ID, "重复确认", OPERATOR));
        assertEquals(400, e.getCode());
    }

    @Test
    @DisplayName("确认核对 CAS 未抢到 → 409 提示刷新")
    void testConfirmCasMiss() {
        PayReconcileBatch entity = batch(PayReconcileBatch.STATUS_PENDING);
        doReturn(entity).when(service).getById(BATCH_ID);
        when(batchMapper.update(any(), any(LambdaUpdateWrapper.class))).thenReturn(0);

        XfException e = assertThrows(XfException.class,
                () -> service.confirm(BATCH_ID, "差异已逐笔核实", OPERATOR));
        assertEquals(409, e.getCode());
        assertTrue(e.getMessage().contains("状态已变更"));
    }
}
