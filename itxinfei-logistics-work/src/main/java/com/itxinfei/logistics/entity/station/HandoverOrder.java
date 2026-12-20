package com.itxinfei.logistics.entity.station;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 货物交接单（FEAT-028）
 *
 * <p>验收：交接单双方确认后才可发车；破损可当场登记。
 * 状态：1待交接 2双方已确认 3已取消。一方案一条有效交接单（uk_plan）。</p>
 */
@Data
@TableName("work_handover_order")
public class HandoverOrder implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待交接 */
    public static final int STATUS_PENDING = 1;
    /** 双方已确认 */
    public static final int STATUS_CONFIRMED = 2;
    /** 已取消 */
    public static final int STATUS_CANCELLED = 3;

    /** 交方 */
    public static final String SIDE_FROM = "FROM";
    /** 接方 */
    public static final String SIDE_TO = "TO";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 交接单号 */
    private String handoverNo;

    /** 配载方案ID work_load_plan.id */
    private Long planId;

    /** 运输任务ID */
    private Long taskTransportId;

    /** 交接状态：1待交接 2双方已确认 3已取消 */
    private Integer status;

    /** 交方机构ID */
    private Long fromOrgId;

    /** 交方确认人 */
    private Long fromUserId;

    /** 交方签字图URL */
    private String fromSignImg;

    /** 交方确认时间 */
    private LocalDateTime fromConfirmTime;

    /** 接方机构ID */
    private Long toOrgId;

    /** 接方确认人 */
    private Long toUserId;

    /** 接方签字图URL */
    private String toSignImg;

    /** 接方确认时间 */
    private LocalDateTime toConfirmTime;

    /** 破损数量（可当场登记） */
    private Integer damagedQuantity;

    /** 破损说明 */
    private String damageRemark;

    /** 取消原因 */
    private String cancelReason;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
