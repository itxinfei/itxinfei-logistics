package com.itxinfei.logistics.DTO;

import lombok.Builder;
import lombok.Data;
import lombok.ToString;

import java.time.LocalDateTime;
import java.util.List;

@Data
@ToString
@Builder
public class CustomerOrderDetailDTO {
    /**
     * 订单号
     */
    private String id;
    /**
     * 订单状态
     */
    private int status;
    /**
     * 运单号
     */
    private String tranOrderId;
    /**
     * 计划取件时间
     */
    private LocalDateTime planPickUpTime;

    /**
     * 派送完成时间
     */
    private LocalDateTime actualDispathedTime;

    /**
     * 取消时间
     */
    private LocalDateTime cancelTime;

    /**
     * 签收状态：1签收 2拒收 4部分签收（来自派件任务 sign_status）
     */
    private Integer signStatus;

    /**
     * 签收照片URL列表，最多3张；客户端不返回手写签名图
     */
    private List<String> signPictures;

    /**
     * 签收备注/拒收原因（签收=备注，拒收时为拒收原因）
     */
    private String signRemark;

    /**
     * C20 部分签收：实收件数（来自派件任务 received_count）
     */
    private Integer receivedCount;

    /**
     * C20 部分签收：计划件数（优先派件任务 plan_quantity，缺失时取订单货物汇总）
     */
    private Integer planQuantity;

    /**
     * C20 部分签收：少签原因（来自派件任务 partial_reason）
     */
    private String partialReason;

    /**
     * C20 部分签收：部分签收时间（来自派件任务 partial_sign_time）
     */
    private LocalDateTime partialSignTime;

    /**
     * 姓名
     */
    private String name;
    /**
     * 电话
     */
    private String mobile;
    /**
     * 头像
     */
    private String avatar;

    /**
     * 客户端展示档（VLG-03）：派生档标签「待自取」，口径同 CustomerOrderDTO#customerStatus
     */
    private String customerStatus;

    /**
     * 自提取件码（VLG-03）：入库时生成，详情展示供客户核对，核销时需回传一致
     */
    private String pickupCode;
}
