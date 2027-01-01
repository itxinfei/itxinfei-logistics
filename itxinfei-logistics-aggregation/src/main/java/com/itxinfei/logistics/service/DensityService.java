package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.DensityDrilldownDTO;
import com.itxinfei.logistics.DTO.DensityDrilldownQueryDTO;
import com.itxinfei.logistics.DTO.DensityQueryDTO;
import com.itxinfei.logistics.DTO.HeatPointDTO;

import java.util.List;

/**
 * 热力图聚合（《92》§SPEC-3 / §4.2）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
public interface DensityService {

    /**
     * 按维度聚合网格热力点。
     *
     * @param query 已归一化的查询参数
     * @return 网格点列表；无数据返回空列表（不返回 null）
     */
    List<HeatPointDTO> heatmap(DensityQueryDTO query);

    /**
     * 点击热力桶下钻，返回 bbox 内 Top N 对象。
     *
     * @param query 已归一化的下钻参数
     * @return 明细列表；无数据返回空列表
     */
    List<DensityDrilldownDTO> drilldown(DensityDrilldownQueryDTO query);
}
