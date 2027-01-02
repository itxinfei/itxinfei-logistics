package com.itxinfei.logistics.enums.loadplan;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 配载方案停靠点状态（FTL-01 整车多点装卸）
 *
 * <p>流转：PENDING(0) → ARRIVED(1) / SKIPPED(3)；
 * ARRIVED(1) → DONE(2) / SKIPPED(3)；
 * DONE(2) / SKIPPED(3) 为终态。倒退与跳变一律拒绝。</p>
 *
 * <p>流转图登记在 {@code StateTransitionValidator}（全项目唯一状态机真源），
 * 本枚举只承载编码与中文名，不自行判断流转合法性。</p>
 *
 * <p>注：编码沿用 {@code work_load_plan_stop.status} 已落库的历史值
 * （0待执行 / 1已到达 / 2已完成 / 3已跳过），只搬移定义位置不改取值，
 * 避免既有停靠点记录的状态语义漂移。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-02
 */
public enum LoadPlanStopStatus implements BaseStatusEnum<Integer, String> {

    /**
     * 待执行（尚未到达打卡）
     */
    PENDING(0, "待执行"),

    /**
     * 已到达（已记录到达时间与到达凭证）
     */
    ARRIVED(1, "已到达"),

    /**
     * 已完成（已离开本点）
     */
    DONE(2, "已完成"),

    /**
     * 已跳过（现场无法送达/临时取消，须填原因）
     */
    SKIPPED(3, "已跳过");

    private final Integer code;
    private final String value;

    LoadPlanStopStatus(Integer code, String value) {
        this.code = code;
        this.value = value;
    }

    @Override
    public Integer getCode() {
        return code;
    }

    @Override
    public String getValue() {
        return value;
    }

    public static LoadPlanStopStatus lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (LoadPlanStopStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }

    /** 中文名；未知编码回落到「未知」，null 回落到「待执行」 */
    public static String label(Integer code) {
        if (code == null) {
            return PENDING.getValue();
        }
        LoadPlanStopStatus s = lookup(code);
        return s == null ? "未知" : s.getValue();
    }
}
