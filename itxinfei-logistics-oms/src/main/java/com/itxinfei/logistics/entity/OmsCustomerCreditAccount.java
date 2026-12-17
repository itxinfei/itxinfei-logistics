package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 客户结算信用账户（C1 支付闸门，3PL 口径 D1=C，不含 COD）
 *
 * <p>一行一个签约客户（member_id 对齐 oms_order.member_id）。散客无会员、不建账户，
 * 闸门直接按 PREPAID 处理；签约客户必须 settle_type=2(POSTPAID) 才走授信/账期校验。</p>
 *
 * <p>credit_used 为已占用授信（月结应收累计），由结算/回款流程维护；本表只提供闸门读取口径，
 * 不在下单链路里改写，避免与财务对账口径漂移。</p>
 */
@Data
@TableName("oms_customer_credit_account")
public class OmsCustomerCreditAccount implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 结算方式：预付（散客/现结） */
    public static final int SETTLE_TYPE_PREPAID = 1;

    /** 结算方式：月结（签约客户） */
    public static final int SETTLE_TYPE_POSTPAID = 2;

    /** 账户状态：启用 */
    public static final int STATUS_ENABLED = 1;

    /** 账户状态：停用 */
    public static final int STATUS_DISABLED = 0;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 客户会员ID（对齐 oms_order.member_id） */
    private Long memberId;

    /** 结算方式：1预付 2月结 */
    private Integer settleType;

    /** 授信额度（元）；为空取闸门兜底配置，默认 50000 */
    private BigDecimal creditLimit;

    /** 已占用授信（元）；为空按 0 计算 */
    private BigDecimal creditUsed;

    /** 账期天数；为空取闸门兜底配置，默认 30 */
    private Integer creditTerm;

    /** 账期起始日；为空表示不做账期拦截 */
    private LocalDate periodStart;

    /** 状态：1启用 0停用 */
    private Integer status;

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
