package com.itxinfei.logistics.vo.work;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 按村查询待派订单入参（VLG-04 按村批量派单）
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "按村查询待派订单入参")
public class VillagePendingOrderQueryVo implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "收件人所在村 id（dict_area.id，level=4）", requiredMode = Schema.RequiredMode.REQUIRED)
    private String receiverVillageId;

    @Schema(description = "订单状态集合（in 过滤，空=不筛）")
    private List<Integer> statusList;

    @Schema(description = "页码")
    private Integer page;

    @Schema(description = "页尺寸")
    private Integer pageSize;
}
