package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.itxinfei.logistics.DTO.AppCourierQueryDTO;
import com.itxinfei.logistics.DTO.TaskPickupDispatchDTO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 快递员取派件任务聚合查询。
 *
 * <p>SQL 见 src/main/resources/mapper/CourierMapper.xml（已按 work_pickup_dispatch_task /
 * oms_order / work_transport_order 新表口径重写）；入参统一 {@code @Param("params")}，
 * 条件必须用 params.xxx 前缀，否则 courierId 过滤失效会造成越权看到全员任务。</p>
 */
@Mapper
public interface CourierMapper {

    IPage<TaskPickupDispatchDTO> findByPage(IPage<TaskPickupDispatchDTO> iPage,
                                             @Param("params") AppCourierQueryDTO dto);

    /**
     * 抢单池分页（DIS-01 / D-56）：只返回 {@code org_id=params.orgId} 且
     * {@code assigned_status=3 待人工分配、courier_id IS NULL、status=1 待执行} 的任务；
     * 携带 lng/lat 时顺带算距离并按由近到远排序。
     */
    IPage<TaskPickupDispatchDTO> findGrabPool(IPage<TaskPickupDispatchDTO> iPage,
                                              @Param("params") AppCourierQueryDTO dto);
}
