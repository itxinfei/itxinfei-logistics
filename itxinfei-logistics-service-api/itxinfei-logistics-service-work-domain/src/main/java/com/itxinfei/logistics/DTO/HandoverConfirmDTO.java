package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 交接单确认入参（FEAT-028）：交方/接方各自确认，双方都确认后交接单才生效。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Data
public class HandoverConfirmDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "交接单ID（必填）")
    private Long handoverId;

    @Schema(description = "确认方：FROM 交方 / TO 接方（必填）")
    private String side;

    @Schema(description = "签字图URL")
    private String signImg;

    @Schema(description = "破损数量（可当场登记）")
    private Integer damagedQuantity;

    @Schema(description = "破损说明")
    private String damageRemark;
}
