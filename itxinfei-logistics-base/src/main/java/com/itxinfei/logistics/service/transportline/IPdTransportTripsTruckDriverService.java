package com.itxinfei.logistics.service.transportline;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.transportline.XfTransportTripsTruckDriver;

import java.util.Collection;
import java.util.List;

/**
 * 车次-车辆-司机 关联 服务类
 */
public interface IPdTransportTripsTruckDriverService extends IService<XfTransportTripsTruckDriver> {

    /**
     * 批量保存车次与车辆、司机关联
     *
     * @param tripsId               车次id
     * @param truckTransportTrips 关联信息列表
     */
    void batchSave(Long tripsId, List<XfTransportTripsTruckDriver> truckTransportTrips);

    /**
     * 获取车次与车辆、司机关联列表
     *
     * @param tripsId 车次id
     * @param truckId 车辆id
     * @param driverId 司机id
     */
    List<XfTransportTripsTruckDriver> findAll(Long tripsId, Long truckId, Long driverId);

    /**
     * 按司机账号 id 批量查询绑定关系（分页富化用，一次 IN 查询替代逐行单查）
     *
     * <p>空集合直接返回空列表：MP 对空 {@code IN ()} 会生成非法 SQL（1064），
     * 调用方无需自行短路。</p>
     *
     * @param driverIds 司机账号 id（sys_user.id / base_truck_driver.user_id），null 项被忽略
     * @return 命中的关系列表，无命中或入参为空返回空列表
     */
    List<XfTransportTripsTruckDriver> findAllByDriverIds(Collection<Long> driverIds);
}
