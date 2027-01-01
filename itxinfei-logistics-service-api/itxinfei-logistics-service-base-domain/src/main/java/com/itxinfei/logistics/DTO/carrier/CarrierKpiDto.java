package com.itxinfei.logistics.DTO.carrier;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 承运商月度绩效写入/读取 DTO（《79》卡 F ②）。
 *
 * <p>由 web-manager 聚合后整批提交给 base 落库；页面读快照时同结构返回。
 * 比率字段由调用方算好传入（百分数，两位小数），base 不做二次换算，
 * 避免同一指标两处口径。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-15
 */
@Data
public class CarrierKpiDto implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 统计月份 yyyy-MM */
    private String statMonth;

    /** 承运商 id */
    private Long carrierId;

    /** 承运商名称 */
    private String carrierName;

    /** 承接趟次 */
    private Integer taskCount;

    /** 准时趟次 */
    private Integer onTimeCount;

    /** 晚到趟次 */
    private Integer lateCount;

    /** 准时率%（无趟次为 null） */
    private BigDecimal onTimeRate;

    /** 责任方=承运商的理赔次数 */
    private Integer exceptionCount;

    /** 异常定责率%（无趟次为 null） */
    private BigDecimal exceptionRate;

    /** 赔付金额合计 */
    private BigDecimal claimAmount;

    /** ±2σ 标记 0/1/2 */
    private Integer sigmaFlag;

    /** z 分数 */
    private BigDecimal sigmaZ;
}
