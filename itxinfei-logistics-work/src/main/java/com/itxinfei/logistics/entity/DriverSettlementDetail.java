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
 * 司机结算逐趟明细 —— FIN-2（《21》§FIN-2 第一期定稿 2026-10-20）
 *
 * <p>uk(settlement_id, driver_job_id)：一司机作业单只入一张结算单一次，防重复归集。
 * POD-05 起 amount 按本行 pay_mode/rate_value/basis_value 快照计算：
 * 固定每趟=rate_value×1，按里程=rate_value×线路km，按提成=rate_value×订单运费合计。</p>
 */
@Data
@TableName("work_driver_settlement_detail")
public class DriverSettlementDetail implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 结算单id（work_driver_settlement.id） */
    private Long settlementId;

    /** 运输任务id（work_task_transport.id） */
    private Long taskTransportId;

    /** 司机作业单id（work_driver_job.id） */
    private Long driverJobId;

    /** 本趟金额（按计酬模式计算） */
    private BigDecimal amount;

    /** 本趟计酬基数：固定=1趟，里程=线路km，提成=订单运费合计元 */
    private BigDecimal basisValue;

    /** 本趟计酬模式快照（1固定每趟 2按里程 3按提成） */
    private Integer payMode;

    /** 本趟计酬单价快照 */
    private BigDecimal rateValue;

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
