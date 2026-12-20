package com.itxinfei.logistics.entity.station;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 回单管理（FEAT-028）
 *
 * <p>四态：1待传 2已传 3已归档 4已核销。来源：1 POD照片 2司机交付凭证 3管理端补传。
 * 缺失判定＝该运输任务下没有 state&gt;=2（已传及以上）的回单记录。</p>
 */
@Data
@TableName("work_receipt")
public class WorkReceipt implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待传 */
    public static final int STATE_PENDING = 1;
    /** 已传 */
    public static final int STATE_UPLOADED = 2;
    /** 已归档 */
    public static final int STATE_ARCHIVED = 3;
    /** 已核销 */
    public static final int STATE_VERIFIED = 4;

    /** POD照片 */
    public static final int SOURCE_POD = 1;
    /** 司机交付凭证 */
    public static final int SOURCE_DRIVER = 2;
    /** 管理端补传 */
    public static final int SOURCE_MANUAL = 3;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 运输任务ID work_task_transport.id */
    private Long taskTransportId;

    /** 运单ID work_transport_order.id */
    private Long transportOrderId;

    /** 订单ID oms_order.id（冗余，便于结算侧定位） */
    private Long orderId;

    /** 来源：1POD照片 2司机交付凭证 3管理端补传 */
    private Integer source;

    /** 回单文件URL */
    private String fileUrl;

    /** 回单状态：1待传 2已传 3已归档 4已核销 */
    private Integer state;

    /** 上传人 */
    private Long uploadBy;

    /** 上传时间 */
    private LocalDateTime uploadTime;

    /** 归档人 */
    private Long archiveBy;

    /** 归档时间 */
    private LocalDateTime archiveTime;

    /** 核销人 */
    private Long verifyBy;

    /** 核销时间 */
    private LocalDateTime verifyTime;

    /** 备注 */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
