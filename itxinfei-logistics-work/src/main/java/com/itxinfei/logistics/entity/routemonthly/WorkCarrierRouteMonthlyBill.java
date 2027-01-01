package com.itxinfei.logistics.entity.routemonthly;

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
 * 承运商固定路线包月核销单（FTL-02）。
 *
 * <p>一张单 = 一个协议在一个计费月（{@code yyyy-MM}）的应付金额：
 * 月包干金额 + 超趟数 × 超趟单价。协议与该月无交集不开单；
 * 同协议同月唯一（库级 uk_monthly_month 兜底），作废后重建会释放明细里的趟次。</p>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("work_carrier_route_monthly_bill")
public class WorkCarrierRouteMonthlyBill implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 核销单状态：待确认 */
    public static final int STATUS_PENDING = 0;
    /** 核销单状态：已确认 */
    public static final int STATUS_CONFIRMED = 1;
    /** 核销单状态：已结算 */
    public static final int STATUS_SETTLED = 2;
    /** 核销单状态：已作废 */
    public static final int STATUS_VOID = 3;

    /** 单号前缀 */
    public static final String BILL_NO_PREFIX = "RTM";

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 核销单号 RTM+yyyyMM+序号 */
    private String billNo;

    /** 包月协议ID */
    private Long monthlyId;

    private Long carrierId;
    private String carrierName;
    private Long transportLineId;
    private String transportLineName;

    /** 计费月 yyyy-MM */
    private String billingMonth;

    /** 计费区间起（含，与协议周期取交集） */
    private LocalDate billingStart;

    /** 计费区间止（含） */
    private LocalDate billingEnd;

    /** 月包干金额快照 */
    private BigDecimal monthlyAmount;

    /** 含趟次快照（NULL=不限） */
    private Integer includedTrips;

    /** 超趟单价快照 */
    private BigDecimal excessUnitPrice;

    /** 本期计入趟次 */
    private Integer tripCount;

    /** 超趟数 */
    private Integer excessTrips;

    /** 超趟金额 */
    private BigDecimal excessAmount;

    /** 本期应付合计 = 月费 + 超趟金额 */
    private BigDecimal totalAmount;

    /** 状态 0待确认 1已确认 2已结算 3已作废 */
    private Integer status;

    private Long confirmBy;
    private LocalDateTime confirmTime;
    private LocalDateTime settleTime;
    private Long voidBy;
    private LocalDateTime voidTime;
    private String voidReason;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
