package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 客服工单状态（C19，《C19落地方案》D2）。
 *
 * <p>PENDING(1) 待受理 → PROCESSING(2) 处理中 → RESOLVED(3) 已解决 → CLOSED(4) 已关闭；
 * PENDING(1) → CANCELLED(5) 已取消（仅未受理可撤）。CLOSED(4) / CANCELLED(5) 为终态。</p>
 *
 * <p>流转由 {@code StateTransitionValidator#validateComplaintTransition} 统一校验，
 * 禁止在任何业务模块另建状态机（与 {@link ExceptionClaimStatus} 同纪律）。</p>
 *
 * @author itxinfei
 * @since 2026-12-22
 */
public enum ComplaintStatus {

    PENDING(1, "待受理"),
    PROCESSING(2, "处理中"),
    RESOLVED(3, "已解决"),
    CLOSED(4, "已关闭"),
    CANCELLED(5, "已取消");

    private final Integer code;
    private final String name;

    ComplaintStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public Integer getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    private static final Map<Integer, ComplaintStatus> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(ComplaintStatus::getCode, Function.identity()));

    /**
     * 按 code 反查，未命中返回 null（调用方自行判空，禁止拿 null 当状态用）
     */
    public static ComplaintStatus lookup(Integer code) {
        return code == null ? null : CACHE.get(code);
    }
}
