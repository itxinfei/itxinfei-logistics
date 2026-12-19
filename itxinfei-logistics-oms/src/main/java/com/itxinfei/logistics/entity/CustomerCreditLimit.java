package com.itxinfei.logistics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 客户授信额度（C1 支付闸门 / PAY-004「超授信进 HOLD」、PAY-008「月结额度内放行」）。
 *
 * <p>口径：D1=C「签约月结 + 授信」。本表只存额度主数据；「已用额度」不落库，
 * 由 {@code CustomerCreditLimitMapper#sumUsedAmount} 实时按未核销、未作废的应收账单汇总。</p>
 *
 * <p>注意与 {@link CustomerCredit} 区分：那是《79》E⑤ 客户价值快照（RPT-07 报表），
 * 不是额度主数据，两者语义不同，勿混用。</p>
 */
@Data
@TableName("oms_customer_credit_limit")
public class CustomerCreditLimit {

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 客户id（= oms_order.member_id / oms_freight_bill.customer_id） */
    private String clientId;

    /** 授信额度(元) */
    private BigDecimal creditAmount;

    /** 账期(天) */
    private Integer termDays;

    /** 1正常 0冻结（冻结后不再放行月结） */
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

    /** 状态常量：正常 */
    public static final int STATUS_ENABLED = 1;
    /** 状态常量：冻结 */
    public static final int STATUS_FROZEN = 0;
}
