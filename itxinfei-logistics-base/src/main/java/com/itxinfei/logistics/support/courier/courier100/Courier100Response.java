package com.itxinfei.logistics.support.courier.courier100;

/**
 * 快递 100 下单接口的响应（只保留调用方会用到的字段）。
 *
 * <p>官方返回：{@code {code, success, message, time, data:{kuaidinum, childNum, label, taskId, ...}}}，
 * 其中 {@code data} 各家快递公司字段不完全一致，本对象只取单号与子单号。</p>
 *
 * @param success       官方 success 标记
 * @param code          官方返回码（200 成功；30002 签名失败；30003 账号错误；30004 余额不足…）
 * @param message       官方描述
 * @param waybillNo     主单号（data.kuaidinum，失败时为 null）
 * @param childWaybillNo 子单号（data.childNum，多个时逗号分隔）
 * @param raw           原始响应（排障用，写日志前请截断）
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public record Courier100Response(boolean success, int code, String message,
                                 String waybillNo, String childWaybillNo, String raw) {

    /** 成功口径：官方 success=true 且拿到主单号——缺单号一律按失败处理 */
    public boolean gotWaybillNo() {
        return success && waybillNo != null && !waybillNo.isBlank();
    }

    public String describe() {
        return "快递100 返回 code=" + code + ", message=" + message;
    }
}
