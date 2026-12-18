package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.entity.DriverJob;
import com.itxinfei.logistics.entity.TaskTransport;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 司机作业单 Mapper 接口
 * </p>
 */
@Mapper
public interface DriverJobMapper extends BaseMapper<DriverJob> {

    /**
     * 查某登录用户名下作业单对应的车辆ID集合（C4 Step 2.1 轨迹归属，只读）。
     *
     * <p>口径：{@code base_truck_driver.user_id = 当前登录用户ID}（Q3 已拍板，
     * 旧代码里把 {@code work_driver_job.driver_id} 直接当 userid 用，此处按拍板走 user_id）。
     * 只要存在未删除的作业单且任务上挂了车，就认为该车归该司机查轨迹。</p>
     *
     * <p>自定义 SQL 不经过 MP 租户插件改写，故显式带 tenantId 条件（三张表都有 tenant_id）。</p>
     *
     * @param tenantId 当前租户
     * @param userId   当前登录用户ID
     * @return 去重后的 truck_id 列表（无则空列表）
     */
    @Select("SELECT DISTINCT t.truck_id FROM work_driver_job j "
            + "JOIN base_truck_driver d ON d.id = j.driver_id AND d.deleted = 0 AND d.tenant_id = #{tenantId} "
            + "JOIN work_task_transport t ON t.id = j.task_transport_id AND t.deleted = 0 AND t.tenant_id = #{tenantId} "
            + "WHERE j.deleted = 0 AND j.tenant_id = #{tenantId} AND d.user_id = #{userId} AND t.truck_id IS NOT NULL")
    List<Long> selectTruckIdsByDriverUserId(@Param("tenantId") Long tenantId, @Param("userId") Long userId);
}
