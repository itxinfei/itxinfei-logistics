package com.itxinfei.logistics.common.utils;

import java.util.ArrayList;
import java.util.List;

/**
 * DTO 边界 ID 转换的唯一实现（R-base-016）。
 *
 * <p>历史：base/netty/oms/user 各自维护一份同包同类 {@code IdConverter}，
 * 语义重复且随时间漂移（netty 缺 Integer 系方法、user 缺 toIntegerList）。
 * 现全部收口到本类：四份旧 {@code IdConverter} 仅保留为委托薄壳（调用点零改动），
 * 本方法是唯一语义来源，内部复用 {@link IdUtils} 做字符串→Long 的安全解析。</p>
 *
 * <p>与 {@link IdUtils} 的分工：</p>
 * <ul>
 *   <li>{@link IdUtils} 面向<b>外部入参</b>（含非法值返回 null/跳过），
 *       列表方法 {@code parseList(null)} 返回<b>空列表</b>——适用于「总是传集合」的场景；</li>
 *   <li>本类面向<b>共享 Feign DTO ↔ 实体主键</b>的边界转换，
 *       列表方法 {@code toLongList(null)} 返回 <b>null</b>——保持「不加 IN 条件」语义，
 *       调用方靠 null 判断是否拼接查询条件。</li>
 * </ul>
 *
 * <p>新代码请直接使用本类；{@code IdConverter} 仅为存量调用点保留。</p>
 */
public final class BoundaryIdConverter {

    private BoundaryIdConverter() {
    }

    /**
     * String ID → Long，空白或非法时返回 null
     */
    public static Long toLong(String id) {
        return IdUtils.parseOrNull(id);
    }

    /**
     * Long ID → String，null 安全
     */
    public static String toStr(Long id) {
        return id == null ? null : id.toString();
    }

    /**
     * String → Integer（行政区域 areaId 等），空白或非法时返回 null
     */
    public static Integer toInteger(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * String ID 列表 → Long 列表；入参为 null 时返回 null（保持"不加 in 条件"语义），非法元素剔除
     */
    public static List<Long> toLongList(List<String> ids) {
        if (ids == null) {
            return null;
        }
        List<Long> result = new ArrayList<>(ids.size());
        for (String id : ids) {
            Long converted = toLong(id);
            if (converted != null) {
                result.add(converted);
            }
        }
        return result;
    }

    /**
     * Long ID 列表 → String 列表；入参为 null 时返回 null
     */
    public static List<String> toStrList(List<Long> ids) {
        if (ids == null) {
            return null;
        }
        List<String> result = new ArrayList<>(ids.size());
        for (Long id : ids) {
            result.add(toStr(id));
        }
        return result;
    }

    /**
     * String 列表 → Integer 列表；入参为 null 时返回 null
     */
    public static List<Integer> toIntegerList(List<String> values) {
        if (values == null) {
            return null;
        }
        List<Integer> result = new ArrayList<>(values.size());
        for (String value : values) {
            Integer converted = toInteger(value);
            if (converted != null) {
                result.add(converted);
            }
        }
        return result;
    }
}
