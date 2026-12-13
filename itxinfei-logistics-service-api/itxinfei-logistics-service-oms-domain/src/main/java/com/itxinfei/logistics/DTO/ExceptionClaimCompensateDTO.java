package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 异常理赔赔付入参（EXC-01 卡 B）。
 *
 * <p>🔴 赔付不入支付通道：本接口只做记账（金额 + 方式）并推进到 COMPENSATED，不触发打款。</p>
 */
@Data
@Schema(description = "异常理赔赔付入参")
public class ExceptionClaimCompensateDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "赔付金额（元，>0 且 ≤ 99999999.99）")
    private BigDecimal compensateAmount;

    @Schema(description = "赔付方式：FREIGHT_DEDUCTION/OFFLINE_TRANSFER")
    private String compensateType;

    @Schema(description = "赔付说明（≤500字）")
    private String remark;
}
