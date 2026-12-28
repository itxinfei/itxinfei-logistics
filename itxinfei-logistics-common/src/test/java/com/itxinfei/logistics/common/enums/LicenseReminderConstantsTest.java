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
    @DisplayName("提醒处理状态：待处理/已提醒/已处理/换证在途 = 0/1/2/3（Q-X40）")
    void testReminderStatuses() {
        assertEquals(0, LicenseReminderStatus.PENDING);
        assertEquals(1, LicenseReminderStatus.REMINDED);
        assertEquals(2, LicenseReminderStatus.HANDLED);
        assertEquals(3, LicenseReminderStatus.RENEWING);
    }

    @Test
    @DisplayName("证照类型常量与 base_license_reminder.license_type 六种取值一致（Q-X40 豁免键）")
    void testLicenseTypes() {
        assertEquals("行驶证", LicenseTypes.VEHICLE_LICENSE);
        assertEquals("检验有效期", LicenseTypes.INSPECTION_VALIDITY);
        assertEquals("强制报废", LicenseTypes.MANDATORY_SCRAP);
        assertEquals("道路运输证", LicenseTypes.TRANSPORT_CERTIFICATE);
        assertEquals("驾驶证", LicenseTypes.DRIVER_LICENSE);
        assertEquals("从业资格证", LicenseTypes.QUALIFICATION_CERTIFICATE);
        assertEquals(1, LicenseTypes.SOURCE_VEHICLE);
        assertEquals(2, LicenseTypes.SOURCE_DRIVER);
    }
}
