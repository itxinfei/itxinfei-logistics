package com.itxinfei.logistics.auth.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 网点离线操作同步记录（《110》§2.5）。
 *
 * <p>用途：弱网时前端本地暂存操作，恢复后批量提交 {@code /api/staff/outlet/offline-sync}，
 * 本表按 {@code (op_type, order_no)} 唯一键做幂等锚点——已成功（sync_status=1）的单号再次提交直接跳过，
 * 失败（sync_status=2）允许重试。租户字段由 MyBatis-Plus 租户插件自动写入与过滤。</p>
 *
 * <p>建表脚本：{@code sql/20261221_staff_offline_sync.sql}。</p>
 */
@Data
@TableName("staff_offline_sync_record")
public class StaffOfflineSyncRecord implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 租户ID（MP 租户插件自动写入） */
    private Long tenantId;

    /** 操作类型：PICKUP_VERIFY / DISPATCH_DRAG / PHOTO_UPLOAD / GPS_REPORT */
    private String opType;

    /** 业务单号（幂等键；GPS_REPORT 类当前不落本表） */
    private String orderNo;

    /** 业务主键（如订单ID） */
    private String bizId;

    /** 0=待同步 1=成功 2=失败 */
    private Integer syncStatus;

    /** 失败原因 */
    private String failReason;

    /** 已重试次数 */
    private Integer retryCount;

    /** 操作员（登录用户ID） */
    private Long operatorId;

    /** 创建人 */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /** 创建时间 */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 更新人 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /** 更新时间 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
