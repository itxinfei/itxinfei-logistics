package com.itxinfei.logistics.service.carrier;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.carrier.XfCarrierTruck;

import java.util.List;

/**
 * 外协车辆服务（DSP-2 第一期）
 */
public interface IPdCarrierTruckService extends IService<XfCarrierTruck> {

    /**
     * 挂靠新增/修改（id 空=新增；须校验承运商存在且非黑名单）
     */
    XfCarrierTruck saveTruck(XfCarrierTruck truck, Long operator);

    /**
     * 按承运商查挂靠车辆
     */
    List<XfCarrierTruck> listByCarrierId(Long carrierId);

    /**
     * 按车牌号反查承运商（《79》卡 D ① 承运商应付归集用）。
     *
     * <p>外协车辆表按车牌号挂靠（无 truck_id 外键），故用牌照做关联键；
     * 查不到返回 null，调用方据此判定"自有车队不走承运商应付"。</p>
     */
    Long findCarrierIdByPlate(String licensePlate);
}
