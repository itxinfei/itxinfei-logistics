package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 客服工单驳回入参（C19，《86》§7.3 6 态重做）。
 */
@Data
@Schema(description = "客服工单驳回入参")
public class ComplaintRejectDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "驳回原因（必填，≤500字）")
    private String rejectReason;
}
