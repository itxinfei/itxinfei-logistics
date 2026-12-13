package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 理赔责任方（EXC-01，卡 B /《07》§11.8）。
 *
 * <p>枚举真源《07》§11.8：司机 / 快递员 / 网点 / 承运商 / 客户；
 * 旧"平台"口径已被网点 STATION 取代（2026-10-27 对齐）。</p>
 *
 * <p>落库 {@code oms_exception_claim.responsible_party}（VARCHAR(16)，存 {@link #name()}）。</p>
 */
public enum ResponsibleParty {

    DRIVER("司机"),
    COURIER("快递员"),
    STATION("网点"),
    CARRIER("承运商"),
    CUSTOMER("客户");

    private final String label;

    ResponsibleParty(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    private static final Map<String, ResponsibleParty> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    /**
     * 按枚举名反查（忽略大小写与首尾空白），未命中返回 null
     */
    public static ResponsibleParty lookup(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return CACHE.get(code.trim().toUpperCase());
    }

    /**
     * 校验责任方取值是否合法
     */
    public static boolean isValid(String code) {
        return lookup(code) != null;
    }
}
