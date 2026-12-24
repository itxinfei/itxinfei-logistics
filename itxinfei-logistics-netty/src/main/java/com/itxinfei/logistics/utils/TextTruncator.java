package com.itxinfei.logistics.utils;

/**
 * 文本按列长度截断（netty 域唯一实现，避免同一条口径在多处各写一份）。
 *
 * <p>R-netty-020：早期实现按 {@code char} 截断（{@code substring(0, maxLength)}），
 * emoji 等补充平面字符占两个 char，会被从中间劈开产生乱码。统一改为按 code point 计长截断。</p>
 *
 * <p>调用方：{@code GpsAlertService}（告警内容）、{@code AlarmController}（处置说明、上报备注）。</p>
 */
public final class TextTruncator {

    private TextTruncator() {
    }

    /**
     * 按最大 code point 数截断字符串。
     *
     * @param value     原始字符串，可为 null
     * @param maxLength 最大长度（code point 数，需 &gt;= 0）
     * @return 原串（未超长时）或截断后的串；入参 null 返回 null
     */
    public static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.codePointCount(0, value.length()) <= maxLength
                ? value : value.substring(0, value.offsetByCodePoints(0, maxLength));
    }
}
