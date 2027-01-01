package com.itxinfei.logistics.mapper.loadplan;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanFreight;
import org.apache.ibatis.annotations.Mapper;

/**
 * 配载方案运费分摊结果 Mapper（POD-07）。
 *
 * <p>只做基础 CRUD：重算走「逻辑删除旧批次 + 批量插入新批次」，无自定义 SQL。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Mapper
public interface WorkLoadPlanFreightMapper extends BaseMapper<WorkLoadPlanFreight> {
}
