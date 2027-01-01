package com.itxinfei.logistics.enums.loadplan;

import com.itxinfei.logistics.common.base.BaseStatusEnum;

/**
 * 配载方案状态（《77》§6.1）
 *
 * <p>流转：DRAFT(1)→CONFIRMED(2)→LOADING(3)→SEALED(4)→DEPARTED(7)→UNLOADED(5)；
 * CANCELLED(6) 可从 DRAFT/CONFIRMED/LOADING 进入。</p>
 *
 * <p>注：DEPARTED 的编码取 7 而不是 5，是为了不改动历史数据里已落库的
 * UNLOADED(5)/CANCELLED(6)，新增状态只追加不重排。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
public enum LoadPlanStatus implements BaseStatusEnum<Integer, String> {

    /**
     * 待人工/缺资源/缺货量数据
     */
    DRAFT(1, "待人工"),

    /**
     * 已确认车次、车辆、司机和清单，待装车
     */
    CONFIRMED(2, "已确认"),

    /**
     * 已发生扫码装车
     */
    LOADING(3, "装车中"),

    /**
     * 已完成封签，允许发运
     */
    SEALED(4, "已封签"),

    /**
     * 已完成卸车核验
     */
    UNLOADED(5, "已卸车"),

    /**
     * 已取消
     */
    CANCELLED(6, "已取消"),

    /**
     * 已发车（运输任务已转 PROCESSING，方案在途，卸车核验完成后方可到车）
     */
    DEPARTED(7, "已发车");

    private final Integer code;
    private final String value;

    LoadPlanStatus(Integer code, String value) {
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

    public static LoadPlanStatus lookup(Integer code) {
        if (code == null) {
            return null;
        }
        for (LoadPlanStatus s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
