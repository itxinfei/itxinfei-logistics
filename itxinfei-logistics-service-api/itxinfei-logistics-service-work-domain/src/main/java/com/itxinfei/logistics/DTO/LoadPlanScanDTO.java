package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 装车/卸车扫码入参（《77》§8.5）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
public class LoadPlanScanDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "事件类型 1装车 2卸车", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer eventType;

    @Schema(description = "扫码内容（原始字符串，留痕用）")
    private String scanCode;

    @Schema(description = "运单ID（BFF 解析后传入）", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long transportOrderId;

    @Schema(description = "订单ID（BFF 解析后传入）")
    private Long orderId;

    @Schema(description = "本次件数（一票多件 P0 允许录入，默认取清单计划件数）")
    private Integer quantity;

    @Schema(description = "本次重量(kg)（P0 为申报/录入值）")
    private BigDecimal weight;

    @Schema(description = "本次体积(m³)（P0 为申报/录入值）")
    private BigDecimal volume;

    @Schema(description = "扫码经度")
    private BigDecimal longitude;

    @Schema(description = "扫码纬度")
    private BigDecimal latitude;

    @Schema(description = "来源 DRIVER_PDA/ADMIN，默认 DRIVER_PDA")
    private String clientSource;
}
