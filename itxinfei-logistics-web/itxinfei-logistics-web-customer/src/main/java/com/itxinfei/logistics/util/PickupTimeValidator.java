package com.itxinfei.logistics.util;

import com.itxinfei.logistics.DTO.CustomerMailingSaveDTO;
import com.itxinfei.logistics.common.exception.XfException;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * C24 取件时段字段契约校验（《133》AC-4）。
 *
 * <p>新契约：{@code pickupStartTime} / {@code pickupEndTime} 两个 {@link LocalTime}（同一天内，
 * 开始必须早于结束，不支持跨天；与 C10 ETA 共用同一「当日上门」时效口径），
 * 旧 {@code pickUpTime} 字符串仅作过渡兼容。</p>
 *
 * <p>校验口径：三个字段全为 null 视为老客户端未传，回落「2 小时后」不断单；
 * 只要任一字段出现（含空串、半空、`start >= end`、`25:00` 等非法值）一律 400。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-26
 */
public final class PickupTimeValidator {

    private static final Pattern RANGE_PATTERN =
            Pattern.compile("^(\\d{2}):(\\d{2})\\s*[-~至]\\s*(\\d{2}):(\\d{2})$");
    private static final Pattern SINGLE_TIME_PATTERN =
            Pattern.compile("^(?:\\d{4}-\\d{2}-\\d{2}\\s+)?(\\d{2}):(\\d{2})$");

    private PickupTimeValidator() {
    }

    /** 解析后的同一天取件时段 */
    public record PickupTimeSlot(LocalTime start, LocalTime end) {
    }

    /**
     * 解析并校验取件时段；三个字段全为 null 返回 null（由调用方按历史口径回退）。
     *
     * @throws XfException 400：空串、半空、非法时刻或开始不早于结束
     */
    public static PickupTimeSlot parse(LocalTime startTime, LocalTime endTime, String legacy) {
        boolean hasNew = startTime != null || endTime != null;
        boolean hasLegacy = legacy != null;
        if (!hasNew && !hasLegacy) {
            return null;
        }
        if (hasNew) {
            if (startTime == null || endTime == null) {
                throw new XfException("取件时段起止时间必须同时填写", 400);
            }
            requireSameDayOrder(startTime, endTime);
            return new PickupTimeSlot(startTime, endTime);
        }
        String text = legacy.trim();
        if (text.isEmpty()) {
            throw new XfException("请选择取件时段", 400);
        }
        Matcher range = RANGE_PATTERN.matcher(text);
        if (range.matches()) {
            LocalTime start = parseTime(range.group(1), range.group(2));
            LocalTime end = parseTime(range.group(3), range.group(4));
            requireSameDayOrder(start, end);
            return new PickupTimeSlot(start, end);
        }
        // 老客户端可能只传单个时刻（如 "2026-10-12 21:30" 或 "21:30"）：
        // 视作最晚上门时刻，起点回退 2 小时（不足 2 小时则从 00:00 起）
        Matcher single = SINGLE_TIME_PATTERN.matcher(text);
        if (single.matches()) {
            LocalTime end = parseTime(single.group(1), single.group(2));
            LocalTime start = end.isAfter(LocalTime.of(2, 0)) ? end.minusHours(2) : LocalTime.MIDNIGHT;
            requireSameDayOrder(start, end);
            return new PickupTimeSlot(start, end);
        }
        throw new XfException("取件时段格式非法，请选择同一天内的起止时间（如 09:00-18:00）", 400);
    }

    /**
     * 旧版取件时间字符串的统一读入口：DTO 字段 pickUpTime 为过渡兼容（@Deprecated），
     * 客户端全部切到 pickupStartTime/pickupEndTime 后，本方法与字段一并删除。
     */
    @SuppressWarnings("deprecation")
    public static String legacyPickUpTime(CustomerMailingSaveDTO entity) {
        return entity.getPickUpTime();
    }

    /** 下单/改单统一入口：先严格校验，再返回当日「结束时刻」作为预计上门时间 */
    public static LocalDateTime resolveEstimatedEnd(CustomerMailingSaveDTO entity) {
        PickupTimeSlot slot = parse(entity.getPickupStartTime(), entity.getPickupEndTime(), legacyPickUpTime(entity));
        if (slot == null) {
            return LocalDateTime.now().plusHours(2);
        }
        return LocalDateTime.now()
                .withHour(slot.end().getHour())
                .withMinute(slot.end().getMinute())
                .withSecond(0)
                .withNano(0);
    }

    private static void requireSameDayOrder(LocalTime start, LocalTime end) {
        if (!start.isBefore(end)) {
            throw new XfException("取件时段开始时间必须早于结束时间（不支持跨天）", 400);
        }
    }

    private static LocalTime parseTime(String hourText, String minuteText) {
        int hour;
        int minute;
        try {
            hour = Integer.parseInt(hourText);
            minute = Integer.parseInt(minuteText);
        } catch (NumberFormatException e) {
            throw new XfException("取件时段格式非法，请使用 HH:mm", 400);
        }
        if (hour > 23 || minute > 59) {
            throw new XfException("取件时段时刻非法（须在 00:00-23:59 之间）", 400);
        }
        return LocalTime.of(hour, minute);
    }
}
