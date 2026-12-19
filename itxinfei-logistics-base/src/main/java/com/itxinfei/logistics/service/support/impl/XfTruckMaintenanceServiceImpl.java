package com.itxinfei.logistics.service.support.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
import com.itxinfei.logistics.mapper.support.XfTruckMaintenanceMapper;
import com.itxinfei.logistics.service.support.IPdTruckMaintenanceService;
import com.itxinfei.logistics.common.utils.PageQuery;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/**
 * 车辆维保/保险/违章登记服务实现（CMP）。
 *
 * @author itxinfei
 * @since 2026-12-09
 */
@Service
public class XfTruckMaintenanceServiceImpl
        extends ServiceImpl<XfTruckMaintenanceMapper, XfTruckMaintenance>
        implements IPdTruckMaintenanceService {

    @Override
    public IPage<XfTruckMaintenance> pageByCond(Integer page, Integer pageSize, Long truckId, Integer type,
                                                LocalDate startDate, LocalDate endDate) {
        LambdaQueryWrapper<XfTruckMaintenance> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(truckId != null, XfTruckMaintenance::getTruckId, truckId)
                .eq(type != null, XfTruckMaintenance::getType, type)
                .ge(startDate != null, XfTruckMaintenance::getRecordDate, startDate)
                .le(endDate != null, XfTruckMaintenance::getRecordDate, endDate)
                .orderByDesc(XfTruckMaintenance::getRecordDate)
                .orderByDesc(XfTruckMaintenance::getId);
        return page(new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize)), wrapper);
    }

    @Override
    public XfTruckMaintenance saveRecord(XfTruckMaintenance record) {
        save(record);
        return record;
    }

    @Override
    public void updateRecord(XfTruckMaintenance record) {
        if (record.getId() == null) {
            throw new IllegalArgumentException("登记记录 id 不能为空");
        }
        updateById(record);
    }

    @Override
    public void deleteRecord(Long id) {
        removeById(id);
    }
}
