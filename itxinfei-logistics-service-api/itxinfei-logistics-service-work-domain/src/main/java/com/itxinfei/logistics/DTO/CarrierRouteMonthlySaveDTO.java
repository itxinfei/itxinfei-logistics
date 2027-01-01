package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 承运商固定路线包月协议保存请求（FTL-02）。
 *
 * <p>只带可编辑字段：所属承运商与固定线路建好后不允许改，改线路请终止后新建。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class CarrierRouteMonthlySaveDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 协议ID（空=新增） */
    private Long id;

    /** 承运商ID */
    private Long carrierId;

    /** 承运商名称（留空由后端按ID补快照） */
    private String carrierName;

    /** 固定线路ID */
    private Long transportLineId;

    /** 线路名称（留空由后端按ID补快照） */
    private String transportLineName;

    /** 限定车次ID（空=整条线路所有车次） */
    private Long tripsId;

    /** 车次名称（留空由后端按ID补快照） */
    private String tripsName;

    /** 包月起始日（含） */
    private LocalDate periodStart;

    /** 包月截止日（含） */
    private LocalDate periodEnd;

    /** 月包干金额 */
    private BigDecimal monthlyAmount;

    /** 每期含趟次上限（空=不限趟） */
    private Integer includedTrips;

    /** 超趟单价 */
    private BigDecimal excessUnitPrice;

    /** 每月出账日 1-28 */
    private Integer settleDay;

    /** 备注 */
    private String remark;
}
