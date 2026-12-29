package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 补贴月结派件明细（快照）—— 111。
 *
 * <p>每笔妥投一行，供结算详情追溯；重算时随结算头一并软删重插。
 * 数据源为 {@code work_pickup_dispatch_task}，妥投时间取任务的 actual_end_time。</p>
 */
@Data
@TableName("subsidy_settlement_detail")
public class SubsidySettlementDetail implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 结算单ID（subsidy_settlement.id） */
    private Long settlementId;

    /** 末端取派任务ID（work_pickup_dispatch_task.id） */
    private Long pickupDispatchTaskId;

    /** 订单ID（oms_order.id） */
    private Long orderId;

    /** 妥投时间（任务.actual_end_time） */
    private LocalDateTime signTime;

    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
