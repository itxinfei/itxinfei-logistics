package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 封签/解封入参（《77》§8.6）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Data
public class LoadPlanSealDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "封签号；为空时由后端生成")
    private String sealNo;

    @Schema(description = "备注")
    private String remark;
}
