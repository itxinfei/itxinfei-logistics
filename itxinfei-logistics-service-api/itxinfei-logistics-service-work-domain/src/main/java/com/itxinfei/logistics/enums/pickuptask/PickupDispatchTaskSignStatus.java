package com.itxinfei.logistics.enums.pickuptask;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 取派件任务签收状态
 *
 * @author itxinfei（心飞为你飞）
 */

public enum PickupDispatchTaskSignStatus implements BaseStatusEnum<Integer, String> {
    /**
     * 已签收
     */
    RECEIVED(1, "已签收"),
    /**
     * 拒收
     */
    REJECTION(2, "拒收"),

    /**
     * 已入自提点（VLG-03）：包裹存入自提点待客户自取；订单状态不推进，待自取核销后才算签收
     */
    PICKUP_ARRIVED(3, "已入自提点"),
    /**
     * 部分签收（C20）：实收件数少于计划。任务仍置 COMPLETED，结果由此状态区分；
     * 一期仅记录 received_count，不自动折算结算；不可续签，剩余件走异常/理赔（C19）
     */
    PARTIAL_RECEIVED(4, "部分签收");

    PickupDispatchTaskSignStatus(Integer code, String value) {

        this.code = code;
        this.value = value;
    }

    /**
     * 类型编码
     */
    private final Integer code;

    /**
     * 类型值
     */
    private final String value;


    @Override
    public Integer getCode() {
        return code;
    }

    @Override
    public String getValue() {
        return value;
    }

    /**
     * 根据code获取枚举项
     *
     * @param code 值
     * @return 值
     */
    public static PickupDispatchTaskSignStatus lookup(Integer code) {
        if (code == null) return null;
        for (PickupDispatchTaskSignStatus s : values()) {
            if (s.code.equals(code)) return s;
        }
        return null;
    }

}
