package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.RoutePlanVersionHistoryEntity;
import org.apache.ibatis.annotations.Mapper;
import org.springframework.stereotype.Component;

/**
 * 路线版本历史 Mapper（M3《113》§SPEC-3.3）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Component
@Mapper
public interface RoutePlanVersionHistoryMapper extends BaseMapper<RoutePlanVersionHistoryEntity> {
}
