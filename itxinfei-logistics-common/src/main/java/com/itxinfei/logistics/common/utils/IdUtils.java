package com.itxinfei.logistics.common.utils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 外部字符串 / JSON 值安全转 Long 的统一入口。
 *
 * <p>红线要求：外部入参转 Long 一律走本类，禁止裸 {@code Long.valueOf} / {@code Long.parseLong}——
 * 非法输入返回 {@code null} 或跳过，由调用方决定业务提示，不得抛 NumberFormatException 让接口直接 500。</p>
 *
 * <p>适用：控制器/@RequestBody Map、Excel 行、内部 Feign DTO 字符串 id 等外部来源；
 * 数据库实体主键、枚举数值等可信来源不需要。</p>
 */
public final class IdUtils {

    private IdUtils() {
    }

    /** 字符串转 Long；null / 空白 / 非数字返回 null。 */
    public static Long parseOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** JSON 值（Number / 字符串）转 Long；不可解析返回 null。 */
    public static Long parseOrNull(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return parseOrNull(String.valueOf(value));
    }

    /** 集合逐项安全转换，跳过不可解析项；null / 空集合返回空列表。 */
    public static List<Long> parseList(Collection<?> values) {
        List<Long> result = new ArrayList<>();
        if (values == null) {
            return result;
        }
        for (Object value : values) {
            Long id = parseOrNull(value);
            if (id != null) {
                result.add(id);
            }
        }
        return result;
    }
}
