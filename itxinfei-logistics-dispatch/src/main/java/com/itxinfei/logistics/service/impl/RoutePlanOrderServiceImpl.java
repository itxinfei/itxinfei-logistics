package com.itxinfei.logistics.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.itxinfei.logistics.entity.RoutePlanOrderEntity;
import com.itxinfei.logistics.mapper.RoutePlanOrderMapper;
import com.itxinfei.logistics.service.IRoutePlanOrderService;
import org.springframework.stereotype.Service;

/**
 * 人工排线明细服务实现（FEAT-006）
 */
@Service
public class RoutePlanOrderServiceImpl extends ServiceImpl<RoutePlanOrderMapper, RoutePlanOrderEntity>
        implements IRoutePlanOrderService {
}
