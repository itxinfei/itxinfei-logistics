package com.itxinfei.logistics.enums.loadplan;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 配载扫码事件类型（《77》§6.3 / §7.4）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public enum LoadScanEventType implements BaseStatusEnum<Integer, String> {

    /**
     * 装车
     */
    LOAD(1, "装车"),

    /**
     * 卸车
     */
    UNLOAD(2, "卸车"),

    /**
     * 封签
     */
    SEAL(3, "封签"),

    /**
     * 解封
     */
    UNSEAL(4, "解封"),

    /**
     * 异常
     */
    EXCEPTION(5, "异常");

    private final Integer code;
    private final String value;

    LoadScanEventType(Integer code, String value) {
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

    public static LoadScanEventType lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (LoadScanEventType s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
