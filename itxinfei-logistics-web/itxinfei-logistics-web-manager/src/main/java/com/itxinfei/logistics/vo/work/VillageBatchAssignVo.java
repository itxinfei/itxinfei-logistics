package com.itxinfei.logistics.vo.work;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 按村批量指派入参（VLG-04 按村批量派单）
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "按村批量指派入参")
public class VillageBatchAssignVo implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "快递员 id（sys_user.id）", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long courierId;

    @Schema(description = "订单 id 列表", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<Long> orderIds;
}
