package com.itxinfei.logistics.controller.support;

import com.itxinfei.logistics.common.utils.BoundaryIdConverter;

import java.util.List;

/**
 * Controller / Converter 层 ID 类型转换工具（R-base-016 兼容薄壳）。
 *
 * <p>对外 Feign DTO（itxinfei-logistics-service-user-domain）仍使用 String 类型 ID，
 * 而 member_ 新表实体已改为雪花 Long 主键。</p>
 *
 * <p>唯一语义已收口到 common 的 {@link BoundaryIdConverter}（内部复用 IdUtils）；
 * 本模块此前单独维护一份且缺 toIntegerList，现统一为同一套 6 个方法。
 * 本类保留原签名委托调用，存量调用点零改动；<b>新代码请直接使用 BoundaryIdConverter</b>。</p>
 */
public final class IdConverter {

    private IdConverter() {
    }

    /**
     * String ID → Long，空白或非法时返回 null
     */
    public static Long toLong(String id) {
        return BoundaryIdConverter.toLong(id);
    }

    /**
     * Long ID → String，null 安全
     */
    public static String toStr(Long id) {
        return BoundaryIdConverter.toStr(id);
    }

    /**
     * String → Integer，空白或非法时返回 null
     */
    public static Integer toInteger(String value) {
        return BoundaryIdConverter.toInteger(value);
    }

    /**
     * String ID 列表 → Long 列表；入参为 null 时返回 null（保持"不加 in 条件"语义），非法元素剔除
     */
    public static List<Long> toLongList(List<String> ids) {
        return BoundaryIdConverter.toLongList(ids);
    }

    /**
     * Long ID 列表 → String 列表；入参为 null 时返回 null
     */
    public static List<String> toStrList(List<Long> ids) {
        return BoundaryIdConverter.toStrList(ids);
    }

    /**
     * String 列表 → Integer 列表；入参为 null 时返回 null
     */
    public static List<Integer> toIntegerList(List<String> values) {
        return BoundaryIdConverter.toIntegerList(values);
    }
}
