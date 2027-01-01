package com.itxinfei.logistics.support.courier.model;

import lombok.Data;

/**
 * 创建电子面单的结果（111《111》§SPEC-2.1）。
 *
 * <p>失败必须带 {@code reason}，调用方据此决定是否回落本地渲染；
 * 不允许"没取到号却返回成功"——面单是签收旁挂产物，宁可不带渠道号也不能造号。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
public class WaybillCreateResult {

    private boolean success;

    /** 实际出手的渠道 code（LOCAL_RENDER / COURIER_100 …） */
    private String providerCode;

    /** 渠道单号；本地渲染时等于内部单号 */
    private String waybillNo;

    /** 失败原因（成功时为 null） */
    private String reason;

    public static WaybillCreateResult ok(String providerCode, String waybillNo) {
        WaybillCreateResult r = new WaybillCreateResult();
        r.setSuccess(true);
        r.setProviderCode(providerCode);
        r.setWaybillNo(waybillNo);
        return r;
    }

    /** 本地渲染：不向渠道取号，直接沿用内部单号 */
    public static WaybillCreateResult local(String waybillNo) {
        return ok("LOCAL_RENDER", waybillNo);
    }

    public static WaybillCreateResult fail(String providerCode, String reason) {
        WaybillCreateResult r = new WaybillCreateResult();
        r.setSuccess(false);
        r.setProviderCode(providerCode);
        r.setReason(reason);
        return r;
    }
}
