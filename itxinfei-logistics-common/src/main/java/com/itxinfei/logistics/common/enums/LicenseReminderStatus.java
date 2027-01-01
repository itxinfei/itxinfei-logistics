package com.itxinfei.logistics.common.enums;

/**
 * 证照到期提醒处理状态（《07》§11.9）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
public final class LicenseReminderStatus {

    /** 待处理 */
    public static final int PENDING = 0;

    /** 已提醒 */
    public static final int REMINDED = 1;

    /** 已处理（换证登记新日期后自动消警，或人工标记） */
    public static final int HANDLED = 2;

    /**
     * 换证在途（临时态，2026-12-26 拍板 Q-X40）
     *
     * <p>司机提交换证申请（受理凭证/审批单号）后进入：禁派校验对该证照放行，只保留临期与超期提醒；
     * <strong>超过原到期日仍未补录新证则回退 {@code EXPIRED} 并恢复禁派</strong>
     * （时间边界由派车侧 {@code LoadCapacityCalculator} 单点判定，见《81》§SPEC 交付物第 3 条）。</p>
     */
    public static final int RENEWING = 3;

    private LicenseReminderStatus() {
    }
}
