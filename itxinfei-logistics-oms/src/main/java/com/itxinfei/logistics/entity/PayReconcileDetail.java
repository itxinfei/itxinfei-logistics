package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 渠道对账明细（PAY-04，《138》）。
 *
 * <p>一行＝一条渠道账单流水，或一条「我方有渠道无」的已付支付单。匹配结果见枚举
 * {@code PayReconcileMatchStatus}；差异（2/3/4）即对账追溯的最小载体，人工处理结论写
 * {@link #handleRemark}。</p>
 *
 * <p>口径提醒：本表不产生任何资金动作，只做比对与留痕（D-65 + Q-X46）。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@TableName("pay_reconcile_detail")
public class PayReconcileDetail implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 匹配结果：待匹配 */
    public static final int MATCH_UNMATCHED = 0;
    /** 匹配结果：已匹配 */
    public static final int MATCH_MATCHED = 1;
    /** 匹配结果：我方有渠道无 */
    public static final int MATCH_OURS_ONLY = 2;
    /** 匹配结果：渠道有我方无 */
    public static final int MATCH_CHANNEL_ONLY = 3;
    /** 匹配结果：金额不符 */
    public static final int MATCH_AMOUNT_MISMATCH = 4;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 所属批次 pay_reconcile_batch.id
     */
    private Long batchId;

    /**
     * 原始账单行号（自 1 起，便于回溯到文件；我方补入的行留空）
     */
    private Integer rowNo;

    /**
     * 渠道交易号（渠道侧流水号）
     */
    private String channelTradeNo;

    /**
     * 我方支付流水号（账单若带我方单号则填）
     */
    private String payNo;

    /**
     * 渠道账单金额（元）
     */
    private BigDecimal amount;

    /**
     * 渠道交易时间
     */
    private LocalDateTime payTime;

    /**
     * 匹配结果 0~4，见枚举 PayReconcileMatchStatus
     */
    private Integer matchStatus;

    /**
     * 匹配到的我方支付单 payment_order.id（字符串主键）
     */
    private String ourPayOrderId;

    /**
     * 匹配到的我方支付流水号（冗余展示）
     */
    private String ourPayNo;

    /**
     * 匹配到的我方支付金额
     */
    private BigDecimal ourAmount;

    /**
     * 匹配到的订单 oms_order.id
     */
    private Long orderId;

    /**
     * 订单号（导入时批量冗余，避免明细页 N+1 查询）
     */
    private String orderNo;

    /**
     * 差异处理说明（人工标注）
     */
    private String handleRemark;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
