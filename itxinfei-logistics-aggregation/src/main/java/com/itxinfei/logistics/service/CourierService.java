package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.common.utils.PageResponse;

/**
 * 快递员取派件任务聚合查询服务。
 */
public interface CourierService {

    /**
     * 按快递员维度分页查询取/派件任务。
     *
     * @param dto 查询条件（courierId/status/taskType/keyword/date + 分页）
     * @return 分页结果
     */
    PageResponse<TaskPickupDispatchDTO> findByPage(AppCourierQueryDTO dto);

    /**
     * 抢单池分页（DIS-01 / D-56）：同网点、待人工分配、未绑定快递员、待执行的任务。
     *
     * @param dto 查询条件（orgId 必填；taskType 可选；lng/lat 可选，携带时算距离并由近到远）
     * @return 分页结果；orgId 缺失时返回空页
     */
    PageResponse<TaskPickupDispatchDTO> grabPool(AppCourierQueryDTO dto);
}
