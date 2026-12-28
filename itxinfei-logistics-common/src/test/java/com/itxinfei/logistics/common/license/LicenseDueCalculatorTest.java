package com.itxinfei.logistics.common.license;

import com.itxinfei.logistics.common.enums.LicenseReminderLevel;
import com.itxinfei.logistics.common.license.LicenseDueCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 证照剩余天数与预警档位单测：负数过期、阈值命中（乱序输入不敏感）、不提醒返回 -1。
 */
@DisplayName("证照到期计算")
class LicenseDueCalculatorTest {

    private final LocalDate today = LocalDate.of(2026, 12, 13);

    @Test
    @DisplayName("remainingDays = 到期日 - 基准日，可正可负可零")
    void testRemainingDays() {
        assertEquals(7, LicenseDueCalculator.remainingDays(today.plusDays(7), today));
        assertEquals(0, LicenseDueCalculator.remainingDays(today, today));
        assertEquals(-1, LicenseDueCalculator.remainingDays(today.minusDays(1), today));
    }

    @Test
    @DisplayName("d≤0（含到期当日，Q-X37）→ EXPIRED(0)")
    void testExpired() {
        assertEquals(LicenseReminderLevel.EXPIRED,
                LicenseDueCalculator.levelOf(-5, List.of(7, 15, 30)));
        assertEquals(LicenseReminderLevel.EXPIRED,
                LicenseDueCalculator.levelOf(0, List.of(7, 15, 30)));
    }

    @Test
    @DisplayName("阈值乱序传入不影响命中；d 取满足条件的最小阈值")
    void testThresholdHitIgnoresOrder() {
        List<Integer> shuffled = List.of(30, 7, 15);
        assertEquals(7, LicenseDueCalculator.levelOf(1, shuffled));
        assertEquals(7, LicenseDueCalculator.levelOf(7, shuffled));
        assertEquals(15, LicenseDueCalculator.levelOf(8, shuffled));
        assertEquals(15, LicenseDueCalculator.levelOf(15, shuffled));
        assertEquals(30, LicenseDueCalculator.levelOf(16, shuffled));
        assertEquals(30, LicenseDueCalculator.levelOf(30, shuffled));
    }

    @Test
    @DisplayName("超过所有阈值或阈值为空 → NO_REMINDER(-1)")
    void testNoReminder() {
        assertEquals(LicenseDueCalculator.NO_REMINDER,
                LicenseDueCalculator.levelOf(31, List.of(7, 15, 30)));
        assertEquals(LicenseDueCalculator.NO_REMINDER,
                LicenseDueCalculator.levelOf(99, List.of()));
        assertEquals(LicenseDueCalculator.NO_REMINDER,
                LicenseDueCalculator.levelOf(99, null));
    }
}
