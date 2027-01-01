package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 场站到场签到入参（FEAT-027）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Data
public class StationCheckinDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "配载方案ID（必填）")
    private Long planId;

    @Schema(description = "运输任务ID；为空时按方案带出")
    private Long taskTransportId;

    @Schema(description = "车辆ID；为空时按方案带出")
    private Long truckId;

    @Schema(description = "分配的装车口/月台编码")
    private String dockCode;

    @Schema(description = "备注")
    private String remark;
}
