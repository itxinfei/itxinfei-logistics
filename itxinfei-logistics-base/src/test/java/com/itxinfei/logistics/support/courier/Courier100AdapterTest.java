package com.itxinfei.logistics.support.courier;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.config.CourierProviderProperties;
import com.itxinfei.logistics.support.courier.courier100.Courier100Client;
import com.itxinfei.logistics.support.courier.courier100.Courier100Response;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 快递 100 渠道适配器单测：《111》§SPEC-2.2 取号组参与失败语义。
 *
 * <p>HTTP 层用 mock 替换：不需要真实凭据、不消耗面单额度，凭据到位后填配置即可真下单。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
class Courier100AdapterTest {

    private CourierProviderProperties properties;
    private Courier100Client client;
    private Courier100Adapter adapter;

    @BeforeEach
    void setUp() {
        properties = new CourierProviderProperties();
        CourierProviderProperties.Courier100 c = properties.getCourier100();
        c.setEndpoint("https://api.kuaidi100.com/label/order");
        c.setKey("TEST-KEY");
        c.setSecret("TEST-SECRET");
        c.setPartnerId("SF-123456");
        c.setPartnerKey("SF-CUST-CODE");
        c.setPartnerSecret("SF-CHECK-CODE");
        c.setPrintType("NON");
        c.setPayType("MONTHLY");
        client = mock(Courier100Client.class);
        adapter = new Courier100Adapter(properties, client);
    }

    private WaybillCreateRequest fullRequest() {
        WaybillCreateRequest req = new WaybillCreateRequest();
        req.setOrderId(1L);
        req.setOrderNo("SO2026123001");
        req.setCarrierCode("SF");
        req.setReceiverName("王**");
        req.setReceiverPhone("138****0001");
        req.setReceiverAddress("湖北省黄冈市***");
        req.setReceiverNamePlain("王小明");
        req.setReceiverPhonePlain("13800000001");
        req.setReceiverAddressPlain("湖北省黄冈市黄州区赤壁大道 1 号");
        req.setSenderNamePlain("心飞仓储");
        req.setSenderPhonePlain("0713-8888888");
        req.setSenderAddressPlain("湖北省黄冈市黄州区仓库路 9 号");
        req.setCargoName("日用品");
        req.setCount(2);
        req.setWeight(new BigDecimal("3.500"));
        return req;
    }

    @Test
    @DisplayName("凭据不全直接失败，不提请求")
    void failsWhenNotConfigured() {
        properties.getCourier100().setKey(null);
        WaybillCreateResult result = adapter.createWaybill(fullRequest());
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).contains("未配置凭据");
        verify(client, never()).order(anyString());
    }

    @Test
    @DisplayName("承运商没映射到快递100编码时失败，并指路配哪一项")
    void failsWhenCarrierNotMapped() {
        WaybillCreateRequest req = fullRequest();
        req.setCarrierCode("XYZ");
        WaybillCreateResult result = adapter.createWaybill(req);
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).contains("kuaidicom.XYZ");
        verify(client, never()).order(anyString());
    }

    @Test
    @DisplayName("缺收件人明文时失败：脱敏号无法下单，必须补明文")
    void failsWhenPlainReceiverMissing() {
        WaybillCreateRequest req = fullRequest();
        req.setReceiverPhonePlain(null);
        WaybillCreateResult result = adapter.createWaybill(req);
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).contains("收件人");
        verify(client, never()).order(anyString());
    }

    @Test
    @DisplayName("成功取号：组装官方 param 并返回渠道单号")
    void succeedsAndBuildsOfficialParam() {
        when(client.order(anyString())).thenReturn(new Courier100Response(
                true, 200, "ok", "SF1234567890", null, "{\"code\":200}"));

        WaybillCreateResult result = adapter.createWaybill(fullRequest());

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.getWaybillNo()).isEqualTo("SF1234567890");
        assertThat(result.getProviderCode()).isEqualTo(Courier100Adapter.CODE);

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(client).order(captor.capture());
        JSONObject param = JSON.parseObject(captor.getValue());
        assertThat(param.getString("kuaidicom")).isEqualTo("shunfeng");
        assertThat(param.getString("partnerId")).isEqualTo("SF-123456");
        assertThat(param.getString("partnerKey")).isEqualTo("SF-CUST-CODE");
        assertThat(param.getString("partnerSecret")).isEqualTo("SF-CHECK-CODE");
        assertThat(param.getString("printType")).isEqualTo("NON");
        assertThat(param.getString("payType")).isEqualTo("MONTHLY");
        assertThat(param.getString("cargo")).isEqualTo("日用品");
        assertThat(param.getIntValue("count")).isEqualTo(2);
        assertThat(param.getString("weight")).isEqualTo("3.5");
        // 收件人：11 位数字进 mobile，明文地址进 printAddr
        JSONObject recMan = param.getJSONObject("recMan");
        assertThat(recMan.getString("name")).isEqualTo("王小明");
        assertThat(recMan.getString("mobile")).isEqualTo("13800000001");
        assertThat(recMan.getString("printAddr")).isEqualTo("湖北省黄冈市黄州区赤壁大道 1 号");
        // 寄件人：固话走 tel
        JSONObject sendMan = param.getJSONObject("sendMan");
        assertThat(sendMan.getString("tel")).isEqualTo("0713-8888888");
        assertThat(sendMan.getString("mobile")).isNull();
        // 脱敏值不进请求体
        assertThat(captor.getValue()).doesNotContain("138****0001");
    }

    @Test
    @DisplayName("渠道返回失败：把官方 code+message 带回 reason")
    void propagatesOfficialFailure() {
        when(client.order(anyString())).thenReturn(new Courier100Response(
                false, 30002, "验签失败", null, null, "{\"code\":30002}"));
        WaybillCreateResult result = adapter.createWaybill(fullRequest());
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).contains("30002").contains("验签失败");
    }

    @Test
    @DisplayName("HTTP 异常不外抛，转成失败让调用方回落本地单号")
    void convertsExceptionToFailure() {
        when(client.order(anyString())).thenThrow(new IllegalStateException("连接超时"));
        WaybillCreateResult result = adapter.createWaybill(fullRequest());
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.getReason()).contains("连接超时");
    }

    @Test
    @DisplayName("承运商编码映射：大小写不敏感，未命中返回 null 不猜")
    void resolvesKuaidicomCaseInsensitively() {
        CourierProviderProperties.Courier100 c = properties.getCourier100();
        assertThat(c.resolveKuaidicom("zto")).isEqualTo("zhongtong");
        assertThat(c.resolveKuaidicom(" jtsd ")).isEqualTo("jtexpress");
        assertThat(c.resolveKuaidicom("XYZ")).isNull();
        assertThat(c.resolveKuaidicom(null)).isNull();
    }
}
