package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 客服工单处理入参（C19，处理中 → 已解决：填结论 + 定责）。
 *
 * <p>定责方取 {@code ResponsibleParty} 枚举名；当责任方为 DRIVER 时
 * {@code responsibleDriverId} 必填（这是 KPI complaintCount 回写的归因键）。</p>
 */
@Data
@Schema(description = "客服工单处理入参")
public class ComplaintProcessDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "定责方枚举名 DRIVER/COURIER/STATION/CARRIER/CUSTOMER")
    private String responsibleParty;

    @Schema(description = "定责司机 sys_user.id（责任方为 DRIVER 时必填）")
    private Long responsibleDriverId;

    @Schema(description = "处理结论（≤1000字）")
    private String handleResult;
}
