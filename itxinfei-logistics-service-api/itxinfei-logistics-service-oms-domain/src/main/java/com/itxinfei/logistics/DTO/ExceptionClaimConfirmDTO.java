package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 异常理赔定责入参（EXC-01 卡 B）。
 *
 * <p>责任方与定责理由均为枚举白名单（FR-75 留痕纪律，禁自由文本）；
 * 状态流转由 StateTransitionValidator 校验（仅登记态可定责）。</p>
 */
@Data
@Schema(description = "异常理赔定责入参")
public class ExceptionClaimConfirmDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "责任方：DRIVER/COURIER/STATION/CARRIER/CUSTOMER")
    private String responsibleParty;

    @Schema(description = "定责理由枚举：GOODS_DAMAGED/CARGO_LOSS/DELAY/ADDRESS_ERROR/VEHICLE_BREAKDOWN/REJECTED/OTHER")
    private String responsibilityReason;
}
