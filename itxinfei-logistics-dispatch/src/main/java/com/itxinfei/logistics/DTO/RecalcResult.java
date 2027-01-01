package com.itxinfei.logistics.DTO;

import com.itxinfei.logistics.enums.RouteRecalcStatus;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 路径重算结果（M3，《113》§SPEC-3）
 *
 * <p>一次触发的处理结论。{@code status} 说明发生了什么，其余字段用于调度端展示与对账
 * （当前 vs 建议的线路与里程）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
public class RecalcResult implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 处理结论 */
    private RouteRecalcStatus status;

    /** 关联到的排线id（NO_PLAN 时为空） */
    private Long planId;

    /** 结论说明（日志/展示共用同一句人话） */
    private String message;

    /** 当前生效线路id */
    private Long currentLineId;

    /** 当前生效线路里程(km) */
    private BigDecimal currentDistance;

    /** 建议的新线路id（仅 PENDING 有值） */
    private Long pendingLineId;

    /** 建议的新线路里程(km) */
    private BigDecimal pendingDistance;

    public static RecalcResult of(RouteRecalcStatus status, Long planId, String message) {
        RecalcResult r = new RecalcResult();
        r.setStatus(status);
        r.setPlanId(planId);
        r.setMessage(message);
        return r;
    }
}
