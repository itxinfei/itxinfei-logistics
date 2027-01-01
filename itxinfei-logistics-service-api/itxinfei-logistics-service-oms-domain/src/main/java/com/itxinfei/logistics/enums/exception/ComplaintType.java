package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 客服工单类型（C19，《C19落地方案》D2）。
 *
 * <p>服务投诉轴，与 {@link ExceptionClaimType}（理赔异常类型：破损/拒收/地址错误…）不同轴，
 * 不复用枚举。其中 {@link #DAMAGE 货物破损} 工单可经 {@code /complaint/{id}/to-claim}
 * 一键转 EXC-01 理赔，并回填 claim_id（见《C19落地方案》D3）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-22
 */
public enum ComplaintType {

    ATTITUDE("服务态度"),
    DELAY("时效延误"),
    INFO_MISMATCH("信息不符"),
    OVERCHARGE("乱收费"),
    LOSS("丢件"),
    DAMAGE("货物破损"),
    OTHER("其他");

    private final String label;

    ComplaintType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    private static final Map<String, ComplaintType> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    /**
     * 按枚举名反查（忽略大小写与首尾空白），未命中返回 null
     */
    public static ComplaintType lookup(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return CACHE.get(code.trim().toUpperCase());
    }

    /**
     * 校验工单类型取值是否合法
     */
    public static boolean isValid(String code) {
        return lookup(code) != null;
    }
}
