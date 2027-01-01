package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.itxinfei.logistics.entity.RoutePlanVersionHistoryEntity;
import com.itxinfei.logistics.mapper.RoutePlanVersionHistoryMapper;
import com.itxinfei.logistics.service.IRoutePlanVersionHistoryService;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;

import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * 路线版本历史服务实现（M3《113》§SPEC-3.3）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Service
public class RoutePlanVersionHistoryServiceImpl
        extends ServiceImpl<RoutePlanVersionHistoryMapper, RoutePlanVersionHistoryEntity>
        implements IRoutePlanVersionHistoryService {

    @Override
    public boolean record(RoutePlanVersionHistoryEntity history) {
        Assert.notNull(history, "版本历史不能为空");
        Assert.notNull(history.getRoutePlanId(), "排线id不能为空");
        Assert.notNull(history.getNewLineId(), "新线路id不能为空");
        if (history.getCreateTime() == null) {
            history.setCreateTime(new Date());
        }
        return baseMapper.insert(history) > 0;
    }

    @Override
    public List<RoutePlanVersionHistoryEntity> listByPlan(Long routePlanId) {
        if (routePlanId == null) {
            return Collections.emptyList();
        }
        return baseMapper.selectList(new LambdaQueryWrapper<RoutePlanVersionHistoryEntity>()
                .eq(RoutePlanVersionHistoryEntity::getRoutePlanId, routePlanId)
                .orderByDesc(RoutePlanVersionHistoryEntity::getRouteVersion));
    }
}
