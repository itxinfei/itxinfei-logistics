package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 热力图网格点（《92》§SPEC-3.1 / §4.2 HeatPoint 契约）。
 *
 * <p>网格型维度（TRUCK/ORDER/ALARM/STOP）只填 lng/lat/count；
 * TERMINAL 末端密度按网点直接打点，另带 overflowPct 与派件/待取计数。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
@Schema(description = "热力图网格点")
public class HeatPointDTO {

    @Schema(description = "经度（网格中心；TERMINAL 为网点登记经度）")
    private BigDecimal lng;

    @Schema(description = "纬度（网格中心；TERMINAL 为网点登记纬度）")
    private BigDecimal lat;

    @Schema(description = "命中数量（车辆数/订单数/告警数/网点派件量）")
    private Long count;

    @Schema(description = "爆仓率（仅 TERMINAL：时间窗内待取件数 / 网点容量 × 100；容量为空或 0 时为 null）")
    private BigDecimal overflowPct;

    @Schema(description = "网点名称（仅 TERMINAL）")
    private String name;

    @Schema(description = "时间窗内派件总量（仅 TERMINAL）")
    private Long totalPieces;

    @Schema(description = "待取件数（仅 TERMINAL）")
    private Long pendingCount;

    @Schema(description = "已核销（已取）件数（仅 TERMINAL）")
    private Long pickedCount;

    @Schema(description = "网点登记容量（仅 TERMINAL）")
    private Integer capacity;
}
