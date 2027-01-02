package com.itxinfei.logistics.service.support.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.mapper.support.XfTruckMaintenanceMapper;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.service.support.IPdTruckMaintenanceService;
import com.itxinfei.logistics.common.utils.PageQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 车辆维保/保险/违章登记服务实现（CMP）。
 *
 * @author itxinfei（心飞为你飞）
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

    @Autowired
    private XfTruckMapper truckMapper;

    @Override
    public Map<Long, String> loadPlateMap(List<XfTruckMaintenance> records) {
        List<Long> truckIds = records.stream()
                .map(XfTruckMaintenance::getTruckId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (truckIds.isEmpty()) {
            return Map.of();
        }
        return truckMapper.selectByIds(truckIds).stream()
                .filter(truck -> truck.getId() != null && truck.getLicensePlate() != null)
                .collect(Collectors.toMap(XfTruck::getId, XfTruck::getLicensePlate, (a, b) -> a));
    }

    @Override
    public String loadPlate(Long truckId) {
        if (truckId == null) {
            return null;
        }
        XfTruck truck = truckMapper.selectById(truckId);
        return truck == null ? null : truck.getLicensePlate();
    }

    @Override
    public Map<Long, Map<Integer, LocalDate>> latestDueByTruckIds(List<Long> truckIds) {
        if (truckIds == null || truckIds.isEmpty()) {
            return Map.of();
        }
        // 只取两类：1 维保 / 2 保险（3 违章与到期无关）
        List<XfTruckMaintenance> records = list(new LambdaQueryWrapper<XfTruckMaintenance>()
                .in(XfTruckMaintenance::getTruckId, truckIds)
                .in(XfTruckMaintenance::getType, List.of(1, 2))
                .isNotNull(XfTruckMaintenance::getNextDate)
                .orderByDesc(XfTruckMaintenance::getRecordDate)
                .orderByDesc(XfTruckMaintenance::getId));
        Map<Long, Map<Integer, LocalDate>> result = new java.util.LinkedHashMap<>();
        for (XfTruckMaintenance record : records) {
            if (record.getTruckId() == null || record.getType() == null || record.getNextDate() == null) {
                continue;
            }
            // 内存兜底：只认 1 维保 / 2 保险（3 违章与到期无关；SQL 已过滤，此处双保险防回归）
            if (record.getType() != 1 && record.getType() != 2) {
                continue;
            }
            // 列表已按 record_date,id 倒序：每车每类型首见即最新登记，跳过其余（putIfAbsent）
            result.computeIfAbsent(record.getTruckId(), k -> new java.util.HashMap<>())
                    .putIfAbsent(record.getType(), record.getNextDate());
        }
        return result;
    }
}
