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
 * 车辆维保/保险/违章登记（CMP 卡 A，三类合并一张表，type 区分，见《07》§11.9 /《81》T3）。
 *
 * <p>type：1 维保 / 2 保险 / 3 违章。</p>
 */
@Data
@TableName("base_truck_maintenance")
public class XfTruckMaintenance {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID */
    private Long tenantId;

    /** 车辆 base_truck.id */
    private Long truckId;

    /** 记录类型：1 维保 / 2 保险 / 3 违章 */
    private Integer type;

    /** 项目（如 二级保养 / 交强险 / 超速违章） */
    private String item;

    /** 记录日期（维保/保险投保日、违章发生日） */
    private LocalDate recordDate;

    /** 下次到期日（维保下次保养、保险到期日） */
    private LocalDate nextDate;

    /** 保险单号（type=2 保险时登记；展示脱敏 CMP-03④，《55》§6.22） */
    private String policyNo;

    /** 金额（维保/保险费用） */
    private BigDecimal amount;

    /** 备注（违章处理结果等） */
    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
