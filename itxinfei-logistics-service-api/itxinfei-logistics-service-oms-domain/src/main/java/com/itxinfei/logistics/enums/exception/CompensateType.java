package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 理赔赔付方式（EXC-01，卡 B /《07》§11.8）。
 *
 * <p>🔴 赔付不入支付通道：本期只做记账与状态推进，不做打款（卡 B「不做什么」）。</p>
 *
 * <p>落库 {@code oms_exception_claim.compensate_type}（VARCHAR(32)，存 {@link #name()}）。</p>
 */
public enum CompensateType {

    /** 运费减免：在结算/账单侧登记抵扣口径（金额调整口径随 C4 批次再定） */
    FREIGHT_DEDUCTION("运费减免"),

    /** 线下转账登记：只登记转账事实，不触发任何支付通道 */
    OFFLINE_TRANSFER("线下转账登记");

    private final String label;

    CompensateType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    private static final Map<String, CompensateType> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(Enum::name, Function.identity()));

    /**
     * 按枚举名反查（忽略大小写与首尾空白），未命中返回 null
     */
    public static CompensateType lookup(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        return CACHE.get(code.trim().toUpperCase());
    }

    /**
     * 校验赔付方式取值是否合法
     */
    public static boolean isValid(String code) {
        return lookup(code) != null;
    }
}
