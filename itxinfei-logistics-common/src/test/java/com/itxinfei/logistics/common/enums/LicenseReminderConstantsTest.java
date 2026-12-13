package com.itxinfei.logistics.common.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 证照到期预警档位与提醒处理状态常量单测（《07》§11.9 / D-37 口径）。
 */
@DisplayName("证照预警常量")
class LicenseReminderConstantsTest {

    @Test
    @DisplayName("预警档位阈值：已过期=0、D7/D15/D30")
    void testReminderLevels() {
        assertEquals(0, LicenseReminderLevel.EXPIRED);
        assertEquals(7, LicenseReminderLevel.D7);
        assertEquals(15, LicenseReminderLevel.D15);
        assertEquals(30, LicenseReminderLevel.D30);
    }

    @Test
    @DisplayName("提醒处理状态：待处理/已提醒/已处理 = 0/1/2")
    void testReminderStatuses() {
        assertEquals(0, LicenseReminderStatus.PENDING);
        assertEquals(1, LicenseReminderStatus.REMINDED);
        assertEquals(2, LicenseReminderStatus.HANDLED);
    }
}
