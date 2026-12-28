package com.itxinfei.logistics.enums;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 网点异常类型枚举（A-6 /《108》§3.3）
 *
 * <p>口径：落 {@code oms_order.outlet_exception}。<b>不新增订单状态</b>（《06》§1.2 第 9 条拍板
 * 禁止扩第 13 态），四类异常只在该字段表达，需要落到状态机的动作复用现有 12 态
 * （拒收→REJECTION(11)；改址/破损订单状态不变）。</p>
 */
public enum OutletExceptionType implements BaseStatusEnum<Integer, String> {

    /**
     * 无异常
     */
    NONE(0, "无"),

    /**
     * 拒收
     */
    REJECTED(1, "拒收"),

    /**
     * 退回
     */
    RETURN(2, "退回"),

    /**
     * 改址
     */
    REDIRECT(3, "改址"),

    /**
     * 破损
     */
    DAMAGED(4, "破损");

    OutletExceptionType(Integer code, String value) {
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
    public static OutletExceptionType lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (OutletExceptionType s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
