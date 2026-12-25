package com.itxinfei.logistics.service.transportline.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.transportline.XfTransportTripsTruckDriver;
import com.itxinfei.logistics.mapper.transportline.XfTransportTripsTruckDriverMapper;
import com.itxinfei.logistics.service.transportline.IPdTransportTripsTruckDriverService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 车次-车辆-司机 关联 服务实现类
 */
@Slf4j
@Service
public class XfTransportTripsTruckDriverServiceImpl
        extends ServiceImpl<XfTransportTripsTruckDriverMapper, XfTransportTripsTruckDriver>
        implements IPdTransportTripsTruckDriverService {

    /** 批量 IN 查询上限：与 BFF 分页 pageSize 上限一致，防误传全量打爆 SQL */
    private static final int MAX_IN_BATCH = 500;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void batchSave(Long tripsId, List<XfTransportTripsTruckDriver> sourceList) {
        LambdaQueryWrapper<XfTransportTripsTruckDriver> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(XfTransportTripsTruckDriver::getTripsId, tripsId);
        // 查出操作前关系列表
        List<XfTransportTripsTruckDriver> existingList = baseMapper.selectList(wrapper);
        Map<String, XfTransportTripsTruckDriver> sourceKeyMap = new HashMap<>();
        for (XfTransportTripsTruckDriver existing : existingList) {
            sourceKeyMap.put(existing.getTripsId() + "_" + existing.getTruckId(), existing);
        }
        // 清除旧关系
        baseMapper.delete(wrapper);
        List<XfTransportTripsTruckDriver> saveList = new ArrayList<>();
        sourceList.forEach(source -> {
            XfTransportTripsTruckDriver saveData = new XfTransportTripsTruckDriver();
            BeanUtils.copyProperties(source, saveData);
            String key = source.getTripsId() + "_" + source.getTruckId();
            XfTransportTripsTruckDriver old = sourceKeyMap.get(key);
            if (old != null && saveData.getDriverId() == null) {
                saveData.setDriverId(old.getDriverId());
            }
            saveList.add(saveData);
        });
        // 同批按唯一键 (tripsId, truckId, driverId) 去重，避免请求内重复自撞 uk_trips_truck_driver
        Map<String, XfTransportTripsTruckDriver> distinct = new LinkedHashMap<>();
        for (XfTransportTripsTruckDriver saveData : saveList) {
            distinct.putIfAbsent(saveData.getTripsId() + "_" + saveData.getTruckId()
                    + "_" + saveData.getDriverId(), saveData);
        }
        // 逐条插入：并发双提交时后到者撞 uk，捕获跳过即等效成功（重复说明对方已写入）
        for (XfTransportTripsTruckDriver saveData : distinct.values()) {
            try {
                baseMapper.insert(saveData);
            } catch (DuplicateKeyException dup) {
                log.info("车次运力关联并发写入触发唯一键（已存在，跳过）: tripsId={}, truckId={}, driverId={}",
                        saveData.getTripsId(), saveData.getTruckId(), saveData.getDriverId());
            }
        }
    }

    @Override
    public List<XfTransportTripsTruckDriver> findAll(Long tripsId, Long truckId, Long driverId) {
        LambdaQueryWrapper<XfTransportTripsTruckDriver> wrapper = new LambdaQueryWrapper<>();
        if (tripsId != null) {
            wrapper.eq(XfTransportTripsTruckDriver::getTripsId, tripsId);
        }
        if (truckId != null) {
            wrapper.eq(XfTransportTripsTruckDriver::getTruckId, truckId);
        }
        if (driverId != null) {
            wrapper.eq(XfTransportTripsTruckDriver::getDriverId, driverId);
        }
        return baseMapper.selectList(wrapper);
    }

    @Override
    public List<XfTransportTripsTruckDriver> findAllByDriverIds(Collection<Long> driverIds) {
        List<Long> ids = driverIds == null ? List.of()
                : driverIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return new ArrayList<>();
        }
        // 单页最多 pageSize 个司机（BFF 上限 500），IN 规模可控；仍做上限保护避免误传全量
        if (ids.size() > MAX_IN_BATCH) {
            log.warn("按司机批量查绑定关系入参超限，截断至 {}: size={}", MAX_IN_BATCH, ids.size());
            ids = ids.subList(0, MAX_IN_BATCH);
        }
        return baseMapper.selectList(new LambdaQueryWrapper<XfTransportTripsTruckDriver>()
                .in(XfTransportTripsTruckDriver::getDriverId, ids));
    }
}
