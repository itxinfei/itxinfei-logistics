package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.CostTimeSlotRate;
import org.apache.ibatis.annotations.Mapper;

/**
 * 取件时段费率 Mapper（卡 A-2 / C24）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-29
 */
@Mapper
public interface CostTimeSlotRateMapper extends BaseMapper<CostTimeSlotRate> {
}
