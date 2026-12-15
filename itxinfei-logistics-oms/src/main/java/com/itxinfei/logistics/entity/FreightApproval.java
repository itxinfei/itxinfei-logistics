package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.itxinfei.logistics.enums.finance.FreightApprovalStatus;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 客户运费审批单（《79》卡 H-4 / 《76》C12 POD-08 运费审批流，FR-104）。
 *
 * <p><b>为什么独立成表</b>：审批轴与账单对账轴正交——账单可能已核销而审批仍在等批，
 * 且同一账单允许"驳回后重新申请"，只有独立表才能留住每一轮痕迹（列里带 bill_no 快照）。</p>
 *
 * <p>🔴 D-27：<b>审批通过 ≠ 打款</b>。本单通过只代表内部同意付款、记账留痕；
 * 打款仍走 POD-05 结算 + 支付渠道（支付侧 2026-10-27 起保持挂起）。</p>
 *
 * <p>状态（{@link FreightApprovalStatus}）：0待审批 → 1已通过 / 2已驳回 / 3已撤回，1/2/3 为终态。
 * 流转唯一真源 {@code StateTransitionValidator#validateFreightApprovalTransition}，禁止在 Service 里另写判断。</p>
 *
 * <p>同一账单同时只允许一张"待审批"单（唯一索引 uk_bill_pending 兜住并发），
 * 驳回/撤回后可再申请一张新单。</p>
 */
@Data
@TableName("oms_freight_approval")
public class FreightApproval implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态：待审批（申请落地态） */
    public static final int STATUS_SUBMITTED = 0;
    /** 状态：已通过（终态；通过仅内部记账，不触发支付） */
    public static final int STATUS_APPROVED = 1;
    /** 状态：已驳回（终态；驳回理由必须来自 {@link FreightApprovalRejectReason} 白名单） */
    public static final int STATUS_REJECTED = 2;
    /** 状态：已撤回（终态；申请人自己撤回） */
    public static final int STATUS_WITHDRAWN = 3;

    /**
     * ID
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 账单id（oms_freight_bill.id）
     */
    private Long billId;

    /**
     * 账单号快照（账单被作废/改名后审批单仍可读）
     */
    private String billNo;

    /**
     * 客户id快照（对齐 oms_freight_bill.customer_id）
     */
    private String customerId;

    /**
     * 申请金额快照（账单应收总额，元；申请后账单若被调整，审批单仍保留申请时口径）
     */
    private BigDecimal applyAmount;

    /**
     * 状态：0待审批 1已通过 2已驳回 3已撤回
     */
    private Integer status;

    /**
     * 申请说明（申请人填，最多 200 字）
     */
    private String applyNote;

    /**
     * 申请人id
     */
    private Long applyBy;

    /**
     * 申请时间
     */
    private LocalDateTime applyTime;

    /**
     * 审批人id（驳回/通过的操作人）
     */
    private Long auditBy;

    /**
     * 审批时间
     */
    private LocalDateTime auditTime;

    /**
     * 审批意见（通过或驳回都可写，最多 200 字）
     */
    private String auditNote;

    /**
     * 驳回理由枚举名（{@link FreightApprovalRejectReason}，白名单校验；通过时为空）
     */
    private String rejectReason;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /**
     * 逻辑删除：0 未删 1 已删
     */
    @TableLogic
    private Integer deleted;
}
