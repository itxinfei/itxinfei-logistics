package com.itxinfei.logistics.enums.loadplan;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 装车/卸车扫码状态（《77》§6.2）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public enum LoadScanStatus implements BaseStatusEnum<Integer, String> {

    /**
     * 待处理
     */
    PENDING(0, "待处理"),

    /**
     * 已扫码
     */
    SCANNED(1, "已扫码"),

    /**
     * 异常
     */
    EXCEPTION(2, "异常"),

    /**
     * 人工豁免
     */
    MANUAL_EXEMPT(3, "人工豁免");

    private final Integer code;
    private final String value;

    LoadScanStatus(Integer code, String value) {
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

    public static LoadScanStatus lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (LoadScanStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
