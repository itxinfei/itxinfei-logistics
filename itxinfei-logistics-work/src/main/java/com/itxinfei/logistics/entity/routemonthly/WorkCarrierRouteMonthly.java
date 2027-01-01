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
 * 承运商固定路线包月协议（FTL-02）。
 *
 * <p>业务口径（无独立需求文档，按代码现状 + 行业通行做法推导，见 sql/V20270101_1800_carrier_route_monthly.sql）：
 * <ul>
 *   <li>一个协议 = 一家承运商承包一条固定线路（可再限定某个车次），按<b>月</b>付固定包干费；</li>
 *   <li>{@code includedTrips} 非空表示当期含 N 趟，超出按 {@code excessUnitPrice} 另计；
 *       为空表示不限趟，不产生超趟费；</li>
 *   <li>趟次只认 {@code work_load_plan} 里同一承运商 + 同一线路、状态「已封签/已卸车」、
 *       计划发车时间落在计费月内的配载方案（未发车、取消的不计）；</li>
 *   <li>同一协议同一计费月只出一张核销单（库级 uk 兜底），作废后才可重建。</li>
 * </ul>
 *
 * <p>{@code tenant_id} 不映射，由多租户插件自动注入与过滤。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
@TableName("work_carrier_route_monthly")
public class WorkCarrierRouteMonthly implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 协议状态：生效 */
    public static final int STATUS_ACTIVE = 1;
    /** 协议状态：已终止 */
    public static final int STATUS_TERMINATED = 0;

    /** 终止原因最大长度 */
    public static final int MAX_REASON_LENGTH = 200;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 承运商ID base_carrier.id */
    private Long carrierId;

    /** 承运商名称快照 */
    private String carrierName;

    /** 固定线路ID base_transport_line.id */
    private Long transportLineId;

    /** 线路名称快照 */
    private String transportLineName;

    /** 限定车次ID（NULL=整条线路所有车次） */
    private Long tripsId;

    /** 车次名称快照 */
    private String tripsName;

    /** 包月起始日（含） */
    private LocalDate periodStart;

    /** 包月截止日（含） */
    private LocalDate periodEnd;

    /** 月包干金额（元/月） */
    private BigDecimal monthlyAmount;

    /** 每期含趟次上限（NULL=不限趟） */
    private Integer includedTrips;

    /** 超趟单价（元/趟） */
    private BigDecimal excessUnitPrice;

    /** 每月出账日 1-28（NULL=未约定） */
    private Integer settleDay;

    /** 状态 1生效 0已终止 */
    private Integer status;

    /** 终止原因 */
    private String terminateReason;

    /** 终止时间 */
    private LocalDateTime terminateTime;

    private String remark;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
