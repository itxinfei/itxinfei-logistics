package com.itxinfei.logistics.mapper.loadplan;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanStop;
import org.apache.ibatis.annotations.Mapper;

/**
 * 配载方案停靠点 Mapper（FTL-01 多点装卸）。
 *
 * <p>只做基础 CRUD：重排序列走「整批逻辑删除 + 重建」，无自定义 SQL。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Mapper
public interface WorkLoadPlanStopMapper extends BaseMapper<WorkLoadPlanStop> {
}
