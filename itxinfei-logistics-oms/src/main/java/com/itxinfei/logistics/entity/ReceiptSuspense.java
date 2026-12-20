package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 回单缺失挂账清单（FEAT-028）
 *
 * <p>口径：用户拍板 opt_light_tables——回单缺失则不落应收、进挂账清单并可导出。
 * web-courier 签收链在发布交付事件前判定回单是否齐备，缺失时登记一条（阻断结算）；
 * 管理端补传/核销后解除阻断。(order_id, reason) 唯一，同单重复登记不产生第二行。</p>
 */
@Data
@TableName("oms_receipt_suspense")
public class ReceiptSuspense implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待补传（阻断结算） */
    public static final int STATUS_PENDING = 1;
    /** 已补传（解除阻断） */
    public static final int STATUS_UPLOADED = 2;
    /** 已核销（解除阻断） */
    public static final int STATUS_VERIFIED = 3;

    /** 挂账原因：回单缺失 */
    public static final String REASON_RECEIPT_MISSING = "RECEIPT_MISSING";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 订单ID oms_order.id */
    private Long orderId;

    /** 运输任务ID work_task_transport.id（冗余，便于反查回单） */
    private Long transportTaskId;

    /** 挂账原因 */
    private String reason;

    /** 处理状态：1待补传 2已补传 3已核销 */
    private Integer status;

    /** 补传后的回单URL */
    private String fileUrl;

    /** 是否仍阻断结算：1是 0否 */
    private Integer settleBlocked;

    /** 登记人 */
    private Long registerBy;

    /** 登记时间 */
    private LocalDateTime registerTime;

    /** 处理人 */
    private Long handleBy;

    /** 处理时间 */
    private LocalDateTime handleTime;

    /** 处理说明 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
