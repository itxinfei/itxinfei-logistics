package com.itxinfei.logistics.common.enums;

/**
 * 证照到期提醒处理状态（《07》§11.9）。
 *
 * @author itxinfei
 * @since 2026-12-09
 */
public final class LicenseReminderStatus {

    /** 待处理 */
    public static final int PENDING = 0;

    /** 已提醒 */
    public static final int REMINDED = 1;

    /** 已处理（换证登记新日期后自动消警，或人工标记） */
    public static final int HANDLED = 2;

    private LicenseReminderStatus() {
    }
}
