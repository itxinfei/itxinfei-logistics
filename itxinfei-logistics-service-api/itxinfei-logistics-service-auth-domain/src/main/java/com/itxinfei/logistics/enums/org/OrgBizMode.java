package com.itxinfei.logistics.enums.org;

/**
 * 网点经营性质枚举（《07》§11.10，规格来源《107》§SPEC-3.4）。
 *
 * <p>与 {@link OrgType} 的关系：org_type 是机构在物流网络中的角色（分公司/转运中心/网点/自提点），
 * biz_mode 是同一机构的经营/结算性质，两者正交——例如一个「网点」可以是自营，也可以是加盟。
 * 之所以不复用 org_type 取值，是因为后者已被 RBAC、调度、组织树大量消费，改口径影响面过大。</p>
 */
public enum OrgBizMode {

    SELF_OPERATED(1, "自营网点"),
    FRANCHISE(2, "加盟网点"),
    PARTNER(3, "合作自提点"),
    LOCKER(4, "自提柜"),
    COURIER_AGENT(5, "快递代收点");

    private final Integer mode;
    private final String name;

    OrgBizMode(Integer mode, String name) {
        this.mode = mode;
        this.name = name;
    }

    public Integer getMode() {
        return mode;
    }

    public String getName() {
        return name;
    }

    /**
     * 按类型码获取枚举，无匹配返回 null
     */
    public static OrgBizMode getEnumByMode(Integer mode) {
        if (mode == null) {
            return null;
        }
        for (OrgBizMode item : OrgBizMode.values()) {
            if (item.getMode().equals(mode)) {
                return item;
            }
        }
        return null;
    }
}
