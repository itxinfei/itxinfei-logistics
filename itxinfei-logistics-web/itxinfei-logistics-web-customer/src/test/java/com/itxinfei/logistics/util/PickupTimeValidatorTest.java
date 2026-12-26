package com.itxinfei.logistics.util;

import com.itxinfei.logistics.DTO.CustomerMailingSaveDTO;
import com.itxinfei.logistics.common.exception.XfException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * C24 取件时段字段契约单测（《133》AC-4）。
 */
public class PickupTimeValidatorTest {

    @Test
    @DisplayName("合法两段 LocalTime 解析成功且当日 start < end")
    void validLocalTimeSlot() {
        PickupTimeValidator.PickupTimeSlot slot = PickupTimeValidator.parse(
                LocalTime.of(9, 0), LocalTime.of(18, 30), null);
        assertEquals(LocalTime.of(9, 0), slot.start());
        assertEquals(LocalTime.of(18, 30), slot.end());
    }

    @Test
    @DisplayName("旧字符串过渡：HH:mm-HH:mm 与单时刻均不断单")
    void legacyStringCompatible() {
        PickupTimeValidator.PickupTimeSlot range = PickupTimeValidator.parse(null, null, "09:00-18:00");
        assertEquals(LocalTime.of(9, 0), range.start());
        assertEquals(LocalTime.of(18, 0), range.end());

        PickupTimeValidator.PickupTimeSlot single = PickupTimeValidator.parse(null, null, "2026-10-12 21:30");
        assertEquals(LocalTime.of(19, 30), single.start());
        assertEquals(LocalTime.of(21, 30), single.end());

        // 不足 2 小时从 00:00 起，保证同一天 start < end
        PickupTimeValidator.PickupTimeSlot early = PickupTimeValidator.parse(null, null, "00:30");
        assertEquals(LocalTime.MIDNIGHT, early.start());
        assertEquals(LocalTime.of(0, 30), early.end());
    }

    @Test
    @DisplayName("start >= end、跨天、非法时刻 25:00 一律 400")
    void invalidSlotsRejected() {
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(LocalTime.of(18, 0), LocalTime.of(9, 0), null)).getCode());
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(LocalTime.of(9, 0), LocalTime.of(9, 0), null)).getCode());
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(null, null, "25:00-26:00")).getCode());
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(null, null, "18:00-09:00")).getCode());
    }

    @Test
    @DisplayName("空串、半空、格式非法一律 400")
    void emptyOrMalformedRejected() {
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(LocalTime.of(9, 0), null, null)).getCode());
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(null, null, "")).getCode());
        assertEquals(400, assertThrows(XfException.class,
                () -> PickupTimeValidator.parse(null, null, "09:00-18")).getCode());
    }

    @Test
    @DisplayName("三个字段全未传视为老客户端未选，回落 2 小时后不断单")
    void allAbsentFallback() {
        CustomerMailingSaveDTO dto = new CustomerMailingSaveDTO();
        assertNull(PickupTimeValidator.parse(null, null, null));
        LocalDateTime expectedMin = LocalDateTime.now().plusHours(2).minusMinutes(1);
        assertTrue(PickupTimeValidator.resolveEstimatedEnd(dto).isAfter(expectedMin));
    }

    @Test
    @DisplayName("resolveEstimatedEnd 返回当日结束时刻（预计上门时间）")
    void resolveEstimatedEndUsesSlotEnd() {
        CustomerMailingSaveDTO dto = new CustomerMailingSaveDTO();
        dto.setPickupStartTime(LocalTime.of(9, 0));
        dto.setPickupEndTime(LocalTime.of(18, 30));
        LocalDateTime resolved = PickupTimeValidator.resolveEstimatedEnd(dto);
        assertNotNull(resolved);
        assertEquals(18, resolved.getHour());
        assertEquals(30, resolved.getMinute());
    }
}
