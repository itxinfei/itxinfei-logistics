package com.itxinfei.logistics.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.DTO.CourierRoutePointDTO;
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
}
