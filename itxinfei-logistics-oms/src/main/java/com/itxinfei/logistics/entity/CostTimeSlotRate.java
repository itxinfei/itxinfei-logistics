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
 * 取件时段费率（卡 A-2 / C24）。
 *
 * <p>按租户 + 时段档（字典 {@code pickup_time_slot} 的 value）配置；取件核销时
 * 命中档位即生成待审 {@code cost_expense(type=TIME_SLOT)}，bill_no = TS{订单id} 幂等。
 * {@code tenant_id} 由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Data
@TableName("cost_time_slot_rate")
public class CostTimeSlotRate implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 时段 code（字典 pickup_time_slot 的 value） */
    private String slotCode;

    /** 时段费率（元/单） */
    private BigDecimal rate;

    /** 启用：1启用 0停用 */
    private Integer enabled;

    /** 备注 */
    private String remark;

    private Long createBy;

    private LocalDateTime createTime;

    private Long updateBy;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
