package com.itxinfei.logistics.entity;

/**
 * 账期毛利口径的差异原因枚举（《79》卡 D ②）
 *
 * <p>枚举白名单，禁自由文本：差异原因会进台账与审计，自由填会立刻长出一堆同义表述。
 * 补充细节写 diff_note。</p>
 */
public enum FreightBillDiffReason {

    /** 应付未归集：该账期有干线任务但承运商应付没生成（例如任务没交付完、车牌未挂承运商） */
    PAYABLE_MISSING("应付未归集"),

    /** 应付未确认：应付已生成但财务未确认金额，毛利只是暂估 */
    PAYABLE_UNCONFIRMED("应付未确认"),

    /** 理赔未结案：异常理赔已登记但未赔付，赔付金额还没进成本 */
    CLAIM_OPEN("理赔未结案"),

    /** 单价口径差异：客户报价与承运商费率口径不一致 */
    PRICE_DIFF("单价口径差异"),

    /** 其他：需在 diff_note 里写清楚 */
    OTHER("其他");

    private final String label;

    FreightBillDiffReason(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 按枚举名解析（大小写敏感，前端传 name）；非法值返回 null，由调用方拒绝。
     */
    public static FreightBillDiffReason parse(String name) {
        if (name == null) {
            return null;
        }
        for (FreightBillDiffReason r : values()) {
            if (r.name().equals(name)) {
                return r;
            }
        }
        return null;
    }
}
