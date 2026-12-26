package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 客服工单赔付入参（C19，《86》§7.3 6 态重做）。
 *
 * <p>赔付动作可在 EXC-01 理赔域完成后回填赔付结论；不新建支付/理赔通道。</p>
 */
@Data
@Schema(description = "客服工单赔付入参")
public class ComplaintCompensateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "赔付结论（≤1000字）")
    private String handleResult;

    @Schema(description = "关联 EXC-01 理赔单ID（可选）")
    private Long exceptionClaimId;
}
