package com.itxinfei.logistics.enums.loadplan;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 配载方案来源（《77》§7.2）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public enum LoadPlanSource implements BaseStatusEnum<Integer, String> {

    /**
     * 自动调度生成
     */
    AUTO_DISPATCH(1, "自动调度"),

    /**
     * 人工调度确认
     */
    MANUAL(2, "人工调度");

    private final Integer code;
    private final String value;

    LoadPlanSource(Integer code, String value) {
        this.code = code;
        this.value = value;
    }

    @Override
    public Integer getCode() {
        return code;
    }

    @Override
    public String getValue() {
        return value;
    }

    public static LoadPlanSource lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (LoadPlanSource s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
