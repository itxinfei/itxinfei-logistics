package com.itxinfei.logistics.entity.support;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 车辆油耗登记（《79》卡 E ① RPT-02 油耗报表的数据底座）。
 *
 * <p>产品边界：自动采集（OBD / 油感）属硬件域 P2-10，本表只落人工登记与后续油卡导入；
 * 现阶段 source 恒为 {@link #SOURCE_MANUAL}。</p>
 *
 * <p>口径：百公里油耗 = {@code fuelVolume / mileage * 100}，按车辆或车队汇总时必须
 * <b>先分别累加油量与里程再相除</b>（Σ油量/Σ里程×100），不能对每次的百公里油耗取平均，
 * 否则短途小样本会把均值带偏。mileage 为 0 的记录不允许入库（表上有 CHECK 兜底）。</p>
 */
@Data
@TableName("base_truck_fuel")
public class XfTruckFuel {

    /** 来源：手工登记（当前唯一在用） */
    public static final int SOURCE_MANUAL = 1;
    /** 来源：OBD 自动采集（预留，硬件域 P2-10） */
    public static final int SOURCE_OBD = 2;
    /** 来源：油卡导入（预留） */
    public static final int SOURCE_CARD = 3;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID */
    private Long tenantId;

    /** 车辆 base_truck.id */
    private Long truckId;

    /** 统计日期（加油日或结算日），报表按月归属 */
    private LocalDate fuelDate;

    /** 本次区间行驶里程(km)，百公里油耗的分母，必须 > 0 */
    private BigDecimal mileage;

    /** 加油量(L) */
    private BigDecimal fuelVolume;

    /** 油费金额(元)，可空（月结时补） */
    private BigDecimal amount;

    /** 来源：1手工 2OBD 3油卡 */
    private Integer source;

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
