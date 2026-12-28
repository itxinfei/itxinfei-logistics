package com.itxinfei.logistics.enums;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 到件通知状态枚举（A-6 /《108》§3.1）
 *
 * <p>口径：落 {@code oms_order.pickup_notice_status}，与 §3.1 通知状态机一一对应：
 * NOTIFIED(0) → REMIND_7D(1) → REMIND_14D(2) → RETURN_TRIGGERED(3)，核销后置 PICKED(4)。</p>
 */
public enum PickupNoticeStatus implements BaseStatusEnum<Integer, String> {

    /**
     * 已通知（入库即置 0）
     */
    NOTIFIED(0, "已通知"),

    /**
     * 7 天未取提醒
     */
    REMIND_7D(1, "7天提醒"),

    /**
     * 14 天未取提醒
     */
    REMIND_14D(2, "14天提醒"),

    /**
     * 退回触发（14 天未取由 OutletReminderJob 置位）
     */
    RETURN_TRIGGERED(3, "退回触发"),

    /**
     * 已核销（核销成功后置位）
     */
    PICKED(4, "已核销");

    PickupNoticeStatus(Integer code, String value) {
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
    public static PickupNoticeStatus lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (PickupNoticeStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
