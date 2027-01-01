package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 异常理赔状态（EXC-01，卡 B）。
 *
 * <p>枚举真源《07》§11.8：REGISTERED(1) 登记 → RESPONSIBILITY_CONFIRMED(2) 已定责 → COMPENSATED(3) 已赔付；
 * CANCELLED(4) 已取消（仅登记态可取消）。流转由 {@code StateTransitionValidator} 统一校验，禁止另建状态机。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-13
 */
public enum ExceptionClaimStatus {

    REGISTERED(1, "登记"),
    RESPONSIBILITY_CONFIRMED(2, "已定责"),
    COMPENSATED(3, "已赔付"),
    CANCELLED(4, "已取消");

    private final Integer code;
    private final String name;

    ExceptionClaimStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public Integer getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    private static final Map<Integer, ExceptionClaimStatus> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(ExceptionClaimStatus::getCode, Function.identity()));

    /**
     * 按 code 反查，未命中返回 null（调用方自行判空，禁止拿 null 当状态用）
     */
    public static ExceptionClaimStatus lookup(Integer code) {
        return code == null ? null : CACHE.get(code);
    }
}
