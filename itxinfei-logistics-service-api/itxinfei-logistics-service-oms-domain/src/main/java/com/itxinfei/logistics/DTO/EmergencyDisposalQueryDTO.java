package com.itxinfei.logistics.DTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;

/**
 * 应急处置列表查询条件（《79》卡 H-7 / MON-01）
 */
@Data
@Schema(description = "应急处置列表查询条件")
public class EmergencyDisposalQueryDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 页码，缺省 1 */
    @Schema(description = "页码")
    private Integer page;

    /** 每页条数，缺省 20，上限 200 */
    @Schema(description = "每页条数")
    private Integer pageSize;

    /** 状态：0 待处置 / 1 处置中 / 2 已闭环 / 3 已取消；空=全部 */
    @Schema(description = "状态")
    private Integer status;

    /** 车牌号模糊匹配 */
    @Schema(description = "车牌号（模糊）")
    private String truckPlate;

    /** 异常类型精确匹配 */
    @Schema(description = "异常类型")
    private String emergencyType;
}
