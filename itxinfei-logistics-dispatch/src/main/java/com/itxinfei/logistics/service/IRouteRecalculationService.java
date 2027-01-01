package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.RecalcResult;
import com.itxinfei.logistics.entity.RoutePlanEntity;

/**
 * 路径重算服务（M3 智能路径重算，《113》§SPEC-2/§SPEC-3）
 *
 * <p>口径说明（2026-12-30 拍板）：本项目干线路线的载体是排线的 {@code line_id}
 * （base_transport_line，机构到机构），不存轨迹点串，因此本服务的「重算」=
 * 在同一对起终点机构下重选一条更优直达线路，而不是几何投影裁剪剩余路径。</p>
 *
 * <p>重算结论不会立刻改在途执行单：先写排线的 {@code pending_*} 字段进入
 * 「待调度确认」，由调度确认（{@link #confirm}）或超过确认窗口自动生效
 * （XXL-Job {@code routeRecalcApplyJob}）；驳回（{@link #reject}）保留原线路。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
public interface IRouteRecalculationService {

    /**
     * 触发一次路径重算
     *
     * @param transportTaskId 运输任务id（告警携带，可空）
     * @param truckId         车辆id（可空）
     * @param reason          触发原因：DEVIATE_ROUTE / ETA_DEVIATION
     * @param message         告警文案（留作调度端展示）
     * @return 处理结论（含关联到的排线与建议线路）
     */
    RecalcResult recalculate(Long transportTaskId, Long truckId, String reason, String message);

    /**
     * 调度手动触发重算（《113》§SPEC-3.2「手动触发重算」）
     *
     * <p>与告警触发同一套流程（频控/候选/评分/阈值），区别只是原因码为 MANUAL、
     * 且要求排线已指派（在途）。</p>
     *
     * @param planId     排线id
     * @param operatorId 操作人id（用于版本历史留痕与事件 triggeredBy）
     * @return 处理结论
     */
    RecalcResult recalculateByPlan(Long planId, Long operatorId);

    /**
     * 已定位排线的重算主入口（《113》§SPEC-2/§SPEC-3）。
     *
     * <p>两个触发端（告警事件、调度手动）都收敛到这里，频控由
     * {@code @RouteRecalcRateLimit} 声明式施加，语义见该注解。</p>
     *
     * @param plan   已定位的在途排线（调用方保证 status=已指派）
     * @param reason 触发原因码
     * @return 处理结论
     */
    RecalcResult recalculatePlan(RoutePlanEntity plan, String reason);

    /**
     * 调度确认建议：把 pending 线路切为生效（line_id/total_distance 更新，版本 +1）
     *
     * @param planId     排线id
     * @param operatorId 操作人id（可空：定时任务自动生效时传 null）
     */
    void confirm(Long planId, Long operatorId);

    /**
     * 调度驳回建议：保持原线路，仅把重算状态置为已驳回
     *
     * @param planId     排线id
     * @param operatorId 操作人id
     * @param reason     驳回原因（记入备注，便于追溯）
     */
    void reject(Long planId, Long operatorId, String reason);
}
