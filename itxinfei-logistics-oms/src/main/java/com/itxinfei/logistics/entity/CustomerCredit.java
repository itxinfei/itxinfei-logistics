package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 客户价值快照（《79》卡 E ⑤ RPT-07）。
 *
 * <p>这是报表快照，不是客户主数据：每次「重新归集」按统计区间重算并按 client_id 覆盖，
 * 一个客户只有一行最新结果。</p>
 *
 * <p>口径：totalAmount = 区间内该客户结算单 receivable_amount 合计（客户、应收方向）；
 * orderCount = 结算单条数；avgAmount = total / count；level 由阈值配置换算，不在本表推导。</p>
 */
@Data
@TableName("customer_credit")
public class CustomerCredit {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 租户ID */
    private Long tenantId;

    /** 客户id（oms_settlement_order.settle_object_id） */
    private String clientId;

    /** 客户等级 1~5（阈值外部化换算的结果） */
    private Integer level;

    /** 区间应收合计(元) */
    private BigDecimal totalAmount;

    /** 区间结算单条数 */
    private Integer orderCount;

    /** 单均金额(元) */
    private BigDecimal avgAmount;

    /** 统计区间起 */
    private LocalDate statStart;

    /** 统计区间止 */
    private LocalDate statEnd;

    /** 归集时间 */
    private LocalDateTime computeTime;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
