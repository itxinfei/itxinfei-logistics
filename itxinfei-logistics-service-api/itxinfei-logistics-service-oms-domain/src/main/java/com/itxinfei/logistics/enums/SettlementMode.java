package com.itxinfei.logistics.enums;

/**
 * 结算方式快照（C1/C2 共用口径，3PL，D1=C，不含 COD）
 *
 * <p>签收事件落库时固化当时的结算方式，避免后续客户授信配置变更导致结算口径漂移。</p>
 */
public enum SettlementMode {

    /** 预付（散客，或签约客户但未配置月结账户） */
    PREPAID,

    /** 月结（签约客户且信用账户 settle_type=POSTPAID 且启用） */
    POSTPAID,

    /** 未知（会员信息缺失或快照解析失败，交由结算侧兜底） */
    UNKNOWN;

    /**
     * 宽松解析：大小写不敏感，未知值回落 {@link #UNKNOWN}，不抛异常。
     *
     * @param value 文本值
     * @return 结算方式，永不为 null
     */
    public static SettlementMode of(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        for (SettlementMode mode : values()) {
            if (mode.name().equalsIgnoreCase(value.trim())) {
                return mode;
            }
        }
        return UNKNOWN;
    }
}
