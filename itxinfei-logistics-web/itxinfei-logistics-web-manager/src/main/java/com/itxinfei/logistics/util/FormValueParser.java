package com.itxinfei.logistics.util;

import com.itxinfei.logistics.common.exception.XfException;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 管理端表单值解析（BFF 入参 → DTO 字段）。
 *
 * <p>为什么单独收口：油耗/维保这类「Map&lt;String,Object&gt; body」接口此前在控制器内各自实现
 * {@code Integer.valueOf(String.valueOf(v))} / {@code LocalDate.parse(text)} / {@code new BigDecimal(...)}，
 * 前端传脏值（非数字、非法日期）时抛 NFE/DateTimeParseException，落到全局兜底 500；
 * 正确语义是「入参不合法 → 400」。这里统一把解析失败翻译成业务异常，提示到具体字段名。</p>
 *
 * <p>null / 空白一律返回 null（字段可空语义不变）；Number 直接取值，字符串走严格解析。</p>
 */
public final class FormValueParser {

    private FormValueParser() {
    }

    public static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 整数：null/空白→null；非数字抛 400（不再落 500） */
    public static Integer integer(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(text);
        } catch (NumberFormatException e) {
            throw new XfException(field + " 格式不正确，应为整数", 400, e);
        }
    }

    /** 金额/里程等小数：null/空白→null；非法抛 400 */
    public static BigDecimal decimal(Object value, String field) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new XfException(field + " 格式不正确，应为数字", 400, e);
        }
    }

    /** 日期 yyyy-MM-dd：null/空白→null；非法抛 400（与 ReportUtilizationController.parseDate 同口径） */
    public static LocalDate localDate(Object value, String field) {
        String text = str(value);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (Exception e) {
            throw new XfException(field + " 格式不正确，应为 yyyy-MM-dd", 400, e);
        }
    }
}
