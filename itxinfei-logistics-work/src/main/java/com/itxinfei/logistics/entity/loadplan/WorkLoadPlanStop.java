package com.itxinfei.logistics.entity.loadplan;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.itxinfei.logistics.enums.loadplan.LoadPlanStopStatus;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 配载方案停靠点（FTL-01 整车多点装卸）。
 *
 * <p>背景：{@code work_task_transport} 是「单起点 → 单终点」结构（start_org_id / end_org_id +
 * 一组提货/交付时间），一车沿途在多个点装货、多个点卸货的场景没有载体。本表把一趟车
 * （＝一个配载方案 {@code work_load_plan}）拆成有序停靠序列，每个点记录类型、机构、地址、
 * 联系人与时间窗，实际到达/离开按序打卡。</p>
 *
 * <p>与既有字段的关系：{@code work_load_plan_order.load_seq / unload_seq} 保留为「点内顺序」，
 * 跨点先后以本表 {@code seq} 为准；装卸明细见 {@link WorkLoadPlanStopOrder}。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("work_load_plan_stop")
public class WorkLoadPlanStop implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 停靠类型：装货点 */
    public static final int TYPE_PICKUP = 1;
    /** 停靠类型：卸货点 */
    public static final int TYPE_DELIVERY = 2;
    /** 停靠类型：同点装卸（回单点/中转场就地装卸） */
    public static final int TYPE_BOTH = 3;

    /** 状态：待执行 */
    public static final int STATUS_PENDING = LoadPlanStopStatus.PENDING.getCode();
    /** 状态：已到达 */
    public static final int STATUS_ARRIVED = LoadPlanStopStatus.ARRIVED.getCode();
    /** 状态：已完成（已离开） */
    public static final int STATUS_DONE = LoadPlanStopStatus.DONE.getCode();
    /** 状态：已跳过（现场无法送达/临时取消） */
    public static final int STATUS_SKIPPED = LoadPlanStopStatus.SKIPPED.getCode();

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 配载方案ID work_load_plan.id */
    private Long planId;

    /** 停靠顺序，1 起连续，全车唯一 */
    private Integer seq;

    /** 停靠类型 1装货 2卸货 3装卸 */
    private Integer stopType;

    /** 停靠机构ID sys_org.id */
    private Long orgId;

    /** 停靠机构名称快照（机构改名不影响历史留痕） */
    private String orgName;

    /** 停靠详细地址 */
    private String address;

    /** 现场联系人 */
    private String contactName;

    /** 现场联系电话 */
    private String contactPhone;

    /** 计划到达时间（时间窗起点） */
    private LocalDateTime planArriveTime;

    /** 实际到达时间（到达打卡写入） */
    private LocalDateTime actualArriveTime;

    /** 实际离开时间（完成打卡写入） */
    private LocalDateTime actualLeaveTime;

    /**
     * 到达凭证（逗号分隔的多张图片 URL）。
     *
     * <p>口径：《55》§6.23 FTL-01 规则②「每点独立记录时间与凭证（复用 POD-01 凭证机制）」。
     * 存法与 POD-01 的 {@code signPictures} 一致（逗号分隔多张，单张也兼容）。</p>
     */
    private String arrivePicture;

    /**
     * 离点凭证（逗号分隔的多张图片 URL），口径同 {@link #arrivePicture}。
     */
    private String leavePicture;

    /** 状态 0待执行 1已到达 2已完成 3已跳过 */
    private Integer status;

    /** 跳过原因（status=3 必填） */
    private String skipReason;

    /** 最后操作人 */
    private Long operatorId;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删（重排序列时整批软删重建） */
    @TableLogic
    private Integer deleted;
}
