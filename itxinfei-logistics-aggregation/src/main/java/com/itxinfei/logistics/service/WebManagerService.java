package com.itxinfei.logistics.service;

import com.itxinfei.logistics.DTO.DriverJobDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import com.itxinfei.logistics.DTO.TaskTransportDTO;
import com.itxinfei.logistics.DTO.TransportOrderDTO;
import com.itxinfei.logistics.DTO.webManager.DriverJobQueryDTO;
import com.itxinfei.logistics.DTO.webManager.TaskPickupDispatchQueryDTO;
import com.itxinfei.logistics.DTO.webManager.TaskTransportQueryDTO;
import com.itxinfei.logistics.DTO.webManager.TransportOrderQueryDTO;
import com.itxinfei.logistics.DTO.webManager.TransportBoardDTO;
import com.itxinfei.logistics.common.utils.PageResponse;

public interface WebManagerService {
    /**
     * 获取司机作业单分页数据
     *
     * @param dto 查询参数
     * @return 司机作业单分页数据
     */
    PageResponse<DriverJobDTO> findDriverJobByPage(DriverJobQueryDTO dto);

    /**
     * 获取取派件任务分页数据
     *
     * @param dto 查询参数
     * @return 取派件分页数据
     */
    PageResponse<TaskPickupDispatchDTO> findTaskPickupDispatchJobByPage(TaskPickupDispatchQueryDTO dto);

    /**
     * 获取运单分页数据
     *
     * @param dto 查询参数
     * @return 运单分页数据
     */
    PageResponse<TransportOrderDTO> findTransportOrderByPage(TransportOrderQueryDTO dto);

    /**
     * 获取运输任务分页数据
     *
     * @param dto 查询参数
     * @return 运输任务分页数据
     */
    PageResponse<TaskTransportDTO> findTaskTransportByPage(TaskTransportQueryDTO dto);

    /**
     * 运输闭环看板聚合（DSP-01）：六阶段计数 + 任务/运单状态分布。
     *
     * @return 看板聚合数据
     */
    TransportBoardDTO findTransportBoard();
}
