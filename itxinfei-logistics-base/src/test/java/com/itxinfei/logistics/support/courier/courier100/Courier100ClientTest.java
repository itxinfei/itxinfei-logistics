package com.itxinfei.logistics.support.courier.courier100;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 快递 100 协议层单测：《111》§SPEC-2.2 协议口径（签名算法、响应解析、失败语义）。
 *
 * <p>不发真实请求，只验协议——真实取号要凭据且消耗面单额度，不进单测。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
class Courier100ClientTest {

    @Test
    @DisplayName("签名 = MD5(param+t+key+secret) 的 32 位大写")
    void signIsUppercaseMd5OfParamTKeySecret() {
        // 期望值由外部独立计算：MD5("abc123keysecret")
        String sign = Courier100Client.sign("abc", "123", "key", "secret");
        assertThat(sign).isEqualTo("4114A3BB49C669D0A98F30C82310F94A");
    }

    @Test
    @DisplayName("下单成功响应解析出主单号与子单号")
    void parsesSuccessResponse() {
        String raw = "{\"code\":200,\"success\":true,\"message\":\"ok\",\"data\":"
                + "{\"taskId\":\"T1\",\"kuaidinum\":\"SF1234567890\",\"childNum\":\"SF1234567890-1\"}}";
        Courier100Response resp = Courier100Client.parse(raw);
        assertThat(resp.success()).isTrue();
        assertThat(resp.code()).isEqualTo(200);
        assertThat(resp.waybillNo()).isEqualTo("SF1234567890");
        assertThat(resp.childWaybillNo()).isEqualTo("SF1234567890-1");
        assertThat(resp.gotWaybillNo()).isTrue();
    }

    @Test
    @DisplayName("失败响应带官方 code 与 message")
    void parsesFailureResponse() {
        String raw = "{\"code\":30005,\"success\":false,\"message\":\"电子面单账号校验失败，请检查账号\"}";
        Courier100Response resp = Courier100Client.parse(raw);
        assertThat(resp.success()).isFalse();
        assertThat(resp.code()).isEqualTo(30005);
        assertThat(resp.message()).contains("电子面单账号校验失败");
        assertThat(resp.gotWaybillNo()).isFalse();
        assertThat(resp.describe()).contains("30005");
    }

    @Test
    @DisplayName("success=true 但没有单号，按失败处理（不允许假成功）")
    void successWithoutWaybillNoIsFailure() {
        String raw = "{\"code\":200,\"success\":true,\"message\":\"ok\",\"data\":{\"taskId\":\"T1\"}}";
        Courier100Response resp = Courier100Client.parse(raw);
        assertThat(resp.success()).isTrue();
        assertThat(resp.gotWaybillNo()).isFalse();
    }

    @Test
    @DisplayName("空响应与非 JSON 响应都判失败，不抛异常")
    void blankOrGarbageIsFailure() {
        assertThat(Courier100Client.parse(null).gotWaybillNo()).isFalse();
        assertThat(Courier100Client.parse("   ").code()).isEqualTo(-1);
        assertThat(Courier100Client.parse("<html>502 Bad Gateway</html>").gotWaybillNo()).isFalse();
    }

    @Test
    @DisplayName("响应原文截断到 200 字符再进日志")
    void briefTruncatesRaw() {
        String raw = "x".repeat(500);
        assertThat(Courier100Client.brief(raw)).hasSize(203).endsWith("...");
        assertThat(Courier100Client.brief("short")).isEqualTo("short");
    }
}
