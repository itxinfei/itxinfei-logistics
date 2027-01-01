package com.itxinfei.logistics.enums.driverjob;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 司机作业状态
 *
 * <p><b>🔴 2026-12-18 消歧改名</b>：原第 3 项枚举名为 {@code CONFIRM}（中文"改派"），与
 * {@code TransportTaskStatus.CONFIRM}（code 3，中文"待确认"）、{@code PickupDispatchTaskStatus.CONFIRM}
 * （code 3，中文"待确认"）<b>同 code 不同义</b>，是《07》§十三 登记的口径陷阱 #2。
 * 本项已更名为 {@link #REASSIGNED}，<b>code 仍为 3</b>（DB 零迁移、无需刷数），中文语义与
 * 管理端 TS 枚举 {@code DriverJobStatus.REASSIGNED = 3} 完全一致。
 * 改名后本枚举不再有与其它枚举同名的常量，code=3 的语义唯一为"改派"。</p>
 *
 * <p>⚠️ 现状提示：本枚举第 3 项（改派）目前<b>全仓无写入路径</b>（2026-12-18 实测 grep 无引用），
 * 即"改派"作业状态尚未接线，属功能缺口而非枚举缺陷；详见《83-状态枚举消歧与并发守卫修复报告》。</p>
 *
 * @author itxinfei（心飞为你飞）
 */

public enum DriverJobStatus implements BaseStatusEnum<Integer, String> {
    /**
     * 待执行,对应 待提货
     */
    PENDING(1, "待执行"),
    /**
     * 进行中，对应 在途
     */
    PROCESSING(2, "进行中"),
    /**
     * 改派，对应已交付
     *
     * <p>原名 {@code CONFIRM}，2026-12-18 改名以消除与运输任务/取派件任务 {@code CONFIRM}（待确认）的同名歧义。</p>
     */
    REASSIGNED(3, "改派"),
    /**
     * 已完成，对应 已交付
     */
    COMPLETED(4, "已完成"),
    /**
     * 已作废
     */
    CANCELLED(5, "已作废");


    DriverJobStatus(Integer code, String value) {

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
    public static DriverJobStatus lookup(Integer code) {
        if (code == null) return null;
        for (DriverJobStatus s : values()) {
            if (s.code.equals(code)) return s;
        }
        return null;
    }

}
