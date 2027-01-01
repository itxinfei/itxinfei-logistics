package com.itxinfei.logistics.mapper.loadplan;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanStopOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 停靠点装卸明细 Mapper（FTL-01 多点装卸）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2027-01-01
 */
@Mapper
public interface WorkLoadPlanStopOrderMapper extends BaseMapper<WorkLoadPlanStopOrder> {
}
