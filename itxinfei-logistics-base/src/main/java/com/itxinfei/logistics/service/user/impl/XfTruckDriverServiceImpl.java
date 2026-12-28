package com.itxinfei.logistics.service.user.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.user.XfTruckDriver;
import com.itxinfei.logistics.mapper.user.XfTruckDriverMapper;
import com.itxinfei.logistics.service.user.IPdTruckDriverService;
import com.itxinfei.logistics.common.utils.PageQuery;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 司机 服务实现类
 */
@Slf4j
@Service
public class XfTruckDriverServiceImpl extends ServiceImpl<XfTruckDriverMapper, XfTruckDriver>
        implements IPdTruckDriverService {

    @Override
    public XfTruckDriver saveTruckDriver(XfTruckDriver xfTruckDriver) {
        // userId 为空时 eq(userId, null) 恒不命中，saveOrUpdate 会变纯 insert：
        // 前端漏传 userId 就会产生无账号孤儿司机档案（R-base-007）
        if (xfTruckDriver.getUserId() == null) {
            throw new IllegalArgumentException("司机档案必须绑定账号 userId");
        }
        XfTruckDriver existing = baseMapper.selectOne(new LambdaQueryWrapper<XfTruckDriver>()
                .eq(XfTruckDriver::getUserId, xfTruckDriver.getUserId()));
        if (existing != null) {
            xfTruckDriver.setId(existing.getId());
        }
        try {
            saveOrUpdate(xfTruckDriver);
        } catch (DuplicateKeyException e) {
            // 「先查后插」在并发下两个请求都查不到、都去插，被 uk_tenant_user 拦截；
            // 转成业务提示而不是 500
            log.info("司机档案并发建档触发唯一键: userId={}", xfTruckDriver.getUserId());
            throw new IllegalArgumentException("该账号已存在司机档案：" + xfTruckDriver.getUserId());
        }
        return xfTruckDriver;
    }

    @Override
    public List<XfTruckDriver> findAll(List<Long> userIds, Long fleetId) {
        boolean hasUserIds = userIds != null && !userIds.isEmpty();
        if (!hasUserIds && fleetId == null) {
            return new ArrayList<>();
        }
        LambdaQueryWrapper<XfTruckDriver> wrapper = new LambdaQueryWrapper<>();
        if (hasUserIds) {
            wrapper.in(XfTruckDriver::getUserId, userIds);
        }
        if (fleetId != null) {
            wrapper.eq(XfTruckDriver::getFleetId, fleetId);
        }
        wrapper.orderBy(true, false, XfTruckDriver::getId);
        return baseMapper.selectList(wrapper);
    }

    @Override
    public XfTruckDriver findOne(Long userId) {
        if (userId == null) {
            return null;
        }
        return getOne(new LambdaQueryWrapper<XfTruckDriver>()
                .eq(XfTruckDriver::getUserId, userId));
    }

    @Override
    public Integer count(Long fleetId) {
        LambdaQueryWrapper<XfTruckDriver> wrapper = new LambdaQueryWrapper<>();
        if (fleetId != null) {
            wrapper.eq(XfTruckDriver::getFleetId, fleetId);
        }
        return Math.toIntExact(count(wrapper));
    }

    @Override
    public IPage<XfTruckDriver> findByPage(Integer page, Integer pageSize, Long fleetId) {
        Page<XfTruckDriver> iPage = new Page<>(PageQuery.normalizePage(page, pageSize), PageQuery.normalizeSize(page, pageSize));
        LambdaQueryWrapper<XfTruckDriver> wrapper = new LambdaQueryWrapper<>();
        if (fleetId != null) {
            wrapper.eq(XfTruckDriver::getFleetId, fleetId);
        }
        wrapper.orderBy(true, false, XfTruckDriver::getId);
        return baseMapper.selectPage(iPage, wrapper);
    }

    @Override
    public boolean updateDutyStatus(Long driverId, Integer dutyStatus) {
        // 只接受 0/1：在岗状态是配载门禁输入，脏值（2、null）会让调度端无法判定「这人能不能派」
        if (driverId == null || dutyStatus == null || (dutyStatus != 0 && dutyStatus != 1)) {
            return false;
        }
        return baseMapper.updateDutyStatus(driverId, dutyStatus) > 0;
    }
}
