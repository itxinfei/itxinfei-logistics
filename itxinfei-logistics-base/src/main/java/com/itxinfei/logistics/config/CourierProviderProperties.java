package com.itxinfei.logistics.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 多快递渠道配置（111《111》§SPEC-2.2）。
 *
 * <p>前缀 {@code xinfei.courier}。三件事：默认走哪个渠道、承运商 code 映射到哪个渠道、
 * 以及快递 100 的凭据引用。凭据本身只在这里放"引用/键名和开发默认值"，
 * 生产由环境变量覆盖，不落库（{@code courier_provider.credential_ref} 只存指向配置的键名）。</p>
 *
 * @author itxinfei
 * @since 2026-12-30
 */
@Data
@ConfigurationProperties(prefix = "xinfei.courier")
public class CourierProviderProperties {

    /** 默认渠道（承运商未命中映射时用它），默认本地渲染 */
    private String defaultCode = "LOCAL_RENDER";

    /** 承运商 code → 渠道 code，如 {@code {SF: COURIER_100}}；key 不区分大小写 */
    private Map<String, String> routing = new LinkedHashMap<>();

    private Courier100 courier100 = new Courier100();

    /** 承运商 code 解析出来的渠道 code；未命中回默认渠道（key 大小写不敏感，配置写 sf/Sf 都能命中） */
    public String resolveCode(String carrierCode) {
        if (carrierCode == null || carrierCode.isBlank()) {
            return defaultCode;
        }
        String key = carrierCode.trim().toUpperCase(Locale.ROOT);
        for (Map.Entry<String, String> entry : routing.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            if (k != null && k.trim().toUpperCase(Locale.ROOT).equals(key) && v != null && !v.isBlank()) {
                return v;
            }
        }
        return defaultCode;
    }

    @Data
    public static class Courier100 {
        /** 快递 100 网关地址 */
        private String endpoint;
        /** 合作方编码 */
        private String partnerId;
        /** 合作方密钥（生产由 COURIER100_SECRET 覆盖，默认留空意味着渠道未启用） */
        private String secret;
        /** 客户编码（部分业务必填） */
        private String customer;
        /** 单次调用超时（毫秒），渠道抖动时快速失败回落本地渲染 */
        private int timeoutMs = 3000;

        /** endpoint + partnerId + secret 齐全才算已配置 */
        public boolean configured() {
            return notBlank(endpoint) && notBlank(partnerId) && notBlank(secret);
        }

        private boolean notBlank(String s) {
            return s != null && !s.isBlank();
        }
    }
}
