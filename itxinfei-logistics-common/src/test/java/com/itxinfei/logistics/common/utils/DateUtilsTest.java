package com.itxinfei.logistics.common.utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 时区换算单测：上海↔UTC 往返一致、null 透传、跨日边界。
 */
@DisplayName("时区换算")
class DateUtilsTest {

    @Test
    @DisplayName("shanghaiToUTC：东八区减 8 小时，null 透传")
    void testShanghaiToUtc() {
        assertEquals(LocalDateTime.of(2026, 12, 13, 2, 0),
                DateUtils.shanghaiToUTC(LocalDateTime.of(2026, 12, 13, 10, 0)));
        // 跨日
        assertEquals(LocalDateTime.of(2026, 12, 12, 21, 0),
                DateUtils.shanghaiToUTC(LocalDateTime.of(2026, 12, 13, 5, 0)));
        assertNull(DateUtils.shanghaiToUTC(null));
    }

    @Test
    @DisplayName("utcToShanghai：UTC 加 8 小时，与 shanghaiToUTC 互逆")
    void testUtcToShanghai() {
        LocalDateTime sh = LocalDateTime.of(2026, 12, 13, 10, 0);
        assertEquals(sh, DateUtils.utcToShanghai(DateUtils.shanghaiToUTC(sh)));
        assertEquals(LocalDateTime.of(2026, 12, 13, 10, 0),
                DateUtils.utcToShanghai(LocalDateTime.of(2026, 12, 13, 2, 0)));
        assertNull(DateUtils.utcToShanghai(null));
    }

    @Test
    @DisplayName("getUTCTime（废弃兼容）等价于 shanghaiToUTC")
    void testGetUtcTimeAlias() {
        assertEquals(DateUtils.shanghaiToUTC(LocalDateTime.of(2026, 12, 13, 10, 0)),
                DateUtils.getUTCTime(LocalDateTime.of(2026, 12, 13, 10, 0)));
    }
}
