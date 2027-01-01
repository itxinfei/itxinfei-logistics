package com.itxinfei.logistics.common.loadplan.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 配载求解结果（《77》§5.3）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadPlanResult {

    /**
     * 已分配方案（每元素对应一辆车/一个运输任务）
     */
    @Builder.Default
    private List<LoadPlanBin> bins = new ArrayList<>();

    /**
     * 异常原因（含被排除车辆、不可装订单）
     */
    @Builder.Default
    private List<LoadPlanIssue> issues = new ArrayList<>();

    /**
     * 未分配订单数（缺货量或不可装）
     */
    private int unassignedCount;

    /**
     * 是否全部可自动配载（无未分配、无阻断性异常）
     */
    private boolean feasible;

    public static LoadPlanResult empty() {
        return LoadPlanResult.builder().feasible(true).build();
    }
}
