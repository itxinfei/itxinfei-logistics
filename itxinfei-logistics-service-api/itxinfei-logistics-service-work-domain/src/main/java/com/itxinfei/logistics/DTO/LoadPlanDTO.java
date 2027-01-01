package com.itxinfei.logistics.DTO;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 配载方案（《77》§7.2）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
public class LoadPlanDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "id")
    private Long id;

    @Schema(description = "配载方案号")
    private String planNo;

    @Schema(description = "运输任务ID")
    private Long taskId;

    @Schema(description = "调度分类ID")
    private Long classifyId;

    @Schema(description = "线路ID")
    private Long transportLineId;

    @Schema(description = "车次ID")
    private Long tripsId;

    @Schema(description = "车辆ID")
    private Long truckId;

    @Schema(description = "车型ID")
    private Long truckTypeId;

    @Schema(description = "司机ID")
    private Long driverId;

    @Schema(description = "起始机构ID")
    private Long startOrgId;

    @Schema(description = "目的机构ID")
    private Long endOrgId;

    @Schema(description = "状态 1待人工 2已确认 3装车中 4已封签 5已卸车 6已取消")
    private Integer status;

    @Schema(description = "来源 1自动调度 2人工调度")
    private Integer source;

    @Schema(description = "车辆准载重量快照(kg)")
    private BigDecimal allowableLoad;

    @Schema(description = "车辆准载体积快照(m³)")
    private BigDecimal allowableVolume;

    @Schema(description = "车厢长(m)")
    private BigDecimal measureLong;

    @Schema(description = "车厢宽(m)")
    private BigDecimal measureWidth;

    @Schema(description = "车厢高(m)")
    private BigDecimal measureHigh;

    @Schema(description = "重量安全系数")
    private BigDecimal weightSafetyFactor;

    @Schema(description = "体积填充系数")
    private BigDecimal volumeFillFactor;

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

    @Schema(description = "载重利用率(%)")
    private BigDecimal weightUtilization;

    @Schema(description = "容积利用率(%)")
    private BigDecimal volumeUtilization;

    @Schema(description = "装载状态 1空载 2半载 3满载")
    private Integer loadingStatus;

    @Schema(description = "波次号")
    private String waveNo;

    @Schema(description = "装车口/月台编码")
    private String dockCode;

    @Schema(description = "封签号")
    private String sealNo;

    @Schema(description = "计划发车时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime planDepartureTime;

    @Schema(description = "待人工/异常原因码")
    private String failReasonCode;

    @Schema(description = "待人工/异常原因")
    private String failReason;

    @Schema(description = "确认人")
    private Long confirmedBy;

    @Schema(description = "确认时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime confirmTime;

    @Schema(description = "封签人")
    private Long sealedBy;

    @Schema(description = "封签时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime sealedTime;

    @Schema(description = "卸车完成时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime unloadedTime;

    @Schema(description = "取消原因")
    private String cancelReason;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "创建时间")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    @Schema(description = "装车清单")
    private List<LoadPlanOrderDTO> orders;
}
