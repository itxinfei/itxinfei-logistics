package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
import com.itxinfei.logistics.DTO.TerminalRoutePlanPointDTO;
import com.itxinfei.logistics.entity.TaskPickupDispatch;

import java.util.List;

/**
 * 取件、派件任务信息表 服务类
 */
public interface ITaskPickupDispatchService extends IService<TaskPickupDispatch> {
    /**
     * 新增取派件任务
     *
     * @param taskPickupDispatch 取派件任务信息
     * @return 取派件任务信息
     */
    TaskPickupDispatch saveTaskPickupDispatch(TaskPickupDispatch taskPickupDispatch);

    /**
     * 获取取派件任务分页数据
     *
     * @param page     页码
     * @param pageSize 页尺寸
     * @param dispatch 查询条件
     * @return 取派件任务分页数据
     */
    IPage<TaskPickupDispatch> findByPage(Integer page, Integer pageSize, TaskPickupDispatch dispatch);

    /**
     * 获取取派件任务列表
     *
     * @param ids      取派件任务id列表
     * @param orderIds 订单id列表
     * @param dispatch 查询条件
     * @return 取派件任务列表
     */
    List<TaskPickupDispatch> findAll(List<Long> ids, List<Long> orderIds, TaskPickupDispatch dispatch);

    /**
     * 查快递员当前剩余末端停靠点（《109》末端 TSP / netty 偏离检测用）。
     *
     * <p>口径：状态为待执行(1)/进行中(2)/待确认(3)的任务；按 route_seq 升序（未排线的 NULL 排最后），
     * 同序按 id 兜底；坐标取所属网点 {@code sys_org.longitude/latitude}，网点未维护坐标为 null。</p>
     *
     * @param courierId 快递员id（sys_user.id）
     * @return 停靠点列表；courierId 为空返回空列表
     */
    List<CourierRoutePointDTO> listCourierRoutePoints(Long courierId);

    /**
     * 回写快递员末端路线顺序与预计到达时间（《109》§4.3，dispatch 求解后调用）。
     *
     * <p>口径：只更新「属于该 courierId 且状态为待执行/进行中/待确认」的任务的
     * {@code route_seq} 与 {@code planned_arrive_time}；不属于该快递员或已完成/已取消的
     * taskId 一律跳过并告警，避免越权改写他人任务。整体事务，失败全滚。</p>
     *
     * @param courierId 快递员id（sys_user.id）
     * @param points    新的顺序明细（seq 由调用方从 1 连续编号）
     * @return 实际更新的任务数
     */
    int saveCourierRoutePlan(Long courierId, List<TerminalRoutePlanPointDTO> points);

    /**
     * 抢单（DIS-01 / D-56）：快递员在兜底场景下抢领同网点「待人工分配」任务。
     *
     * <p>可抢条件（任一不满足即拒绝并抛 {@link IllegalArgumentException}）：开关
     * {@code pickup.grab.enabled} 开启；任务属快递员当前网点（不跨网点、不跨平台）；
     * 分配状态为待人工分配(3)且未绑定快递员；任务状态为待执行(1)。</p>
     *
     * <p>采用条件更新（CAS）防并发：{@code WHERE id=? AND assigned_status=3 AND courier_id IS NULL
     * AND status=1}，更新 0 行视为已被他人抢走/改派，返回业务提示而非 500。</p>
     *
     * @param id        取派任务id
     * @param courierId 抢单快递员（sys_user.id，由 BFF 从登录态取得）
     * @param orgId     快递员所属网点（sys_org.id，由 BFF 从登录态取得）
     * @return 抢单成功后的任务（已带 courierId / assignedStatus=2）
     */
    TaskPickupDispatch grab(Long id, Long courierId, Long orgId);
}
