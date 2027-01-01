package com.itxinfei.logistics.DTO;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 配载方案（零担拼车组）运费分摊请求（POD-07）。
 *
 * <p>{@code totalFreight} 是这车/这趟的整车运费总额（元），由调度或财务按与承运商/客户的
 * 约定口径录入；{@code strategy} 决定拆分权重：QUANTITY 按件数、WEIGHT 按重量、
 * VOLUME 按体积，留空或数据缺失时降级 EQUAL 均摊（结果里 degraded=1 并带原因）。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Data
public class LoadPlanFreightDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 整车运费总额（元），必填且不得为负 */
    private BigDecimal totalFreight;

    /** 分摊策略 QUANTITY/WEIGHT/VOLUME/EQUAL，留空按 EQUAL */
    private String strategy;
}
