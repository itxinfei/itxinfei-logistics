package com.itxinfei.logistics.enums.finance;

import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 运费审批单状态（《79》卡 H-4 / 《76》C12 POD-08 运费审批流，FR-104）。
 *
 * <p>为什么单开一张审批单而不是给账单加状态：审批是"对已生成账单的付款申请"，与账单自身
 * 对账状态（待确认/已确认/已核销/作废/争议）是两条正交的轴——账单可以被核销，同时审批单还在等批；
 * 混进 oms_freight_bill.status 会把两个状态机搅在一起，且无法留多轮申请痕迹。</p>
 *
 * <p>🔴 D-27 约束（2026-10-27 用户定）：<b>审批通过 ≠ 打款</b>。本状态机只管内部记账与留痕，
 * 通过后不触发任何支付动作，后续打款仍走 POD-05 结算与支付渠道（支付侧保持挂起）。</p>
 *
 * <p>流转（唯一真源 {@code StateTransitionValidator#validateFreightApprovalTransition}）：
 * SUBMITTED(0) 待审批 → APPROVED(1) 已通过 / REJECTED(2) 已驳回 / WITHDRAWN(3) 已撤回；
 * 1/2/3 均为终态，禁止回退（重复申请请新开一单，历史才可审计）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-16
 */
public enum FreightApprovalStatus {

    SUBMITTED(0, "待审批"),
    APPROVED(1, "已通过"),
    REJECTED(2, "已驳回"),
    WITHDRAWN(3, "已撤回");

    private final Integer code;
    private final String name;

    FreightApprovalStatus(Integer code, String name) {
        this.code = code;
        this.name = name;
    }

    public Integer getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    private static final Map<Integer, FreightApprovalStatus> CACHE =
            Arrays.stream(values()).collect(Collectors.toMap(FreightApprovalStatus::getCode, Function.identity()));

    /**
     * 按 code 反查，未命中返回 null（调用方自行判空，禁止拿 null 当状态用）
     */
    public static FreightApprovalStatus lookup(Integer code) {
        return code == null ? null : CACHE.get(code);
    }
}
