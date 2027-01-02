package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 干线运输任务（两机构间一段，绑定车次/车辆）
 */
@Data
@TableName("work_task_transport")
public class TaskTransport implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;


    /**
     * 车次 base_transport_trips.id
     */
    private Long tripsId;

    /**
     * 承运商 ID（FEAT-007：外协车落 base_carrier.id；null=自有车队，应付不走承运商结算）
     */
    private Long carrierId;

    /**
     * 起始机构
     */
    private Long startOrgId;

    /**
     * 目的机构
     */
    private Long endOrgId;

    /**
     * 任务状态：1待执行 2进行中 3待确认 4已完成 5已取消
     */
    private Integer status;

    /**
     * 分配状态：1待分配 2已分配 3待人工分配（对齐 TransportTaskAssignedStatus）
     */
    private Integer assignedStatus;

    /**
     * 装载状态：1空载 2半载 3满载（C8《77》统一口径，旧注释"1半载2满载3空载"已废止）
     */
    private Integer loadingStatus;

    /**
     * 配载方案ID work_load_plan.id（C8《77》§7.1）
     */
    private Long planId;

    /**
     * 计划件数
     */
    private Integer plannedQuantity;

    /**
     * 计划总重量(kg)
     */
    private BigDecimal plannedWeight;

    /**
     * 计划总体积(m³)
     */
    private BigDecimal plannedVolume;

    /**
     * 已扫件数
     */
    private Integer loadedQuantity;

    /**
     * 已扫重量(kg，P0为申报/录入值)
     */
    private BigDecimal loadedWeight;

    /**
     * 已扫体积(m³，P0为申报/录入值)
     */
    private BigDecimal loadedVolume;

    /**
     * 载重利用率(%)
     */
    private BigDecimal weightUtilization;

    /**
     * 容积利用率(%)
     */
    private BigDecimal volumeUtilization;

    /**
     * 封签号
     */
    private String sealNo;

    /**
     * 车辆 base_truck.id
     */
    private Long truckId;

    /**
     * 提货凭证
     */
    private String pickupPicture;

    /**
     * 货物照片
     */
    private String cargoPicture;

    /**
     * 回单凭证
     */
    private String certificatePicture;

    /**
     * 交付照片
     */
    private String deliverPicture;

    /**
     * 提货经度
     */
    private BigDecimal pickupLongitude;

    /**
     * 提货纬度
     */
    private BigDecimal pickupLatitude;

    /**
     * 交付经度
     */
    private BigDecimal deliverLongitude;

    /**
     * 交付纬度
     */
    private BigDecimal deliverLatitude;

    /**
     * 计划发车时间
     */
    private LocalDateTime planDepartureTime;

    /**
     * 实际发车时间
     */
    private LocalDateTime actualDepartureTime;

    /**
     * 计划到达时间
     */
    private LocalDateTime planArrivalTime;

    /**
     * 实际到达时间
     */
    private LocalDateTime actualArrivalTime;

    /**
     * 计划提货时间
     */
    private LocalDateTime planPickUpTime;

    /**
     * 实际提货时间
     */
    private LocalDateTime actualPickUpTime;

    /**
     * 计划交付时间
     */
    private LocalDateTime planDeliveryTime;

    /**
     * 实际交付时间
     */
    private LocalDateTime actualDeliveryTime;

    /**
     * 实际里程(km，C26 里程分摊权重；暂手工/后续采集，为空时里程策略自动降级均摊)
     */
    private BigDecimal actualMileage;

    /**
     * 改派待处理：1=在途故障/停驶已挂人工改派，等待调度处理（0=正常）
     *
     * <p>对应《85》批 16 · CAP-02 车辆司机状态联动：货物一旦上车系统不做无声换车，
     * 在途改派只置本标志 + {@link #pauseReason}，由调度异常单人工接管。</p>
     */
    private Integer reassignPending;

    /**
     * 在途换人宽限截止时间（now+30min），到期未返岗转人工
     */
    private LocalDateTime graceUntil;

    /**
     * 暂停/改派原因码或简述，便于调度查看
     */
    private String pauseReason;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /**
     * 租户ID：仅用于「跨租户扫描」场景回填（如 ETA 偏离扫描 {@code selectEtaOverdue}
     * 用 {@code @InterceptorIgnore} 取全量候选后由上层按行绑定租户），
     * 常规业务读写不依赖本字段——多租户插件在 insert 时会强制改写为解析值，不会被实体值覆盖。
     */
    private Long tenantId;

    /**
     * 逻辑删除：0 未删 1 已删
     */
    @TableLogic
    private Integer deleted;
}
