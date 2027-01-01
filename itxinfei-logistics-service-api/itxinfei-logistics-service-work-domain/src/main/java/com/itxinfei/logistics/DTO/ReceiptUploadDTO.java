package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 回单上传入参（FEAT-028）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Data
public class ReceiptUploadDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "运输任务ID（必填）")
    private Long taskTransportId;

    @Schema(description = "运单ID")
    private Long transportOrderId;

    @Schema(description = "订单ID（冗余，便于结算侧定位）")
    private Long orderId;

    @Schema(description = "来源：1POD照片 2司机交付凭证 3管理端补传；默认2")
    private Integer source;

    @Schema(description = "回单文件URL（必填）")
    private String fileUrl;

    @Schema(description = "备注")
    private String remark;
}
