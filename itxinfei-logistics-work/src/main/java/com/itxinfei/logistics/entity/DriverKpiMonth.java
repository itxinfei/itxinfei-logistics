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
 * 司机月度绩效快照（《79》卡 F ① / 《55》PER-01）。
 *
 * <p>一行 = 一个司机一个自然月。由 {@code DriverKpiServiceImpl#rebuild} 覆盖式重算，
 * 读侧只查不算，保证同一月份多次查看结果一致。</p>
 *
 * <p>口径见 {@code sql/work/V20261215_3500_work_driver_kpi_month.sql} 表头，与本类字段一一对应：
 * 准时率分母只含有实际到达时间的作业（待执行/进行中不摊薄），
 * 责任方为司机的理赔按"运单 → 任务 → 司机"链路归因。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Data
@TableName("work_driver_kpi_month")
public class DriverKpiMonth implements Serializable {

    private static final long serialVersionUID = 1L;

    /** ±2σ 标记：正常 */
    public static final int SIGMA_NORMAL = 0;
    /** ±2σ 标记：显著偏高（准时率明显好于同域） */
    public static final int SIGMA_HIGH = 1;
    /** ±2σ 标记：显著偏低（准时率明显差于同域） */
    public static final int SIGMA_LOW = 2;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private Long tenantId;

    /** 统计月份 yyyy-MM */
    private String statMonth;

    /** 司机 base_truck_driver.id */
    private Long driverId;

    /** 司机姓名快照（司机改档/删档后历史仍可读） */
    private String driverName;

    /** 作业数（不含已作废） */
    private Integer jobCount;

    /** 已完成作业数 */
    private Integer completedCount;

    /** 准时到达作业数 */
    private Integer onTimeCount;

    /** 晚到作业数 */
    private Integer lateCount;

    /** 准时率%，分母 0 时为 null（页面显示"未采集"，不显示 0） */
    private BigDecimal onTimeRate;

    /** 晚到平均分钟数，无晚到为 null */
    private BigDecimal avgDelayMinutes;

    /** 责任方为司机的理赔次数 */
    private Integer exceptionCount;

    /** 责任方为司机的赔付金额 */
    private BigDecimal claimAmount;

    /**
     * 投诉次数（《79》卡 F ① 要求项）。
     *
     * <p><b>当前恒为 0</b>：本系统还没有投诉/客服工单模块（库中无 complaint/工单表），
     * 没有数据源就不能造数。字段先落在快照上，等投诉模块建好后在此归集，
     * 届时只改 {@code DriverKpiServiceImpl} 一处，表结构不用再动。</p>
     */
    private Integer complaintCount;

    /** ±2σ 标记：0 正常 / 1 显著偏高 / 2 显著偏低 */
    private Integer sigmaFlag;

    /** 准时率 z 分数，样本不足或标准差为 0 时为 null */
    private BigDecimal sigmaZ;

    private LocalDateTime computeTime;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
