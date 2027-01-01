package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.CostExpense;
import org.apache.ibatis.annotations.Mapper;

/**
 * 成本票据 Mapper（C23，《133》AC-6）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-27
 */
@Mapper
public interface CostExpenseMapper extends BaseMapper<CostExpense> {
}
