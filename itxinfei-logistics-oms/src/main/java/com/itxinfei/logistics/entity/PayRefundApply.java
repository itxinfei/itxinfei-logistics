package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.itxinfei.logistics.enums.PayRefundApplyStatus;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 退款申请单（PAY-03 两级审批登记态，《137》）。
 *
 * <p>承载「发起 → 待初审 → 待终审 → 审批通过 → 线下退款已登记」的完整登记链，
 * 含两级审批人/时间/意见、线下退款凭证与冲正金额原因。状态枚举真源
 * {@code PayRefundApplyStatus}，流转图真源 {@code StateTransitionValidator}。</p>
 *
 * <p>口径提醒（D-65 + Q-X46）：真实支付渠道挂起，本表是<b>登记态</b>，
 * 「已完成」只表示线下退款已登记，不代表资金已原路退回。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Data
@TableName("pay_refund_apply")
public class PayRefundApply implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待初审 */
    public static final int STATUS_PENDING_FIRST = 1;
    /** 状态：待终审 */
    public static final int STATUS_PENDING_FINAL = 2;
    /** 状态：审批通过（待登记线下退款） */
    public static final int STATUS_APPROVED = 3;
    /** 状态：已驳回（终态） */
    public static final int STATUS_REJECTED = 4;
    /** 状态：已作废（终态） */
    public static final int STATUS_CANCELLED = 5;
    /** 状态：已完成（终态） */
    public static final int STATUS_REFUND_RECORDED = 6;

    /**
     * 主键（雪花）
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 退款申请单号 RF+yyyyMMdd+4位日序号
     */
    private String applyNo;

    /**
     * 订单ID oms_order.id
     */
    private Long orderId;

    /**
     * 支付单 payment_order.id
     */
    private String paymentOrderId;

    /**
     * 支付流水号（冗余展示）
     */
    private String payNo;

    /**
     * 支付渠道 wechat/alipay/mock
     */
    private String payChannel;

    /**
     * 申请退款金额（元）
     */
    private BigDecimal refundAmount;

    /**
     * 退款原因
     */
    private String refundReason;

    /**
     * 状态 1~6，见 {@link PayRefundApplyStatus}
     */
    private Integer status;

    /**
     * 初审人 sys_user.id
     */
    private Long firstReviewer;

    /**
     * 初审时间
     */
    private LocalDateTime firstReviewTime;

    /**
     * 初审意见（驳回时必填）
     */
    private String firstReviewRemark;

    /**
     * 终审人 sys_user.id
     */
    private Long finalReviewer;

    /**
     * 终审时间
     */
    private LocalDateTime finalReviewTime;

    /**
     * 终审意见（驳回时必填）
     */
    private String finalReviewRemark;

    /**
     * 最近一次驳回原因（冗余便于列表展示）
     */
    private String rejectReason;

    /**
     * 线下退款凭证号/回单号（登记时填）
     */
    private String voucherNo;

    /**
     * 凭证图片/回单URL（可空）
     */
    private String voucherUrl;

    /**
     * 实际线下退款金额（登记时填）
     */
    private BigDecimal actualRefundAmount;

    /**
     * 冲正金额（账单已对账/已核销时必填）
     */
    private BigDecimal reverseAmount;

    /**
     * 冲正原因（账单已对账/已核销时必填）
     */
    private String reverseReason;

    /**
     * 线下退款登记完成时间
     */
    private LocalDateTime refundFinishTime;

    /**
     * 发起人（解密后 userId）
     */
    private Long createBy;

    private LocalDateTime createTime;

    /**
     * 更新人（解密后 userId）
     */
    private Long updateBy;

    private LocalDateTime updateTime;

    /**
     * 逻辑删除：0未删 1已删
     */
    @TableLogic
    private Integer deleted;
}
