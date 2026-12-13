package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 理赔异常类型（EXC-01，卡 B /《55》§6.10① 异常类型化）。
 *
 * <p>取值与一线上报的 netty {@code ExceptionType} 完全对齐（破损/拒收/地址错误/车辆故障/货物损失/延误/其他），
 * 保证"上报类型 → 理赔类型"同源，不新增第二套分类；
 * oms 不依赖 netty 模块，故在此独立定义同值域枚举。</p>
 */
public enum ExceptionClaimType {

    GOODS_DAMAGED("货物破损"),
    REJECTED("客户拒收"),
    ADDRESS_ERROR("地址错误"),
    VEHICLE_BREAKDOWN("车辆故障"),
    CARGO_LOSS("货物损失"),
    DELAY("延误"),
    OTHER("其他异常");

    private final String label;

    ExceptionClaimType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    private static final Map<String, ExceptionClaimType> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    /**
     * 按枚举名反查（忽略大小写与首尾空白），未命中返回 null
     */
    public static ExceptionClaimType lookup(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return CACHE.get(code.trim().toUpperCase());
    }

    /**
     * 校验异常类型取值是否合法
     */
    public static boolean isValid(String code) {
        return lookup(code) != null;
    }
}
