package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 配载方案查询条件（《77》§8.3）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
public class LoadPlanQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "页码")
    private Integer page;

    @Schema(description = "每页条数")
    private Integer pageSize;

    @Schema(description = "状态 1待人工 2已确认 3装车中 4已封签 5已卸车 6已取消")
    private Integer status;

    @Schema(description = "车辆ID")
    private Long truckId;

    @Schema(description = "司机ID")
    private Long driverId;

    @Schema(description = "起始机构ID")
    private Long startOrgId;

    @Schema(description = "目的机构ID")
    private Long endOrgId;

    @Schema(description = "方案号（模糊）")
    private String planNo;

    @Schema(description = "运输任务ID")
    private Long taskId;

    @Schema(description = "来源 1自动调度 2人工调度")
    private Integer source;
}
