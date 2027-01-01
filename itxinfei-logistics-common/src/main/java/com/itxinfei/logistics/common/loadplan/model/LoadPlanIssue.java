package com.itxinfei.logistics.common.loadplan.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 配载异常项（《77》§5.3/§5.4）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoadPlanIssue {

    /**
     * 原因码
     */
    private LoadPlanIssueType type;

    /**
     * 可读说明（含具体数值，便于人工定位）
     */
    private String message;

    /**
     * 关联订单 ID，可空（车辆维度原因为空）
     */
    private String orderId;

    /**
     * 关联车辆 ID，可空（货量维度原因为空）
     */
    private Long truckId;

    public static LoadPlanIssue of(LoadPlanIssueType type, String message, String orderId, Long truckId) {
        return LoadPlanIssue.builder()
                .type(type)
                .message(message)
                .orderId(orderId)
                .truckId(truckId)
                .build();
    }
}
