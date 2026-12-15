package com.itxinfei.logistics.entity;

/**
 * 运费审批驳回理由枚举（《79》卡 H-4，白名单）
 *
 * <p>驳回理由会进审计台账，禁自由文本（否则立刻长出十几个同义表述）。
 * 具体说明写 audit_note。</p>
 */
public enum FreightApprovalRejectReason {

    /** 金额有误：账单总额/结算单归集口径不对，需重算或调整 */
    AMOUNT_ERROR("金额有误"),

    /** 价格口径不符：客户报价与合同/协议价不一致 */
    PRICE_DIFF("价格口径不符"),

    /** 单据缺失：缺少对账依据（签收凭证、运单、议价单等） */
    DOC_MISSING("单据缺失"),

    /** 争议未解：客户仍在争议中，账单未定 */
    DISPUTED("客户争议未解"),

    /** 其他：必须在 audit_note 写清楚 */
    OTHER("其他");

    private final String label;

    FreightApprovalRejectReason(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 按枚举名解析（大小写敏感，前端传 name）；非法值返回 null，由调用方拒绝。
     */
    public static FreightApprovalRejectReason parse(String name) {
        if (name == null) {
            return null;
        }
        for (FreightApprovalRejectReason r : values()) {
            if (r.name().equals(name)) {
                return r;
            }
        }
        return null;
    }
}
