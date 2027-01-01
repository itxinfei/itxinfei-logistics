package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.entity.TaskTransport;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * <p>
 * 运输任务表 Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-01-08
 */
@Mapper
public interface TaskTransportMapper extends BaseMapper<TaskTransport> {

    /**
     * 扫描"预计时效偏离"的在途任务（《79》卡 H-2 / DSP-05 ETA）
     *
     * <p><b>为什么在这里裸写 SQL 并跳租户插件</b>：调用方是 dispatch 的 XXL 定时任务，
     * 属于"系统级扫描"，请求头里没有登录态也没有 tenantId，走多租户拦截器会拼出
     * {@code tenant_id = 0} 而恒查不到数据。所以此处显式 {@code @InterceptorIgnore(tenantLine = "true")}
     * 跨租户扫描，由上层按记录回填租户（ETC 告警按任务维度落库，本身不带租户过滤需求）。</p>
     *
     * <p>判定口径：在途（status=2 PROCESSING）+ 尚未到达（actual_arrival_time 为空）
     * + 有计划到达时间且已早于"当前时间 − 阈值分钟"。只判时间维度，
     * 与偏航（DEVIATE_ROUTE，空间维度）不互相触发。</p>
     *
     * @param threshold 判定边界：plan_arrival_time 早于该时刻即算偏离
     * @param limit     单次扫描上限，防止大表一次全捞
     * @return 超期在途任务（按计划到达时间升序，最久的排最前）
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM work_task_transport "
            + "WHERE deleted = 0 AND status = 2 AND actual_arrival_time IS NULL "
            + "AND plan_arrival_time IS NOT NULL AND plan_arrival_time < #{threshold} "
            + "ORDER BY plan_arrival_time ASC LIMIT #{limit}")
    List<TaskTransport> selectEtaOverdue(@Param("threshold") LocalDateTime threshold,
                                         @Param("limit") int limit);
}
