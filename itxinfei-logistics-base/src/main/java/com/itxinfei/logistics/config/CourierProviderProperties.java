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
 * @author itxinfei（心飞为你飞）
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

        /** 快递 100 网关地址（下单接口，默认官方 label/order） */
        private String endpoint = "https://api.kuaidi100.com/label/order";

        /** 授权码（快递 100 企业管理后台「企业信息」里取，签名时参与拼接） */
        private String key;

        /** 合作方编码：电子面单客户账户/月结账号（各家快递含义不同，见快递 100 电子面单参数字典） */
        private String partnerId;

        /** 电子面单密码（partnerKey，部分快递公司必填） */
        private String partnerKey;

        /** 电子面单密钥（partnerSecret，部分快递公司必填） */
        private String partnerSecret;

        /** 合作方密钥（签名用，生产由 COURIER100_SECRET 覆盖，默认留空意味着渠道未启用） */
        private String secret;

        /** 客户编码（老接口口径，暂未参与下单请求，保留兼容） */
        private String customer;

        /** 打印类型：NON 只下单不打印（默认）/ IMAGE / HTML / CLOUD */
        private String printType = "NON";

        /** 支付方式：SHIPPER 寄方付（默认）/ CONSIGNEE 到付 / MONTHLY 月结 / THIRDPARTY 第三方付 */
        private String payType = "SHIPPER";

        /** 产品类型（可空，取值见各快递公司业务类型，如「标准快递」） */
        private String expType;

        /**
         * 承运商 code → 快递 100 快递公司编码（小写）。
         *
         * <p>默认映射只放能在快递 100 参数字典里核实的几家，其余用
         * {@code xinfei.courier.courier100.kuaidicom.<承运商>} 覆盖，不做猜测。</p>
         */
        private Map<String, String> kuaidicom = defaultKuaidicom();

        /** 单次调用超时（毫秒），渠道抖动时快速失败回落本地渲染 */
        private int timeoutMs = 3000;

        /** 默认承运商 → 快递 100 编码（编码来源：快递 100「电子面单参数字典」） */
        public static Map<String, String> defaultKuaidicom() {
            Map<String, String> map = new LinkedHashMap<>();
            map.put("SF", "shunfeng");
            map.put("YTO", "yuantong");
            map.put("ZTO", "zhongtong");
            map.put("STO", "shentong");
            map.put("YD", "yunda");
            map.put("JTSD", "jtexpress");
            map.put("JD", "jd");
            map.put("DBL", "debangkuaidi");
            return map;
        }

        /** endpoint + key + secret + partnerId 齐全才算已配置（缺一项都取不到号） */
        public boolean configured() {
            return notBlank(endpoint) && notBlank(key) && notBlank(secret) && notBlank(partnerId);
        }

        /** 承运商 code 解析成快递 100 的 kuaidicom；未命中返回 null（调用方显式失败，不猜） */
        public String resolveKuaidicom(String carrierCode) {
            if (!notBlank(carrierCode) || kuaidicom == null) {
                return null;
            }
            String key = carrierCode.trim().toUpperCase(Locale.ROOT);
            for (Map.Entry<String, String> entry : kuaidicom.entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                if (k != null && k.trim().toUpperCase(Locale.ROOT).equals(key) && notBlank(v)) {
                    return v.trim().toLowerCase(Locale.ROOT);
                }
            }
            return null;
        }

        private boolean notBlank(String s) {
            return s != null && !s.isBlank();
        }
    }
}
