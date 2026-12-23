package com.itxinfei.logistics.service.truck.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.entity.truck.XfTruckLicense;
import com.itxinfei.logistics.mapper.truck.XfTruckLicenseMapper;
import com.itxinfei.logistics.service.truck.IPdTruckLicenseService;
import com.itxinfei.logistics.service.truck.IPdTruckService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;

/**
 * 车辆行驶证 服务实现类
 */
@Service
public class XfTruckLicenseServiceImpl extends ServiceImpl<XfTruckLicenseMapper, XfTruckLicense>
        implements IPdTruckLicenseService {

    @Autowired
    private IPdTruckService truckService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public XfTruckLicense saveTruckLicense(XfTruckLicense xfTruckLicense) {
        if (xfTruckLicense.getId() == null) {
            baseMapper.insert(xfTruckLicense);
            // 回填车辆上的行驶证关联字段
            if (xfTruckLicense.getTruckId() != null) {
                XfTruck truck = truckService.getById(xfTruckLicense.getTruckId());
                if (truck != null) {
                    truck.setTruckLicenseId(xfTruckLicense.getId());
                    truckService.updateById(truck);
                }
            }
        } else {
            baseMapper.updateById(xfTruckLicense);
        }
        return xfTruckLicense;
    }

    @Override
    public List<XfTruckLicense> listByTruckIds(List<Long> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return Collections.emptyList();
        }
        return list(new LambdaQueryWrapper<XfTruckLicense>()
                .in(XfTruckLicense::getTruckId, truckIds));
    }
}
