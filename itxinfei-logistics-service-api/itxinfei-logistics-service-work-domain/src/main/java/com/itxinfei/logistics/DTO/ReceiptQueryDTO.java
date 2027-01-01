package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 回单查询条件（FEAT-028）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Data
public class ReceiptQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "页码")
    private Integer page;

    @Schema(description = "每页条数")
    private Integer pageSize;

    @Schema(description = "运输任务ID")
    private Long taskTransportId;

    @Schema(description = "订单ID")
    private Long orderId;

    @Schema(description = "回单状态：1待传 2已传 3已归档 4已核销")
    private Integer state;

    @Schema(description = "来源：1POD照片 2司机交付凭证 3管理端补传")
    private Integer source;
}
