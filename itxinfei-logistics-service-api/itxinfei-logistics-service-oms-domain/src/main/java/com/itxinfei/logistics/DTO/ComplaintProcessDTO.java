package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 客服工单定责入参（C19，已受理 → 已定责：填定责方向 + 定责明细）。
 *
 * <p>定责方取 {@code ResponsibleParty} 枚举名；当责任方为 DRIVER 时
 * {@code responsibleDriverId} 必填（这是 KPI complaintCount 回写的归因键）。
 * 旧字段 handleResult 保留兼容，新字段 faultDetail 承载定责明细。</p>
 */
@Data
@Schema(description = "客服工单定责入参")
public class ComplaintProcessDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "定责方枚举名 DRIVER/COURIER/STATION/CARRIER/CUSTOMER")
    private String responsibleParty;

    @Schema(description = "定责司机 sys_user.id（责任方为 DRIVER 时必填）")
    private Long responsibleDriverId;

    @Schema(description = "定责明细（≤1000字）")
    private String faultDetail;

    @Schema(description = "处理结论（≤1000字，兼容旧入参）")
    private String handleResult;
}
