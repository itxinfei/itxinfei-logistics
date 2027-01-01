package com.itxinfei.logistics.mapper.loadplan;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlanOrder;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 配载方案装车清单 Mapper
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Mapper
public interface WorkLoadPlanOrderMapper extends BaseMapper<WorkLoadPlanOrder> {

    /**
     * 按方案物理删除装车清单行。
     *
     * <p>与 {@link WorkLoadPlanMapper#physicalDeleteById(Long)} 配套：方案真删时清单一并真删，
     * 避免逻辑删残留成永久孤儿数据（清单无唯一键约束问题，但保留会污染后续统计）。</p>
     */
    @Delete("DELETE FROM work_load_plan_order WHERE plan_id = #{planId}")
    int physicalDeleteByPlanId(@Param("planId") Long planId);
}
