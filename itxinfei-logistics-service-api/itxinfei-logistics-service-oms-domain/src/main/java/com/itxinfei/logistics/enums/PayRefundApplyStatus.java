package com.itxinfei.logistics.enums;

/**
 * 退款申请单状态枚举（PAY-03 两级审批登记态，《137》§四）
 *
 * <p>两级审批、两状态位：1 待初审 → 2 待终审 → 3 审批通过（待登记线下退款）→ 6 已完成；
 * 4 已驳回 / 5 已作废为终态。流转图唯一真源＝itxinfei-logistics-service-state
 * {@code StateTransitionValidator#PAY_REFUND_APPLY_TRANSITIONS}，禁止在业务代码里另写状态判断。</p>
 *
 * <p>登记态口径（D-65 + Q-X46）：真实支付渠道挂起，本枚举只描述线下登记流程，
 * 不代表资金已原路退回。</p>
 */
public enum PayRefundApplyStatus {

    /** 待初审 */
    PENDING_FIRST(1, "待初审"),

    /** 待终审 */
    PENDING_FINAL(2, "待终审"),

    /** 审批通过（终审已过，待登记线下退款） */
    APPROVED(3, "审批通过"),

    /** 已驳回（终态） */
    REJECTED(4, "已驳回"),

    /** 已作废（终态） */
    CANCELLED(5, "已作废"),

    /** 已完成（线下退款已登记，终态） */
    REFUND_RECORDED(6, "已完成");

    private final Integer status;
    private final String name;

    PayRefundApplyStatus(Integer status, String name) {
        this.status = status;
        this.name = name;
    }

    public Integer getStatus() {
        return status;
    }

    public String getName() {
        return name;
    }

    public static PayRefundApplyStatus getEnumByStatus(Integer status) {
        if (null == status) {
            return null;
        }
        for (PayRefundApplyStatus temp : PayRefundApplyStatus.values()) {
            if (temp.getStatus().equals(status)) {
                return temp;
            }
        }
        return null;
    }
}
