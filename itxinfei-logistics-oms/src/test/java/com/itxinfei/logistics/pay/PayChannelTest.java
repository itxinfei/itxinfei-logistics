package com.itxinfei.logistics.pay;

import com.itxinfei.logistics.entity.PaymentOrder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 支付渠道单元测试
 *
 * <p>验证模拟渠道与各渠道的预下单/回调验签/交易号解析等纯逻辑行为。</p>
 */
public class PayChannelTest {

    @Test
    public void testMockChannelPrepayParams() {
        MockPayChannel channel = new MockPayChannel();
        assertEquals(PaymentOrder.CHANNEL_MOCK, channel.channelCode());
        String params = channel.createPayment("order-1", "pay-1", new BigDecimal("23.50"));
        assertNotNull(params);
        assertTrue(params.contains("order-1"));
        assertTrue(params.contains("pay-1"));
        assertTrue(params.contains("mock"));
    }

    @Test
    public void testMockChannelCallbackVerified() {
        MockPayChannel channel = new MockPayChannel();
        // 模拟渠道回调需同时携带 payNo 与 tradeNo 才验签通过（防空参数伪造）
        java.util.Map<String, String> fullParams = new java.util.HashMap<>();
        fullParams.put("payNo", "pay-1");
        fullParams.put("tradeNo", "trade-1");
        assertTrue(channel.verifyCallback(fullParams));
        assertEquals("pay-1", channel.parseTradeNo(fullParams));
        // 缺少 tradeNo 时拒绝
        assertFalse(channel.verifyCallback(Collections.singletonMap("payNo", "pay-1")));
        // 模拟渠道退款成功
        assertTrue(channel.refund("order-1", "pay-1", new BigDecimal("23.50")));
    }

    @Test
    public void testWechatChannelUnconfiguredFallsBackToMockParams() {
        // 未配置商户参数时应降级为模拟预支付参数，保证流程可联调
        WechatPayChannel channel = new WechatPayChannel();
        String params = channel.createPayment("order-1", "pay-1", new BigDecimal("23.50"));
        assertNotNull(params);
        assertTrue(params.contains("pay-1"));
        // 回调验签：未配置商户密钥时 fail-closed（拒绝回调，防止伪造支付）
        assertFalse(channel.verifyCallback(new java.util.HashMap<String, String>() {{
            put("out_trade_no", "pay-1");
            put("result_code", "SUCCESS");
        }}));
        assertEquals("pay-1", channel.parseTradeNo(new java.util.HashMap<String, String>() {{
            put("out_trade_no", "pay-1");
        }}));
    }

    @Test
    public void testAlipayChannelUnconfiguredFallsBackToMockParams() {
        // 未配置商户参数时应降级为模拟预支付参数
        AlipayPayChannel channel = new AlipayPayChannel();
        String params = channel.createPayment("order-1", "pay-1", new BigDecimal("23.50"));
        assertNotNull(params);
        assertTrue(params.contains("pay-1"));
        // 回调验签：未配置商户参数时 fail-closed（拒绝回调，防止伪造支付）
        assertFalse(channel.verifyCallback(new java.util.HashMap<String, String>() {{
            put("out_trade_no", "pay-1");
            put("trade_status", "TRADE_SUCCESS");
        }}));
        assertEquals("pay-1", channel.parseTradeNo(new java.util.HashMap<String, String>() {{
            put("out_trade_no", "pay-1");
        }}));
    }

    @Test
    public void testWechatCallbackRejectedWhenMissingTradeNo() {
        WechatPayChannel channel = new WechatPayChannel();
        assertFalse(channel.verifyCallback(Collections.emptyMap()));
        assertEquals(null, channel.parseTradeNo(Collections.emptyMap()));
    }

    @Test
    public void testWechatIsConfiguredRequiresAllCredentials() {
        // 启动闸门靠这个判定拦住"生产选了微信却没配参数"的裸奔配置，五项缺一不可
        WechatPayChannel channel = new WechatPayChannel();
        assertFalse(channel.isConfigured(), "全新实例没有任何参数，必须判定为未配置");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "appId", "wx-app");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "mchId", "1900000000");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "apiV3Key", "01234567890123456789012345678901");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "merchantPrivateKey", "fake-key");
        assertFalse(channel.isConfigured(), "缺商户证书序列号仍算未配置");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "merchantSerialNo", "SERIAL");
        assertTrue(channel.isConfigured(), "五项齐全才算可真实收单");
    }

    @Test
    public void testAlipayIsConfiguredRequiresAllCredentials() {
        AlipayPayChannel channel = new AlipayPayChannel();
        assertFalse(channel.isConfigured());
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "appId", "2021000000000000");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "privateKey", "fake-private");
        assertFalse(channel.isConfigured(), "缺支付宝公钥无法验签，必须算未配置");
        org.springframework.test.util.ReflectionTestUtils.setField(channel, "publicKey", "fake-public");
        assertTrue(channel.isConfigured());
    }
}
