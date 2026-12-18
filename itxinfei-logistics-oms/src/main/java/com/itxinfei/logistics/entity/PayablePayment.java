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
 * 应付付款单（FEAT-015）
 *
 * <p>付款流程：申请（0）→ 批准（1）→ 线下打款登记（2）。<b>遵守 D-27 红线：
 * 审批通过≠打款，不接支付通道</b>；「已支付」仅表示财务已在系统外完成对公转账并登记
 * 银行回单号，资金流不在本系统内。</p>
 *
 * <p>防重复付款：一张对账单只允许存在一张未作废的付款单，由 Service 层校验
 * （单据被作废后如需重开，走人工删除该废单）。</p>
 */
@Data
@TableName("oms_payable_payment")
public class PayablePayment implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待审批（申请后落地态） */
    public static final int STATUS_APPLYING = 0;
    /** 已批准（财务主管审批通过，等待打款） */
    public static final int STATUS_APPROVED = 1;
    /** 已支付（线下对公打款完成并登记回单号） */
    public static final int STATUS_PAID = 2;
    /** 已作废 */
    public static final int STATUS_CANCELLED = 3;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 付款单号（PP+雪花） */
    private String paymentNo;

    /** 对账单 id */
    private Long billId;

    /** 承运商 id（账单冗余，便于按承运商查） */
    private Long carrierId;

    /** 付款金额（元） */
    private BigDecimal amount;

    /** 0待审批 1已批准 2已支付 3已作废 */
    private Integer status;

    private Long applyBy;
    private LocalDateTime applyTime;

    private Long approveBy;
    private LocalDateTime approveTime;

    /** 打款登记人 */
    private Long payBy;
    /** 打款登记时间 */
    private LocalDateTime payTime;
    /** 线下打款凭证号（银行回单号） */
    private String payVoucher;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    /** 逻辑删除：0 未删 1 已删 */
    @TableLogic
    private Integer deleted;
}
