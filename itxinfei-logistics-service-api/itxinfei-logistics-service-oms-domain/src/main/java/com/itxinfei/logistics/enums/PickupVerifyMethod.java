package com.itxinfei.logistics.enums;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 核销方式枚举（A-6 /《108》§3.2.1）
 *
 * <p>口径：落 {@code oms_order.pickup_verify_method}（varchar，存本枚举的 code）。</p>
 * <ul>
 *   <li>{@link #PICKUP_CODE} 仅取件码——兼容存量入口（无手机尾号校验）</li>
 *   <li>{@link #PICKUP_CODE_PHONE} 取件码 + 客户手机号后 4 位——客户自取双因子</li>
 *   <li>{@link #PROXY} 网点代取——取件码 + 代取人姓名/手机号 + 拍照留档</li>
 * </ul>
 */
public enum PickupVerifyMethod implements BaseStatusEnum<String, String> {

    /**
     * 仅取件码（存量兼容）
     */
    PICKUP_CODE("PICKUP_CODE", "仅取件码"),

    /**
     * 取件码 + 客户手机号后 4 位
     */
    PICKUP_CODE_PHONE("PICKUP_CODE_PHONE", "取件码+手机尾号"),

    /**
     * 网点代取（代取人信息 + 拍照）
     */
    PROXY("PROXY", "网点代取");

    PickupVerifyMethod(String code, String value) {
        this.code = code;
        this.value = value;
    }

    /**
     * 类型编码（即落库值）
     */
    private final String code;

    /**
     * 类型值
     */
    private final String value;

    @Override
    public String getCode() {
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
    public static PickupVerifyMethod lookup(String code) {
        if (code == null) {
            return null;
        }
        for (PickupVerifyMethod s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
