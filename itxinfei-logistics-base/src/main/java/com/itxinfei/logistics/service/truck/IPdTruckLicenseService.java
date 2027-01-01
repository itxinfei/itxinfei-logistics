package com.itxinfei.logistics.service.truck;

import com.baomidou.mybatisplus.spring.service.IService;
import com.itxinfei.logistics.entity.truck.XfTruckLicense;

import java.util.List;

/**
 * <p>
 * 车辆行驶证表  服务类
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-20
 */
public interface IPdTruckLicenseService extends IService<XfTruckLicense> {
    /**
     * 保存车辆行驶证信息
     *
     * @param xfTruckLicense 车辆行驶证信息
     * @return 车辆行驶证信息
     */
    XfTruckLicense saveTruckLicense(XfTruckLicense xfTruckLicense);

    /**
     * 按车辆ID批量查行驶证（CMP-02 配载禁派装配用）
     *
     * @param truckIds 车辆ID列表
     * @return 行驶证列表（无匹配返回空列表）
     */
    List<XfTruckLicense> listByTruckIds(List<Long> truckIds);
}
