package com.itxinfei.logistics.service.truck.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.common.utils.Constant;
import com.itxinfei.logistics.entity.truck.XfTruck;
import com.itxinfei.logistics.mapper.truck.XfTruckMapper;
import com.itxinfei.logistics.service.truck.IPdTruckService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 车辆 服务实现类
 */
@Slf4j
@Service
public class XfTruckServiceImpl extends ServiceImpl<XfTruckMapper, XfTruck> implements IPdTruckService {

    @Override
    public XfTruck saveTruck(XfTruck xfTruck) {
        if (StringUtils.isNotBlank(xfTruck.getLicensePlate())) {
            // 同一车牌在租户内唯一（uk_tenant_plate 兜底并发）
            Long dup = lambdaQuery()
                    .eq(XfTruck::getLicensePlate, xfTruck.getLicensePlate())
                    .count();
            if (dup != null && dup > 0) {
                throw new IllegalArgumentException("车牌号已存在：" + xfTruck.getLicensePlate());
            }
        }
        try {
            baseMapper.insert(xfTruck);
        } catch (DuplicateKeyException e) {
            // 并发建档被唯一键拦截，转成业务提示而不是 500
            log.info("车辆并发建档触发唯一键: licensePlate={}", xfTruck.getLicensePlate());
            throw new IllegalArgumentException("车牌号已存在：" + xfTruck.getLicensePlate());
        }
        return xfTruck;
    }

    @Override
    public IPage<XfTruck> findByPage(Integer page, Integer pageSize, Long truckTypeId, String licensePlate,
                                     Long fleetId) {
        Page<XfTruck> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<XfTruck> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.isNotEmpty(licensePlate)) {
            wrapper.like(XfTruck::getLicensePlate, licensePlate);
        }
        if (truckTypeId != null) {
            wrapper.eq(XfTruck::getTruckTypeId, truckTypeId);
        }
        if (fleetId != null) {
            wrapper.eq(XfTruck::getFleetId, fleetId);
        }
        wrapper.eq(XfTruck::getStatus, Constant.DATA_DEFAULT_STATUS);
        wrapper.orderBy(true, false, XfTruck::getId);
        return baseMapper.selectPage(iPage, wrapper);
    }

    @Override
    public IPage<XfTruck> findByPageByFleetIds(Integer page, Integer pageSize, Long truckTypeId, String licensePlate,
                                               List<Long> fleetIds) {
        Page<XfTruck> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        // 车队ID列表为空（名称未匹配到任何车队）时直接返回空页
        if (fleetIds == null || fleetIds.isEmpty()) {
            return iPage;
        }
        LambdaQueryWrapper<XfTruck> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.isNotEmpty(licensePlate)) {
            wrapper.like(XfTruck::getLicensePlate, licensePlate);
        }
        if (truckTypeId != null) {
            wrapper.eq(XfTruck::getTruckTypeId, truckTypeId);
        }
        wrapper.in(XfTruck::getFleetId, fleetIds);
        wrapper.eq(XfTruck::getStatus, Constant.DATA_DEFAULT_STATUS);
        wrapper.orderBy(true, false, XfTruck::getId);
        return baseMapper.selectPage(iPage, wrapper);
    }

    @Override
    public List<XfTruck> findAll(List<Long> ids, Long fleetId) {
        LambdaQueryWrapper<XfTruck> wrapper = new LambdaQueryWrapper<>();
        if (ids != null && !ids.isEmpty()) {
            wrapper.in(XfTruck::getId, ids);
        }
        if (fleetId != null) {
            wrapper.eq(XfTruck::getFleetId, fleetId);
        }
        wrapper.eq(XfTruck::getStatus, Constant.DATA_DEFAULT_STATUS);
        wrapper.orderBy(true, false, XfTruck::getId);
        return baseMapper.selectList(wrapper);
    }

    @Override
    public Integer count(Long fleetId) {
        LambdaQueryWrapper<XfTruck> wrapper = new LambdaQueryWrapper<>();
        if (fleetId != null) {
            wrapper.eq(XfTruck::getFleetId, fleetId);
        }
        wrapper.eq(XfTruck::getStatus, Constant.DATA_DEFAULT_STATUS);
        return Math.toIntExact(baseMapper.selectCount(wrapper));
    }

    @Override
    public void disableById(Long id) {
        // 仅更新 status 列：业务字段配了 FieldStrategy.ALWAYS，用实体 updateById 会把未赋值字段一并置 null
        lambdaUpdate().set(XfTruck::getStatus, Constant.DATA_DISABLE_STATUS)
                .eq(XfTruck::getId, id).update();
    }

    @Override
    public boolean updateHeartbeat(Long truckId, LocalDateTime heartbeatTime) {
        if (truckId == null || heartbeatTime == null) {
            return false;
        }
        return baseMapper.updateHeartbeat(truckId, heartbeatTime) > 0;
    }

    @Override
    public int markOfflineByHeartbeat(LocalDateTime threshold) {
        if (threshold == null) {
            return 0;
        }
        return baseMapper.markOfflineByHeartbeat(threshold);
    }

    @Override
    public boolean updateTaskStatus(Long truckId, Integer taskStatus) {
        // 只接受 0/1：任务态是枚举语义，脏值（如 2、null）会让调度端判断"这车到底能不能派"时失准
        if (truckId == null || taskStatus == null || (taskStatus != 0 && taskStatus != 1)) {
            return false;
        }
        return baseMapper.updateTaskStatus(truckId, taskStatus) > 0;
    }

    @Override
    public boolean updateFault(Long truckId, Integer fault) {
        // 只接受 0/1：故障态是门禁输入，脏值（2、null）会让调度端无法判定「这车到底能不能派」
        if (truckId == null || fault == null || (fault != 0 && fault != 1)) {
            return false;
        }
        return baseMapper.updateFault(truckId, fault) > 0;
    }
}
