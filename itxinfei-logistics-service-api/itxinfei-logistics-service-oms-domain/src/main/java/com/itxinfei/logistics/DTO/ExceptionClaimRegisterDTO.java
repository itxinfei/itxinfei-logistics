package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 异常理赔登记入参（EXC-01 卡 B）。
 *
 * <p>由管理端客服/运营发起；订单存在性、类型合法性由服务层校验。</p>
 */
@Data
@Schema(description = "异常理赔登记入参")
public class ExceptionClaimRegisterDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "订单ID")
    private Long orderId;

    @Schema(description = "运单ID（可空）")
    private Long tranOrderId;

    /**
     * 异常类型（ExceptionClaimType 名：GOODS_DAMAGED/REJECTED/ADDRESS_ERROR/VEHICLE_BREAKDOWN/CARGO_LOSS/DELAY/OTHER）
     */
    @Schema(description = "异常类型枚举名")
    private String exceptionType;

    @Schema(description = "备注/异常说明（≤500字）")
    private String remark;
}
