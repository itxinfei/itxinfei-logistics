package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 配载方案装车清单行（《77》§7.3）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
public class LoadPlanOrderDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "id")
    private Long id;

    @Schema(description = "配载方案ID")
    private Long planId;

    @Schema(description = "运输任务ID")
    private Long taskId;

    @Schema(description = "运单ID")
    private Long transportOrderId;

    @Schema(description = "订单ID")
    private Long orderId;

    @Schema(description = "货物名称")
    private String cargoName;

    @Schema(description = "货物条码（P0预留）")
    private String cargoBarcode;

    @Schema(description = "计划件数")
    private Integer plannedQuantity;

    @Schema(description = "计划重量(kg)")
    private BigDecimal plannedWeight;

    @Schema(description = "计划体积(m³)")
    private BigDecimal plannedVolume;

    @Schema(description = "已装件数")
    private Integer loadedQuantity;

    @Schema(description = "已装重量(kg)")
    private BigDecimal loadedWeight;

    @Schema(description = "已装体积(m³)")
    private BigDecimal loadedVolume;

    @Schema(description = "已卸件数")
    private Integer unloadedQuantity;

    @Schema(description = "装车顺序")
    private Integer loadSeq;

    @Schema(description = "卸车顺序")
    private Integer unloadSeq;

    @Schema(description = "装车口/月台编码")
    private String dockCode;

    @Schema(description = "装车状态 0待装 1已装 2异常 3人工豁免")
    private Integer loadStatus;

    @Schema(description = "卸车状态 0待卸 1已卸 2异常 3人工豁免")
    private Integer unloadStatus;

    @Schema(description = "装车扫码人")
    private Long loadedBy;

    @Schema(description = "装车时间")
    private LocalDateTime loadedTime;

    @Schema(description = "卸车扫码人")
    private Long unloadedBy;

    @Schema(description = "卸车时间")
    private LocalDateTime unloadedTime;

    @Schema(description = "是否人工豁免 0否 1是")
    private Integer manualConfirm;

    @Schema(description = "异常码")
    private String exceptionCode;

    @Schema(description = "异常说明")
    private String exceptionRemark;
}
