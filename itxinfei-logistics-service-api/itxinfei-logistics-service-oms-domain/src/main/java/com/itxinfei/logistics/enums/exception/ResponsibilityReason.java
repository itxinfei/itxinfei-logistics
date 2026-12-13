package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 定责理由（EXC-01，卡 B /《07》§11.8）。
 *
 * <p>纪律：定责理由禁自由文本（对齐 FR-75 留痕纪律），必须取本白名单；
 * 取值与一线上报的异常类型（netty {@code ExceptionType}）对齐——
 * 定责理由即"本次判定由哪类异常导致"，便于与异常上报、绩效统计同源。</p>
 *
 * <p>落库 {@code oms_exception_claim.responsibility_reason}（VARCHAR(32)，存 {@link #name()}）。</p>
 */
public enum ResponsibilityReason {

    GOODS_DAMAGED("货物破损"),
    CARGO_LOSS("货物丢失/损失"),
    DELAY("延误"),
    ADDRESS_ERROR("地址错误/无法联系"),
    VEHICLE_BREAKDOWN("车辆故障"),
    REJECTED("客户拒收"),
    OTHER("其他");

    private final String label;

    ResponsibilityReason(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    private static final Map<String, ResponsibilityReason> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    /**
     * 按枚举名反查（忽略大小写与首尾空白），未命中返回 null
     */
    public static ResponsibilityReason lookup(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return CACHE.get(code.trim().toUpperCase());
    }

    /**
     * 校验定责理由取值是否合法
     */
    public static boolean isValid(String code) {
        return lookup(code) != null;
    }
}
