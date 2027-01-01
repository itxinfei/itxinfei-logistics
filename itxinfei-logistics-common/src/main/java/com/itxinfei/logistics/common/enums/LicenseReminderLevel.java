package com.itxinfei.logistics.common.enums;

/**
 * 证照到期预警档位（《07》§11.9 / 卡 A，D-37 口径）。
 *
 * <p>阈值天数配置化（{@code itxinfei-logistics.license-reminder.threshold-days}），禁硬编码；
 * 本常量仅表示"已过期"这一特殊档与默认三档语义。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
public final class LicenseReminderLevel {

    /** 已过期 */
    public static final int EXPIRED = 0;

    /** 剩余 ≤ 7 天 */
    public static final int D7 = 7;

    /** 剩余 ≤ 15 天 */
    public static final int D15 = 15;

    /** 剩余 ≤ 30 天 */
    public static final int D30 = 30;

    private LicenseReminderLevel() {
    }
}
