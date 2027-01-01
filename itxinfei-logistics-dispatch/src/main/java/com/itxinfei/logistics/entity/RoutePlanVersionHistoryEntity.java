package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Date;

/**
 * 路线版本历史（disp_route_plan_version_history，M3《113》§SPEC-3.3）
 *
 * <p>每次重算生效写一条：旧线路 → 新线路、里程与耗时变化、触发原因与操作人。
 * 供调度端「路线历史版本」追溯（{@code GET /routePlan/{id}/versions}）。</p>
 *
 * <p>主键雪花 Long；tenant_id 由 TenantLineInnerInterceptor 自动填充。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@TableName("disp_route_plan_version_history")
public class RoutePlanVersionHistoryEntity implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键（雪花） */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 排线id（disp_route_plan.id） */
    private Long routePlanId;

    /** 本次生效后的路线版本号（= 排线 route_version） */
    private Integer routeVersion;

    /** 原生效线路id */
    private Long oldLineId;

    /** 新生效线路id */
    private Long newLineId;

    /** 原线路里程(km) */
    private BigDecimal oldDistance;

    /** 新线路里程(km) */
    private BigDecimal newDistance;

    /** 原线路预计时长(分钟) */
    private Integer oldEstimatedTime;

    /** 新线路预计时长(分钟) */
    private Integer newEstimatedTime;

    /** 触发原因 DEVIATE_ROUTE / ETA_DEVIATION / MANUAL */
    private String reason;

    /** 触发方 SYSTEM（告警/超时自动） / DISPATCHER（调度手动或确认） */
    private String triggeredBy;

    /** 操作人id（系统触发为空） */
    private Long operatorId;

    /** 创建时间 */
    private Date createTime;
}
