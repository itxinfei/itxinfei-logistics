package com.itxinfei.logistics.support.courier.model;

import lombok.Data;

/**
 * 到件短信结果（111《111》§SPEC-2.1，接口里的可选能力）。
 *
 * <p>默认实现返回 {@link #skip(String)}：不走渠道短信时是"主动跳过"，不是"发送失败"。
 * 短信本身属外部通道，按 2026-12-15 口径不默认开启。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
public class SmsResult {

    private boolean success;

    /** true=该渠道本轮不发送（配置关闭或渠道不支持），不算失败 */
    private boolean skipped;

    private String reason;

    public static SmsResult skip(String reason) {
        SmsResult r = new SmsResult();
        r.setSkipped(true);
        r.setReason(reason);
        return r;
    }
}
