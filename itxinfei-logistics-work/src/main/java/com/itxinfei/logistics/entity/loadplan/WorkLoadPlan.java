package com.itxinfei.logistics.entity.loadplan;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 配载方案主表（C8《77》§7.2）
 *
 * <p>状态：1待人工 2已确认 3装车中 4已封签 5已卸车 6已取消；装载状态口径统一 1空载/2半载/3满载。</p>
 */
@Data
@TableName("work_load_plan")
public class WorkLoadPlan implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待人工 */
    public static final int STATUS_MANUAL = 1;
    /** 已确认 */
    public static final int STATUS_CONFIRMED = 2;
    /** 装车中 */
    public static final int STATUS_LOADING = 3;
    /** 已封签 */
    public static final int STATUS_SEALED = 4;
    /** 已卸车 */
    public static final int STATUS_UNLOADED = 5;
    /** 已取消 */
    public static final int STATUS_CANCELLED = 6;

    /** 自动调度 */
    public static final int SOURCE_AUTO_DISPATCH = 1;
    /** 人工调度 */
    public static final int SOURCE_MANUAL = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 配载方案号 */
    private String planNo;

    /** 运输任务ID work_task_transport.id */
    private Long taskId;

    /** 调度分类ID disp_order_classify.id */
    private Long classifyId;

    /** 线路ID base_transport_line.id */
    private Long transportLineId;

    /** 车次ID base_transport_trips.id */
    private Long tripsId;

    /** 承运商ID（FEAT-007：外协车才有，base_carrier.id；null=自有车队） */
    private Long carrierId;

    /** 车辆ID base_truck.id */
    private Long truckId;

    /** 车型ID base_truck_type.id */
    private Long truckTypeId;

    /** 司机ID */
    private Long driverId;

    /** 起始机构ID */
    private Long startOrgId;

    /** 目的机构ID */
    private Long endOrgId;

    /** 状态：1待人工 2已确认 3装车中 4已封签 5已卸车 6已取消 */
    private Integer status;

    /** 来源：1自动调度 2人工调度 */
    private Integer source;

    /** 车辆准载重量快照(kg) */
    private BigDecimal allowableLoad;

    /** 车辆准载体积快照(m³) */
    private BigDecimal allowableVolume;

    /** 车厢长(m) */
    private BigDecimal measureLong;

    /** 车厢宽(m) */
    private BigDecimal measureWidth;

    /** 车厢高(m) */
    private BigDecimal measureHigh;

    /** 重量安全系数 */
    private BigDecimal weightSafetyFactor;

    /** 体积填充系数 */
    private BigDecimal volumeFillFactor;

    /** 计划件数 */
    private Integer plannedQuantity;

    /** 计划重量(kg) */
    private BigDecimal plannedWeight;

    /** 计划体积(m³) */
    private BigDecimal plannedVolume;

    /** 已装件数 */
    private Integer loadedQuantity;

    /** 已装重量(kg) */
    private BigDecimal loadedWeight;

    /** 已装体积(m³) */
    private BigDecimal loadedVolume;

    /** 已卸件数 */
    private Integer unloadedQuantity;

    /** 载重利用率(%) */
    private BigDecimal weightUtilization;

    /** 容积利用率(%) */
    private BigDecimal volumeUtilization;

    /** 装载状态：1空载 2半载 3满载 */
    private Integer loadingStatus;

    /** 波次号 */
    private String waveNo;

    /** 装车口/月台编码 */
    private String dockCode;

    /** 封签号 */
    private String sealNo;

    /** 计划发车时间 */
    private LocalDateTime planDepartureTime;

    /** 待人工/异常原因码 */
    private String failReasonCode;

    /** 待人工/异常原因 */
    private String failReason;

    /** 确认人 */
    private Long confirmedBy;

    /** 确认时间 */
    private LocalDateTime confirmTime;

    /** 封签人 */
    private Long sealedBy;

    /** 封签时间 */
    private LocalDateTime sealedTime;

    /** 卸车完成时间 */
    private LocalDateTime unloadedTime;

    /** 取消原因 */
    private String cancelReason;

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
