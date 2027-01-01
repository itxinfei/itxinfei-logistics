package com.itxinfei.logistics.enums.pickuptask;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 取派件任务分配状态
 *
 * <p><b>🔴 2026-12-18 消歧改名</b>：原第 3 项枚举名为 {@code MANUAL_DISTRIBUTED}，字面读作
 * "已人工分配"，而其中文含义是"<b>待</b>人工分配"，<b>英文与中文语义相反</b>，
 * 是《07》§十三 登记的口径陷阱 #3（与 {@code TransportTaskAssignedStatus} 同名同缺陷）。
 * 本项已更名为 {@link #TO_BE_MANUAL_DISTRIBUTED}，与同族 {@link #TO_BE_DISTRIBUTED}（待分配）
 * 命名风格一致。<b>code 仍为 3</b>（DB 零迁移、无需刷数）。</p>
 *
 * @author itxinfei（心飞为你飞）
 */

public enum PickupDispatchTaskAssignedStatus implements BaseStatusEnum<Integer, String> {
    /**
     * 待分配
     */
    TO_BE_DISTRIBUTED(1, "待分配"),
    /**
     * 已分配
     */
    DISTRIBUTED(2, "已分配"),
    /**
     * 待人工分配
     *
     * <p>原名 {@code MANUAL_DISTRIBUTED}（英文读作"已人工分配"，与中文相反），2026-12-18 改名。</p>
     */
    TO_BE_MANUAL_DISTRIBUTED(3, "待人工分配");


    PickupDispatchTaskAssignedStatus(Integer code, String value) {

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
    public static PickupDispatchTaskAssignedStatus lookup(Integer code) {
        if (code == null) return null;
        for (PickupDispatchTaskAssignedStatus s : values()) {
            if (s.code.equals(code)) return s;
        }
        return null;
    }

}
