package com.itxinfei.logistics.mapper.loadplan;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadPlan;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 配载方案主表 Mapper
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Mapper
public interface WorkLoadPlanMapper extends BaseMapper<WorkLoadPlan> {

    /**
     * 物理删除配载方案主行。
     *
     * <p>{@code uk_tenant_task(tenant_id, task_id)} 不含 deleted 列：逻辑删只是置 {@code deleted=1}，
     * 旧行仍占唯一键，同任务重新配载插新行会撞键报「该运输任务已生成配载方案」。
     * 因此「取消后重新配载」前必须真删历史方案行（见 {@code LoadPlanServiceImpl#confirm} 5.1 段）。</p>
     */
    @Delete("DELETE FROM work_load_plan WHERE id = #{id}")
    int physicalDeleteById(@Param("id") Long id);
}
