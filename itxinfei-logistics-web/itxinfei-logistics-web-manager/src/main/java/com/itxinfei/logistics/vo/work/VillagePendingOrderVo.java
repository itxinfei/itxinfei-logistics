package com.itxinfei.logistics.vo.work;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 待派订单行（VLG-04 按村批量派单）
 *
 * @author itxinfei（心飞为你飞）
 */
@Data
@Schema(description = "待派订单行")
public class VillagePendingOrderVo implements Serializable {

    private static final long serialVersionUID = 1L;

    @Schema(description = "订单 id")
    private String id;

    @Schema(description = "收件人姓名")
    private String receiverName;

    @Schema(description = "收件人电话")
    private String receiverPhone;

    @Schema(description = "收件详细地址")
    private String receiverAddress;

    @Schema(description = "收件人所在村 id")
    private String receiverVillageId;

    @Schema(description = "订单状态（紧凑码 1~12）")
    private Integer status;

    @Schema(description = "投递方式：1送上门 2自提点自取")
    private Integer deliveryMode;

    @Schema(description = "入自提点时间（自提件入库后回写）")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime pickupArriveTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @Schema(description = "下单时间")
    private LocalDateTime createTime;

    @Schema(description = "是否已存在派件任务（true 时不可重复派）")
    private Boolean hasDispatchTask;
}
