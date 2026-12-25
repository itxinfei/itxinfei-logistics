package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.itxinfei.logistics.common.CustomIdGenerator;
import com.itxinfei.logistics.entity.Order;
import com.itxinfei.logistics.entity.PaymentOrder;
import com.itxinfei.logistics.enums.OrderPaymentStatus;
import com.itxinfei.logistics.mapper.PaymentOrderMapper;
import com.itxinfei.logistics.pay.PayChannel;
import com.itxinfei.logistics.service.IOrderService;
import com.itxinfei.logistics.service.IPaymentOrderService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 统一支付服务单元测试
 *
 * <p>覆盖支付回调安全校验：跨渠道拒绝、金额不一致拒绝、非法金额拒绝、重复回调幂等，
 * 以及模拟渠道自动支付后订单/支付单状态联动。</p>
 */
public class PayServiceImplTest {

    private PayServiceImpl payService;
    private IPaymentOrderService paymentOrderService;
    private IOrderService orderService;
    private PayChannel mockChannel;
    private PayChannel wechatChannel;

    @BeforeEach
    public void setUp() throws Exception {
        payService = new PayServiceImpl();
        paymentOrderService = mock(IPaymentOrderService.class);
        orderService = mock(IOrderService.class);
        CustomIdGenerator idGenerator = mock(CustomIdGenerator.class);
        when(idGenerator.nextId(any())).thenReturn(100L, 101L);

        mockChannel = mock(PayChannel.class);
        when(mockChannel.channelCode()).thenReturn(PaymentOrder.CHANNEL_MOCK);
        when(mockChannel.verifyCallback(any())).thenReturn(true);
        when(mockChannel.parseTradeNo(any())).thenReturn("PAY-001");

        // 注册第二个渠道(wechat)，使跨渠道一致性校验分支可被真正触达
        wechatChannel = mock(PayChannel.class);
        when(wechatChannel.channelCode()).thenReturn("wechat");
        when(wechatChannel.verifyCallback(any())).thenReturn(true);
        when(wechatChannel.parseTradeNo(any())).thenReturn("PAY-001");
        // 启动闸门 2026-12-23 新增「渠道商户参数自检」：mock 的 boolean 默认 false，
        // 不显式打桩会把 prod 正常用例误判成"参数未配齐"。
        when(wechatChannel.isConfigured()).thenReturn(true);
        when(mockChannel.isConfigured()).thenReturn(true);

        List<PayChannel> channels = new ArrayList<>();
        channels.add(mockChannel);
        channels.add(wechatChannel);

        ReflectionTestUtils.setField(payService, "paymentOrderService", paymentOrderService);
        ReflectionTestUtils.setField(payService, "orderService", orderService);
        ReflectionTestUtils.setField(payService, "idGenerator", idGenerator);
        ReflectionTestUtils.setField(payService, "payChannels", channels);
        ReflectionTestUtils.setField(payService, "defaultChannel", PaymentOrder.CHANNEL_MOCK);
        // 支付回调租户桥（tenant-bridge 改动引入）：无租户上下文的外部渠道回调按 pay_no 反查租户，
        // 走 paymentOrderMapper.selectTenantIdByPayNo；此处补 mock，否则回调用例 NPE。
        com.itxinfei.logistics.mapper.PaymentOrderMapper paymentOrderMapper = mock(com.itxinfei.logistics.mapper.PaymentOrderMapper.class);
        when(paymentOrderMapper.selectTenantIdByPayNo(any())).thenReturn(1L);
        ReflectionTestUtils.setField(payService, "paymentOrderMapper", paymentOrderMapper);
        // refund 成功分支用 TransactionTemplate 包「支付单置已退款 + 订单联动」两句本地写（2026-12-23 事务补强）。
        // 单元测试没有 Spring 容器，必须补一个能走完 getTransaction/commit 的 mock，否则 txTemplate() NPE。
        org.springframework.transaction.PlatformTransactionManager txManager =
                mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(
                mock(org.springframework.transaction.TransactionStatus.class));
        ReflectionTestUtils.setField(payService, "transactionManager", txManager);
        // handleCallback 用 lambdaUpdate() 链式「带旧状态条件」更新支付单（P1-#19，防与退款/重复回调并发覆盖）。
        // mock 的 service.lambdaUpdate() 默认返回 null，不补链式桩则回调成功路径必 NPE（5 个用例）。
        com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper<PaymentOrder> chain =
                mock(com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper.class);
        when(chain.eq(any(), any())).thenReturn(chain);
        when(chain.ne(any(), any())).thenReturn(chain);
        when(chain.set(any(), any())).thenReturn(chain);
        when(chain.update()).thenReturn(true);
        when(paymentOrderService.lambdaUpdate()).thenReturn(chain);
    }

