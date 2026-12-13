package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 异常理赔分页查询条件（EXC-01 卡 B）。
 */
@Data
@Schema(description = "异常理赔分页查询条件")
public class ExceptionClaimQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "订单ID")
    private Long orderId;

    @Schema(description = "状态：1登记 2已定责 3已赔付 4已取消")
    private Integer status;

    @Schema(description = "责任方：DRIVER/COURIER/STATION/CARRIER/CUSTOMER")
    private String responsibleParty;

    @Schema(description = "异常类型")
    private String exceptionType;

    @Schema(description = "是否只看超期单")
    private Boolean overdue;
}
