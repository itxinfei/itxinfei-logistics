package com.itxinfei.logistics.support.courier.courier100;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.config.CourierProviderProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 快递 100 电子面单下单客户端（《111》§SPEC-2.2）。
 *
 * <p>协议按官方《电子面单接口》实现：</p>
 * <pre>
 * POST {endpoint}  Content-Type: application/x-www-form-urlencoded
 *   method=order
 *   key={授权码}
 *   t={毫秒时间戳}
 *   sign=MD5(param + t + key + secret)  → 32 位大写
 *   param={业务参数的 JSON 字符串}
 * </pre>
 *
 * <p>返回值：{@code {code:200, success:true, message, data:{kuaidinum, childNum, ...}}}；
 * 失败示例 {@code {code:30005, success:false, message:"电子面单账号校验失败"}}。</p>
 *
 * <p>本类只管协议与解析，凭据校验/入参组装在 {@code Courier100Adapter}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class Courier100Client {

    static final String METHOD_ORDER = "order";

    private final CourierProviderProperties properties;
    private final Courier100Transport transport;

    /**
     * 下单取号。
     *
     * @param paramJson 业务参数 JSON（由 adapter 按官方参数字典组装）
     * @return 解析后的响应；网络/解析异常抛 {@link IllegalStateException} 由调用方按失败处理
     */
    public Courier100Response order(String paramJson) {
        CourierProviderProperties.Courier100 c = properties.getCourier100();
        String t = String.valueOf(System.currentTimeMillis());
        Map<String, String> form = new LinkedHashMap<>();
        form.put("method", METHOD_ORDER);
        form.put("key", c.getKey());
        form.put("t", t);
        form.put("sign", sign(paramJson, t, c.getKey(), c.getSecret()));
        form.put("param", paramJson);
        String raw = transport.post(c.getEndpoint(), form, c.getTimeoutMs());
        return parse(raw);
    }

    /**
     * 签名：{@code MD5(param + t + key + secret)} 转 32 位大写（官方明确规定顺序与大小写）。
     */
    public static String sign(String param, String t, String key, String secret) {
        String source = (param == null ? "" : param)
                + (t == null ? "" : t)
                + (key == null ? "" : key)
                + (secret == null ? "" : secret);
        try {
            MessageDigest md5 = MessageDigest.getInstance("MD5");
            byte[] digest = md5.digest(source.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xF, 16)));
                hex.append(Character.toUpperCase(Character.forDigit(b & 0xF, 16)));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 MD5，无法生成快递100签名", e);
        }
    }

    /**
     * 解析响应。空响应/非 JSON 一律按失败处理，绝不返回「成功但没单号」。
     */
    public static Courier100Response parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new Courier100Response(false, -1, "快递100 返回空响应", null, null, raw);
        }
        try {
            JSONObject root = JSON.parseObject(raw);
            if (root == null) {
                return new Courier100Response(false, -1, "快递100 响应无法解析", null, null, raw);
            }
            boolean success = Boolean.TRUE.equals(root.getBoolean("success"));
            Integer code = root.getInteger("code");
            String message = root.getString("message");
            JSONObject data = root.getJSONObject("data");
            String waybillNo = data == null ? null : data.getString("kuaidinum");
            String childNum = data == null ? null : data.getString("childNum");
            return new Courier100Response(success, code == null ? -1 : code, message, waybillNo, childNum, raw);
        } catch (Exception e) {
            log.warn("[快递渠道] 快递100 响应解析失败: {}", e.getMessage());
            return new Courier100Response(false, -1, "快递100 响应解析失败: " + e.getMessage(), null, null, raw);
        }
    }

    /** 响应原文可能很长，日志里只留前 200 字符 */
    static String brief(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.length() <= 200 ? raw : raw.substring(0, 200) + "...";
    }
}