    private PaymentOrder pendingOrder() {
        PaymentOrder po = new PaymentOrder();
        po.setId("1");
        po.setOrderId(1L);
        po.setPayNo("PAY-001");
        po.setPayChannel(PaymentOrder.CHANNEL_MOCK);
        po.setAmount(new BigDecimal("23.50"));
        po.setStatus(PaymentOrder.STATUS_PENDING);
        return po;
    }

    @Test
    public void testCallbackChannelMismatchRejected() throws Exception {
        PaymentOrder po = pendingOrder();
        when(paymentOrderService.getOne(any())).thenReturn(po);

        // 回调渠道与支付单渠道不一致 → 拒绝
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "23.50");
        assertFalse(payService.handleCallback("wechat", params));
    }

    @Test
    public void testCallbackAmountMismatchRejected() throws Exception {
        PaymentOrder po = pendingOrder();
        when(paymentOrderService.getOne(any())).thenReturn(po);

        // 回调金额与支付单金额不一致 → 拒绝
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "99.00");
        assertFalse(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
    }

    @Test
    public void testCallbackMalformedAmountRejected() throws Exception {
        PaymentOrder po = pendingOrder();
        when(paymentOrderService.getOne(any())).thenReturn(po);

        // 回调金额非数字 → 拒绝
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "abc");
        assertFalse(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
    }

    @Test
    public void testCallbackDuplicateIsIdempotent() throws Exception {
        PaymentOrder po = pendingOrder();
        po.setStatus(PaymentOrder.STATUS_PAID);
        when(paymentOrderService.getOne(any())).thenReturn(po);

        // 已支付订单重复回调 → 幂等返回 true，不抛异常
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "23.50");
        assertTrue(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
    }

    @Test
    public void testMockCreatePaymentAutoPays() throws Exception {
        // 模拟渠道创建支付单后服务端直接完成支付：支付单与订单均置为已支付
        Order order = new Order();
        order.setId(1L);
        order.setAmount(new BigDecimal("23.50"));
        order.setPaymentStatus(OrderPaymentStatus.UNPAID.getStatus());
        when(orderService.getById(1L)).thenReturn(order);

        PaymentOrder po = pendingOrder();
        // 支付完成后的支付单（模拟渠道自动支付后应处于已支付状态）
        PaymentOrder paidPo = pendingOrder();
        paidPo.setStatus(PaymentOrder.STATUS_PAID);
        // createPayment 先查待支付单(无)，回调时查询到待支付单，随后查询支付后支付单(已支付)
        when(paymentOrderService.getOne(any())).thenReturn(null, po, paidPo);
        when(mockChannel.createPayment(any(), any(), any())).thenReturn("{\"mock\":true}");

        PaymentOrder result = payService.createPayment("1");
        assertEquals(Integer.valueOf(PaymentOrder.STATUS_PAID), result.getStatus());
        assertEquals(PaymentOrder.CHANNEL_MOCK, result.getPayChannel());
    }

    @Test
    public void testCreatePaymentUnknownChannelReturnsNull() throws Exception {
        ReflectionTestUtils.setField(payService, "defaultChannel", "unknown-channel");
        Order order = new Order();
        order.setId(1L);
        order.setAmount(new BigDecimal("23.50"));
        when(orderService.getById(1L)).thenReturn(order);
        when(paymentOrderService.getOne(any())).thenReturn(null);

        // 未知支付渠道 → 优雅返回 null（而非 NPE）
        assertNull(payService.createPayment("1"));
    }

    /** 造一条未支付订单 */
    private Order unpaidOrder() {
        Order order = new Order();
        order.setId(1L);
        order.setAmount(new BigDecimal("23.50"));
        order.setPaymentStatus(OrderPaymentStatus.UNPAID.getStatus());
        return order;
    }

    /** 把环境设为指定 profile（驱动启动闸门） */
    private void useProfile(String... profiles) {
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(profiles);
        ReflectionTestUtils.setField(payService, "environment", env);
    }

    // ==================== 启动闸门（T-SEC-09/A4 fail-fast） ====================

    @Test
    public void testProdBlankChannelRefusesToStart() throws Exception {
        ReflectionTestUtils.setField(payService, "defaultChannel", "");
        useProfile("prod");
        assertThrows(IllegalStateException.class, payService::initPayChannelGuard);
    }

    @Test
    public void testProdMockChannelRefusesToStart() throws Exception {
        ReflectionTestUtils.setField(payService, "defaultChannel", PaymentOrder.CHANNEL_MOCK);
        useProfile("prod");
        assertThrows(IllegalStateException.class, payService::initPayChannelGuard);
    }

    @Test
    public void testNonProdBlankFallsBackToMock() throws Exception {
        ReflectionTestUtils.setField(payService, "defaultChannel", "  ");
        useProfile("dev");
        payService.initPayChannelGuard();
        assertEquals(PaymentOrder.CHANNEL_MOCK,
                ReflectionTestUtils.getField(payService, "defaultChannel"));
    }

    @Test
    public void testProdRealChannelPasses() throws Exception {
        ReflectionTestUtils.setField(payService, "defaultChannel", PaymentOrder.CHANNEL_WECHAT);
        useProfile("prod");
        payService.initPayChannelGuard();   // 不抛即通过
    }

    @Test
    public void testProdRealChannelWithoutCredentialsRefusesToStart() throws Exception {
        // 生产选了微信渠道但 AppID/私钥没配：必须启动失败。
        // 放过的后果是用户下单拿到模拟参数、页面显示"去支付"，钱一分没扣。
        ReflectionTestUtils.setField(payService, "defaultChannel", PaymentOrder.CHANNEL_WECHAT);
        when(wechatChannel.isConfigured()).thenReturn(false);
        useProfile("prod");
        assertThrows(IllegalStateException.class, payService::initPayChannelGuard);
    }

    @Test
    public void testNonProdRealChannelWithoutCredentialsOnlyWarns() throws Exception {
        // 非生产（演示/联调）参数不全不阻断启动，避免演示环境起不来
        ReflectionTestUtils.setField(payService, "defaultChannel", PaymentOrder.CHANNEL_WECHAT);
        when(wechatChannel.isConfigured()).thenReturn(false);
        useProfile("dev");
        payService.initPayChannelGuard();   // 不抛即通过，仅打 ERROR 日志
        assertEquals(PaymentOrder.CHANNEL_WECHAT,
                ReflectionTestUtils.getField(payService, "defaultChannel"));
    }

    // ==================== createPayment 前置与幂等 ====================

    @Test
    public void testCreatePaymentIllegalOrderIdReturnsNull() throws Exception {
        assertNull(payService.createPayment("not-a-number"));
        verify(orderService, never()).getById(any());
    }

    @Test
    public void testCreatePaymentOrderMissingReturnsNull() throws Exception {
        when(orderService.getById(1L)).thenReturn(null);
        assertNull(payService.createPayment("1"));
    }

    @Test
    public void testCreatePaymentAlreadyPaidRejected() throws Exception {
        Order paid = unpaidOrder();
        paid.setPaymentStatus(OrderPaymentStatus.PAID.getStatus());
        when(orderService.getById(1L)).thenReturn(paid);

        assertNull(payService.createPayment("1"));
        verify(paymentOrderService, never()).save(any());
    }

    @Test
    public void testCreatePaymentReusesExistingPending() throws Exception {
        when(orderService.getById(1L)).thenReturn(unpaidOrder());
        PaymentOrder existing = pendingOrder();
        when(paymentOrderService.getOne(any())).thenReturn(existing);

        PaymentOrder result = payService.createPayment("1");
        assertEquals("PAY-001", result.getPayNo(), "应复用已存在的待支付单");
        verify(mockChannel, never()).createPayment(anyString(), anyString(), any());
    }

    @Test
    public void testCreatePaymentChannelPrepayFailureReturnsNull() throws Exception {
        when(orderService.getById(1L)).thenReturn(unpaidOrder());
        when(paymentOrderService.getOne(any())).thenReturn(null);
        when(mockChannel.createPayment(anyString(), anyString(), any()))
                .thenThrow(new RuntimeException("channel down"));

        assertNull(payService.createPayment("1"));
        // R-oms-arch-001 收口：改为「先落 PENDING 单（短事务）→ 事务外调渠道 → 失败即删除」。
        // uk_order_id 是 order_id 全局唯一，留单会让该订单永远无法再次发起支付。
        verify(paymentOrderService).save(any());
        com.itxinfei.logistics.mapper.PaymentOrderMapper mapper =
                (com.itxinfei.logistics.mapper.PaymentOrderMapper)
                        ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        verify(mapper).deleteById(anyString());
    }

    @Test
    public void testCreatePaymentDuplicateKeyReusesExisting() throws Exception {
        when(orderService.getById(1L)).thenReturn(unpaidOrder());
        PaymentOrder concurrent = pendingOrder();
        when(paymentOrderService.getOne(any())).thenReturn(null, concurrent);
        when(mockChannel.createPayment(anyString(), anyString(), any())).thenReturn("{}");
        org.mockito.Mockito.doThrow(new DuplicateKeyException("uk_order_id"))
                .when(paymentOrderService).save(any());

        PaymentOrder result = payService.createPayment("1");
        assertEquals("PAY-001", result.getPayNo(), "唯一索引拦截后应复用并发创建的支付单");
    }

    @Test
    public void testMockChannelCallbackFailStillReturnsPending() throws Exception {
        when(orderService.getById(1L)).thenReturn(unpaidOrder());
        when(paymentOrderService.getOne(any())).thenReturn(null);
        when(mockChannel.createPayment(anyString(), anyString(), any())).thenReturn("{}");
        when(mockChannel.verifyCallback(any())).thenReturn(false);   // 模拟回调被拒

        PaymentOrder result = payService.createPayment("1");
        assertNotNull(result);
        assertEquals(Integer.valueOf(PaymentOrder.STATUS_PENDING), result.getStatus());
    }

    // ==================== refund ====================

    @Test
    public void testRefundNoPaymentOrderReturnsFalse() throws Exception {
        when(paymentOrderService.getOne(any())).thenReturn(null);
        assertFalse(payService.refund("1"));
    }

    @Test
    public void testRefundUnpaidRejected() throws Exception {
        when(paymentOrderService.getOne(any())).thenReturn(pendingOrder());
        assertFalse(payService.refund("1"));
        verify(orderService, never()).updateById(any());
    }

    @Test
    public void testRefundUnknownChannelReturnsFalse() throws Exception {
        PaymentOrder paid = pendingOrder();
        paid.setStatus(PaymentOrder.STATUS_PAID);
        paid.setPayChannel("not-exist");
        when(paymentOrderService.getOne(any())).thenReturn(paid);

        assertFalse(payService.refund("1"));
        verify(paymentOrderService, never()).updateById(any());
    }

    @Test
    public void testRefundConcurrentClaimRejected() throws Exception {
        PaymentOrder paid = pendingOrder();
        paid.setStatus(PaymentOrder.STATUS_PAID);
        when(paymentOrderService.getOne(any())).thenReturn(paid);
        PaymentOrderMapper mapper =
                (PaymentOrderMapper) ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        // 抢占失败（影响行数 0）：并发请求已把状态改走，不得再调渠道
        when(mapper.update(any(PaymentOrder.class), any(LambdaUpdateWrapper.class))).thenReturn(0);

        assertFalse(payService.refund("1"));
        verify(mockChannel, never()).refund(anyString(), anyString(), any());
        verify(orderService, never()).updateById(any());
    }

    @Test
    public void testRefundChannelFailureRestoresPaid() throws Exception {
        PaymentOrder paid = pendingOrder();
        paid.setStatus(PaymentOrder.STATUS_PAID);
        when(paymentOrderService.getOne(any())).thenReturn(paid);
        when(mockChannel.refund(anyString(), anyString(), any())).thenReturn(false);
        PaymentOrderMapper mapper =
                (PaymentOrderMapper) ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        when(mapper.update(any(PaymentOrder.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        assertFalse(payService.refund("1"));

        ArgumentCaptor<PaymentOrder> captor = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(mapper, atLeastOnce()).update(captor.capture(), any(LambdaUpdateWrapper.class));
        PaymentOrder last = captor.getAllValues().get(captor.getAllValues().size() - 1);
        assertEquals(Integer.valueOf(PaymentOrder.STATUS_PAID), last.getStatus());
        verify(paymentOrderService, never()).updateById(any());
        verify(orderService, never()).updateById(any());
    }

    @Test
    public void testRefundSuccessLinksOrderStatus() throws Exception {
        PaymentOrder paid = pendingOrder();
        paid.setStatus(PaymentOrder.STATUS_PAID);
        when(paymentOrderService.getOne(any())).thenReturn(paid);
        when(mockChannel.refund(anyString(), anyString(), any())).thenReturn(true);
        PaymentOrderMapper mapper =
                (PaymentOrderMapper) ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        when(mapper.update(any(PaymentOrder.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        assertTrue(payService.refund("1"));

        ArgumentCaptor<PaymentOrder> captor = ArgumentCaptor.forClass(PaymentOrder.class);
        verify(mapper, atLeastOnce()).update(captor.capture(), any(LambdaUpdateWrapper.class));
        PaymentOrder last = captor.getAllValues().get(captor.getAllValues().size() - 1);
        assertEquals(Integer.valueOf(PaymentOrder.STATUS_REFUNDED), last.getStatus());
        verify(orderService).updateById(any());
    }

    // ==================== 回调补强与租户桥 ====================

    @Test
    public void testCallbackUnknownChannelRejected() throws Exception {
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        assertFalse(payService.handleCallback("nope", params));
    }

    @Test
    public void testCallbackVerifyFailRejected() throws Exception {
        when(mockChannel.verifyCallback(any())).thenReturn(false);
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        assertFalse(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
        verify(paymentOrderService, never()).updateById(any());
    }

    @Test
    public void testCallbackMissingPayNoRejected() throws Exception {
        when(mockChannel.parseTradeNo(any())).thenReturn(" ");
        Map<String, String> params = new HashMap<>();
        params.put("amount", "23.50");
        assertFalse(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
    }

    @Test
    public void testCallbackPaymentOrderMissingRejected() throws Exception {
        when(paymentOrderService.getOne(any())).thenReturn(null);
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        assertFalse(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
    }

    @Test
    public void testCallbackWithoutAmountStillConfirmed() throws Exception {
        when(paymentOrderService.getOne(any())).thenReturn(pendingOrder());
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");   // 不带 amount：不做金额比对，直接确认
        assertTrue(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
        // 支付单落库已由 updateById 改为带旧状态条件的 lambdaUpdate 链式（P1-#19 防并发覆盖），断言随实现更新
        verify(paymentOrderService).lambdaUpdate();
        verify(orderService).updateById(any());
    }

    @Test
    public void testCallbackWithTenantHeaderSkipsLookup() throws Exception {
        jakarta.servlet.http.HttpServletRequest request =
                mock(jakarta.servlet.http.HttpServletRequest.class);
        when(request.getHeader("tenantId")).thenReturn("5");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));

        when(paymentOrderService.getOne(any())).thenReturn(pendingOrder());
        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "23.50");

        assertTrue(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
        com.itxinfei.logistics.mapper.PaymentOrderMapper mapper =
                (com.itxinfei.logistics.mapper.PaymentOrderMapper)
                        ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        verify(mapper, never()).selectTenantIdByPayNo(anyString());
    }

    @Test
    public void testCallbackTenantLookupMissStillProcesses() throws Exception {
        com.itxinfei.logistics.mapper.PaymentOrderMapper mapper =
                (com.itxinfei.logistics.mapper.PaymentOrderMapper)
                        ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        when(mapper.selectTenantIdByPayNo(anyString())).thenReturn(null);
        when(paymentOrderService.getOne(any())).thenReturn(pendingOrder());

        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "23.50");
        assertTrue(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
        assertNull(com.itxinfei.logistics.common.context.TenantContextHolder.getTenantId());
    }

    @Test
    public void testCallbackRestoresTenantContext() throws Exception {
        com.itxinfei.logistics.mapper.PaymentOrderMapper mapper =
                (com.itxinfei.logistics.mapper.PaymentOrderMapper)
                        ReflectionTestUtils.getField(payService, "paymentOrderMapper");
        when(mapper.selectTenantIdByPayNo(anyString())).thenReturn(9L);
        when(paymentOrderService.getOne(any())).thenReturn(pendingOrder());

        Map<String, String> params = new HashMap<>();
        params.put("payNo", "PAY-001");
        params.put("amount", "23.50");
        assertTrue(payService.handleCallback(PaymentOrder.CHANNEL_MOCK, params));
        assertNull(com.itxinfei.logistics.common.context.TenantContextHolder.getTenantId(),
                "回调结束必须清理临时租户上下文，防线程复用串租户");
    }

    @Test
    public void testQueryPaymentIllegalOrderIdReturnsNull() throws Exception {
        assertNull(payService.queryPayment("abc"));
        verify(paymentOrderService, never()).getOne(any());
    }

    @AfterEach
    public void tearDown() {
        com.itxinfei.logistics.common.context.TenantContextHolder.clear();
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }
}
