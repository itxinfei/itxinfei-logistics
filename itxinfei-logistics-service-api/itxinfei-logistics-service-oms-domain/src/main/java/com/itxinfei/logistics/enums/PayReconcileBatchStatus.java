package com.itxinfei.logistics.enums;

/**
 * 渠道对账批次状态枚举（PAY-04 对账文件导入与差异比对）
 *
 * <p>PENDING(0) → CONFIRMED(1)；1 为终态。流转图唯一真源＝itxinfei-logistics-service-state
 * {@code StateTransitionValidator#PAY_RECONCILE_BATCH_TRANSITIONS}，禁止在业务代码里另写状态判断。</p>
 *
 * <p>口径（D-65 + Q-X46）：本枚举只描述「对账文件已导入、差异已人工核对登记」的流程，
 * 不代表资金已到账或已原路退回；真实支付渠道挂起期间不接任何线上对账 API。</p>
 */
public enum PayReconcileBatchStatus {

    /** 待核对（已导入并完成系统匹配，等待财务确认差异处理结果） */
    PENDING(0, "待核对"),

    /** 已核对（终态：差异已逐笔标注处理结论，批次锁定不允许再改） */
    CONFIRMED(1, "已核对");

    private final Integer status;
    private final String name;

    PayReconcileBatchStatus(Integer status, String name) {
        this.status = status;
        this.name = name;
    }

    public Integer getStatus() {
        return status;
    }

    public String getName() {
        return name;
    }

    public static PayReconcileBatchStatus getEnumByStatus(Integer status) {
        if (null == status) {
            return null;
        }
        for (PayReconcileBatchStatus temp : PayReconcileBatchStatus.values()) {
            if (temp.getStatus().equals(status)) {
                return temp;
            }
        }
        return null;
    }
}
