package com.itxinfei.logistics.support.courier;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.itxinfei.logistics.config.CourierProviderProperties;
import com.itxinfei.logistics.support.courier.courier100.Courier100Client;
import com.itxinfei.logistics.support.courier.courier100.Courier100Response;
import com.itxinfei.logistics.support.courier.model.WaybillCreateRequest;
import com.itxinfei.logistics.support.courier.model.WaybillCreateResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 快递 100 电子面单渠道适配器（《111》§SPEC-2.2）。
 *
 * <p>按官方《电子面单接口》组装业务参数（{@code param}）并调用 {@link Courier100Client} 取号。
 * 三条硬规矩：</p>
 * <ol>
 *   <li>凭据不全 → 直接失败，由调用方回落本地渲染，不允许"假成功"；</li>
 *   <li>承运商没映射到快递 100 编码 → 直接失败并说清配哪一项，不做猜测；</li>
 *   <li>取号请求用<b>明文</b>收寄件人信息（{@code *Plain}），脱敏值只用于本地渲染与日志；
 *       本类日志只打订单号/承运商/快递公司/返回码，<b>不打收寄件人明文</b>。</li>
 * </ol>
 *
 * <p>配置项（{@code xinfei.courier.courier100.*}）：{@code endpoint / key / partner-id /
 * partner-key / partner-secret / secret / print-type / pay-type / exp-type / kuaidicom / timeout-ms}，
 * 其中 endpoint、key、secret、partner-id 四项齐全才认为"已配置"。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class Courier100Adapter implements CourierProvider {

    public static final String CODE = "COURIER_100";

    private final CourierProviderProperties properties;
    private final Courier100Client client;

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public WaybillCreateResult createWaybill(WaybillCreateRequest req) {
        CourierProviderProperties.Courier100 c = properties.getCourier100();
        if (!c.configured()) {
            log.warn("[快递渠道] {} 未配置凭据（endpoint/key/secret/partner-id），本次按失败返回，由调用方回落本地渲染", CODE);
            return WaybillCreateResult.fail(CODE, "快递100 渠道未配置凭据（endpoint/key/secret/partner-id）");
        }
        String kuaidicom = c.resolveKuaidicom(req.getCarrierCode());
        if (kuaidicom == null) {
            log.warn("[快递渠道] {} 承运商 {} 未映射到快递100编码，本次按失败返回", CODE, req.getCarrierCode());
            return WaybillCreateResult.fail(CODE,
                    "承运商 " + req.getCarrierCode() + " 未映射到快递100编码，请配置 xinfei.courier.courier100.kuaidicom."
                            + req.getCarrierCode());
        }
        String missing = missingFields(req);
        if (missing != null) {
            log.warn("[快递渠道] {} 订单 {} 缺少下单必填信息: {}，本次按失败返回", CODE, req.getOrderNo(), missing);
            return WaybillCreateResult.fail(CODE, "订单缺少下单必填信息: " + missing);
        }

        String paramJson = JSON.toJSONString(buildParam(c, req, kuaidicom));
        try {
            Courier100Response resp = client.order(paramJson);
            if (resp.gotWaybillNo()) {
                log.info("[快递渠道] {} 取号成功 orderNo={} kuaidicom={} waybillNo={}",
                        CODE, req.getOrderNo(), kuaidicom, resp.waybillNo());
                return WaybillCreateResult.ok(CODE, resp.waybillNo());
            }
            log.warn("[快递渠道] {} 取号失败 orderNo={} kuaidicom={} {}",
                    CODE, req.getOrderNo(), kuaidicom, resp.describe());
            return WaybillCreateResult.fail(CODE, resp.describe());
        } catch (Exception e) {
            log.warn("[快递渠道] {} 调用异常 orderNo={} kuaidicom={} 原因={}",
                    CODE, req.getOrderNo(), kuaidicom, e.getMessage());
            return WaybillCreateResult.fail(CODE, "快递100 调用异常: " + e.getMessage());
        }
    }

    /**
     * 组装官方 {@code param}（字段口径见快递 100「电子面单参数字典」）。
     */
    static JSONObject buildParam(CourierProviderProperties.Courier100 c,
                                 WaybillCreateRequest req, String kuaidicom) {
        JSONObject param = new JSONObject();
        param.put("printType", blankTo(c.getPrintType(), "NON"));
        param.put("kuaidicom", kuaidicom);
        param.put("partnerId", c.getPartnerId());
        if (notBlank(c.getPartnerKey())) {
            param.put("partnerKey", c.getPartnerKey());
        }
        if (notBlank(c.getPartnerSecret())) {
            param.put("partnerSecret", c.getPartnerSecret());
        }
        param.put("recMan", contact(req.getReceiverNamePlain(), req.getReceiverPhonePlain(), req.getReceiverAddressPlain()));
        param.put("sendMan", contact(req.getSenderNamePlain(), req.getSenderPhonePlain(), req.getSenderAddressPlain()));
        param.put("cargo", blankTo(req.getCargoName(), "日用品"));
        param.put("count", req.getCount() == null || req.getCount() < 1 ? 1 : req.getCount());
        if (req.getWeight() != null && req.getWeight().signum() > 0) {
            param.put("weight", req.getWeight().stripTrailingZeros().toPlainString());
        }
        if (notBlank(c.getPayType())) {
            param.put("payType", c.getPayType());
        }
        if (notBlank(c.getExpType())) {
            param.put("expType", c.getExpType());
        }
        if (notBlank(req.getRemark())) {
            param.put("remark", req.getRemark());
        }
        return param;
    }

    /** 收/寄件联系人：11 位数字填 mobile，其余填 tel（官方要求两者二选一） */
    static JSONObject contact(String name, String phone, String address) {
        JSONObject man = new JSONObject();
        man.put("name", trim(name));
        if (isMobile(phone)) {
            man.put("mobile", trim(phone));
        } else {
            man.put("tel", trim(phone));
        }
        man.put("printAddr", trim(address));
        return man;
    }

    private static boolean isMobile(String phone) {
        String p = trim(phone);
        return p.length() == 11 && p.chars().allMatch(Character::isDigit);
    }

    /** 返回第一个缺失的必填项描述；齐全返回 null */
    static String missingFields(WaybillCreateRequest req) {
        if (isBlank(req.getReceiverNamePlain()) || isBlank(req.getReceiverPhonePlain())
                || isBlank(req.getReceiverAddressPlain())) {
            return "收件人姓名/电话/地址";
        }
        if (isBlank(req.getSenderNamePlain()) || isBlank(req.getSenderPhonePlain())
                || isBlank(req.getSenderAddressPlain())) {
            return "寄件人姓名/电话/地址";
        }
        return null;
    }

    private static String blankTo(String value, String fallback) {
        return isBlank(value) ? fallback : value.trim();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean notBlank(String value) {
        return !isBlank(value);
    }
}
