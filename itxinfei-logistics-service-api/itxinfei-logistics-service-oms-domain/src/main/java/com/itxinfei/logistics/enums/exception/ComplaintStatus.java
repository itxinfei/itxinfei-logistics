package com.itxinfei.logistics.enums.exception;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 客服工单状态（C19，《86》§7.3 用户拍板 6 态重做，2026-12-26 落地）。
 *
 * <p>SUBMITTED(1) 已提交 → ACCEPTED(2) 已受理 → FAULT_CONFIRMED(3) 已定责
 * → COMPENSATED(4) 已赔付 → CLOSED(5) 已关闭；SUBMITTED/ACCEPTED 可 → REJECTED(6) 已驳回。
 * CLOSED(5) / REJECTED(6) 为终态。</p>
 *
 * <p>旧 5 态别名常量仅作过渡兼容，值已按《86》§7.3 映射：PENDING→SUBMITTED、
 * PROCESSING→ACCEPTED、RESOLVED→FAULT_CONFIRMED、CLOSED→CLOSED(5)、CANCELLED→REJECTED(6)。
 * 流转由 {@code StateTransitionValidator#validateComplaintTransition} 统一校验，
 * 禁止在任何业务模块另建状态机（与 {@link ExceptionClaimStatus} 同纪律）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-22
 */
public enum ComplaintStatus {

    SUBMITTED(1, "已提交"),
    ACCEPTED(2, "已受理"),
    FAULT_CONFIRMED(3, "已定责"),
    COMPENSATED(4, "已赔付"),
    CLOSED(5, "已关闭"),
    REJECTED(6, "已驳回");

    /** 旧 5 态兼容别名（过渡期用，新代码请直接使用 6 态名） */
    public static final ComplaintStatus PENDING = SUBMITTED;
    public static final ComplaintStatus PROCESSING = ACCEPTED;
    public static final ComplaintStatus RESOLVED = FAULT_CONFIRMED;
    public static final ComplaintStatus CANCELLED = REJECTED;

    /** 未结状态（SLA 监控与超期筛选共用） */
    public static final List<Integer> OPEN_CODES =
            List.of(SUBMITTED.code, ACCEPTED.code, FAULT_CONFIRMED.code, COMPENSATED.code);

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
