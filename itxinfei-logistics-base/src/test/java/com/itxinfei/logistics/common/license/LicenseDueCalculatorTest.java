package com.itxinfei.logistics.common.license;

import com.itxinfei.logistics.common.enums.LicenseReminderLevel;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link LicenseDueCalculator} 口径验证（CMP-01 扫描与禁派共用，防两处漂移）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
class LicenseDueCalculatorTest {

    private final LocalDate today = LocalDate.of(2026, 12, 9);

    /** 剩余天数 = 到期日 - 基准日 */
    @Test
    void remainingDays() {
        assertEquals(0L, LicenseDueCalculator.remainingDays(today, today));
        assertEquals(30L, LicenseDueCalculator.remainingDays(LocalDate.of(2027, 1, 8), today));
        assertEquals(-1L, LicenseDueCalculator.remainingDays(LocalDate.of(2026, 12, 8), today));
    }

    /** 已过期（含到期当日 d=0，Q-X37）→ EXPIRED(0) */
    @Test
    void expired() {
        assertEquals(LicenseReminderLevel.EXPIRED,
                LicenseDueCalculator.levelOf(-1, Arrays.asList(7, 15, 30)));
        assertEquals(LicenseReminderLevel.EXPIRED,
                LicenseDueCalculator.levelOf(0, Arrays.asList(7, 15, 30)));
        assertEquals(LicenseReminderLevel.EXPIRED,
                LicenseDueCalculator.levelOf(-365, Collections.emptyList()));
    }

    /** 命中升序阈值中最小的满足档位：1/7/8/15/16/30 分别落 7/7/15/15/30/30 */
    @Test
    void hitThresholds() {
        List<Integer> thresholds = Arrays.asList(7, 15, 30);
        assertEquals(7, LicenseDueCalculator.levelOf(1, thresholds));
        assertEquals(7, LicenseDueCalculator.levelOf(7, thresholds));
        assertEquals(15, LicenseDueCalculator.levelOf(8, thresholds));
        assertEquals(15, LicenseDueCalculator.levelOf(15, thresholds));
        assertEquals(30, LicenseDueCalculator.levelOf(16, thresholds));
        assertEquals(30, LicenseDueCalculator.levelOf(30, thresholds));
    }

    /** 超出所有阈值 → 不提醒；空阈值 → 不提醒 */
    @Test
    void noReminder() {
        assertEquals(LicenseDueCalculator.NO_REMINDER,
                LicenseDueCalculator.levelOf(31, Arrays.asList(7, 15, 30)));
        assertEquals(LicenseDueCalculator.NO_REMINDER,
                LicenseDueCalculator.levelOf(1, Collections.emptyList()));
        assertEquals(LicenseDueCalculator.NO_REMINDER,
                LicenseDueCalculator.levelOf(1, null));
    }

    /** 阈值顺序不敏感（配置可能写成 30,15,7） */
    @Test
    void thresholdOrderInsensitive() {
        assertEquals(7, LicenseDueCalculator.levelOf(5, Arrays.asList(30, 7, 15)));
    }
}
