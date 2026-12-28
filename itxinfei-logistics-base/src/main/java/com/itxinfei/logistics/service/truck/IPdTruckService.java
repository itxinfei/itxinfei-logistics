package com.itxinfei.logistics.service.truck;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.truck.XfTruck;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 车辆 服务类
 */
public interface IPdTruckService extends IService<XfTruck> {

    /**
     * 添加车辆
     */
    XfTruck saveTruck(XfTruck xfTruck);

    /**
     * 获取车辆分页数据
     */
    IPage<XfTruck> findByPage(Integer page, Integer pageSize, Long truckTypeId, String licensePlate, Long fleetId);

    /**
     * 按多个车队ID获取车辆分页数据（车队名称查询匹配多个车队时使用）
     */
    IPage<XfTruck> findByPageByFleetIds(Integer page, Integer pageSize, Long truckTypeId, String licensePlate,
                                        List<Long> fleetIds);

    /**
     * 获取车辆列表
     */
    List<XfTruck> findAll(List<Long> ids, Long fleetId);

    /**
     * 统计车辆数量
     */
    Integer count(Long fleetId);

    /**
     * 禁用车辆
     */
    void disableById(Long id);

    /**
     * 更新车辆在线状态与心跳时间
     *
     * @param truckId       车辆主键 id
     * @param heartbeatTime 心跳时间
     * @return 是否更新成功
     */
    boolean updateHeartbeat(Long truckId, LocalDateTime heartbeatTime);

    /**
     * 批量将心跳超时车辆置为离线
     *
     * @param threshold 心跳超时阈值
     * @return 受影响行数
     */
    int markOfflineByHeartbeat(LocalDateTime threshold);

    /**
     * 更新车辆任务态（《79》卡 H-6 / CAP-02，由 work 域任务流转联动调用）
     *
     * @param truckId    车辆主键 id
     * @param taskStatus 任务态：1 任务中 / 0 空闲
     * @return 是否更新成功（车辆不存在/已删除返回 false，属正常跳过）
     */
    boolean updateTaskStatus(Long truckId, Integer taskStatus);

    /**
     * 更新车辆故障态（CAP-02 / C14b，由管理端「故障维护」调用）
     *
     * @param truckId 车辆主键 id
     * @param fault   故障态：0 无故障 / 1 故障中
     * @return 是否更新成功（车辆不存在/已删除或取值非法返回 false）
     */
    boolean updateFault(Long truckId, Integer fault);
}
