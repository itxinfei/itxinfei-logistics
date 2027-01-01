package com.itxinfei.logistics.entity.carrier;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 承运商月度绩效快照（《79》卡 F ②）。
 *
 * <p>一行 = 一个承运商一个自然月。数据由 web-manager 聚合（work 的任务准时 + oms 的应付与理赔 + base 的承运商档案）
 * 后调 {@code POST base/carrier-kpi/batch} 覆盖写入，base 只负责落库与查询 ——
 * 承运商主数据在 base 域，快照跟着主数据走，避免让 work/oms 反向持有承运商归属逻辑。</p>
 *
 * <p>口径见建表脚本 {@code sql/base/V20261215_3500_base_carrier_kpi_month.sql}。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Data
@TableName("base_carrier_kpi_month")
public class CarrierKpiMonth implements Serializable {

    private static final long serialVersionUID = 1L;

    /** ±2σ 标记：正常 */
    public static final int SIGMA_NORMAL = 0;
    /** ±2σ 标记：显著偏高 */
    public static final int SIGMA_HIGH = 1;
    /** ±2σ 标记：显著偏低 */
    public static final int SIGMA_LOW = 2;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID */
    private Long tenantId;

    /** 统计月份 yyyy-MM */
    private String statMonth;

    /** 承运商 base_carrier.id */
    private Long carrierId;

    /** 承运商名称快照 */
    private String carrierName;

    /** 承接趟次（应付行数） */
    private Integer taskCount;

    /** 准时到达趟次 */
    private Integer onTimeCount;

    /** 晚到趟次 */
    private Integer lateCount;

    /** 准时率%，无趟次为 null */
    private BigDecimal onTimeRate;

    /** 责任方为承运商的理赔次数 */
    private Integer exceptionCount;

    /** 异常定责率%，无趟次为 null */
    private BigDecimal exceptionRate;

    /** 赔付金额合计 */
    private BigDecimal claimAmount;

    /** ±2σ 标记：0 正常 / 1 显著偏高 / 2 显著偏低 */
    private Integer sigmaFlag;

    /** 准时率 z 分数 */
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
