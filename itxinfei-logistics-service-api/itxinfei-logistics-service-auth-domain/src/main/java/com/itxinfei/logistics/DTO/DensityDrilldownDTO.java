package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 热力桶下钻明细行（《92》§SPEC-3.7：bbox 内 Top N 对象）。
 *
 * <p>不同维度复用同一结构，未用到的字段留空：TRUCK=车牌/司机/位置；
 * ORDER=订单号/客户/地址；ALARM=告警类型/内容/关联车辆；TERMINAL=网点名/派件量/爆仓率。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
@Schema(description = "热力桶下钻明细")
public class DensityDrilldownDTO {

    @Schema(description = "对象ID（定位记录/订单/告警/网点）")
    private Long id;

    @Schema(description = "维度 TRUCK/ORDER/ALARM/TERMINAL")
    private String type;

    @Schema(description = "主名称：车牌/订单号/告警类型/网点名")
    private String name;

    @Schema(description = "副名称：司机/客户/关联车牌")
    private String subName;

    @Schema(description = "经度")
    private BigDecimal lng;

    @Schema(description = "纬度")
    private BigDecimal lat;

    @Schema(description = "时间（yyyy-MM-dd HH:mm:ss）")
    private String time;

    @Schema(description = "状态码（订单/告警）")
    private Integer status;

    @Schema(description = "内容/地址摘要")
    private String content;

    @Schema(description = "派件量（仅 TERMINAL）")
    private Long totalPieces;

    @Schema(description = "待取件数（仅 TERMINAL）")
    private Long pendingCount;

    @Schema(description = "爆仓率（仅 TERMINAL）")
    private BigDecimal overflowPct;
}
