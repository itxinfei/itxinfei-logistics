package com.itxinfei.logistics.enums;

/**
 * 渠道对账明细匹配结果枚举（PAY-04 对账文件导入与差异比对）
 *
 * <p>每一条渠道账单流水（{@code pay_reconcile_detail}）在导入时按「渠道交易号 → 我方支付单号」
 * 两级匹配 {@code payment_order}，落一个匹配结果：</p>
 * <ul>
 *   <li>UNMATCHED(0) 待匹配 —— 导入后尚未参与匹配（保留态，正常导入结束应为空）</li>
 *   <li>MATCHED(1) 已匹配 —— 单号与金额都对得上</li>
 *   <li>OURS_ONLY(2) 我方有渠道无 —— 我方当日有已付支付单，渠道账单里没有</li>
 *   <li>CHANNEL_ONLY(3) 渠道有我方无 —— 渠道账单有这笔，我方查不到对应支付单</li>
 *   <li>AMOUNT_MISMATCH(4) 金额不符 —— 单号对得上但金额不一致</li>
 * </ul>
 *
 * <p>本枚举只是匹配结果标注，不是状态机；差异处置不自动改资金账，只留痕可追溯（D-65 + Q-X46）。</p>
 */
public enum PayReconcileMatchStatus {

    /** 待匹配 */
    UNMATCHED(0, "待匹配"),

    /** 已匹配（单号与金额一致） */
    MATCHED(1, "已匹配"),

    /** 我方有渠道无（需财务核实是否渠道漏单/延迟入账） */
    OURS_ONLY(2, "我方有渠道无"),

    /** 渠道有我方无（需财务核实来源，可能非本系统订单） */
    CHANNEL_ONLY(3, "渠道有我方无"),

    /** 金额不符（单号一致、金额不一致，需人工核实） */
    AMOUNT_MISMATCH(4, "金额不符");

    private final Integer status;
    private final String name;

    PayReconcileMatchStatus(Integer status, String name) {
        this.status = status;
        this.name = name;
    }

    public Integer getStatus() {
        return status;
    }

    public String getName() {
        return name;
    }

    /**
     * 是否为差异态（需要财务处理的匹配结果）
     *
     * @param status 匹配结果值
     * @return true＝属于差异
     */
    public static boolean isDiff(Integer status) {
        return OURS_ONLY.status.equals(status)
                || CHANNEL_ONLY.status.equals(status)
                || AMOUNT_MISMATCH.status.equals(status);
    }

    public static PayReconcileMatchStatus getEnumByStatus(Integer status) {
        if (null == status) {
            return null;
        }
        for (PayReconcileMatchStatus temp : PayReconcileMatchStatus.values()) {
            if (temp.getStatus().equals(status)) {
                return temp;
            }
        }
        return null;
    }
}
