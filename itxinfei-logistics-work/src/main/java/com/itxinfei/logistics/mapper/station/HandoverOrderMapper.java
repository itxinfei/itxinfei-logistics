package com.itxinfei.logistics.mapper.station;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.station.HandoverOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * 货物交接单 Mapper（FEAT-028）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Mapper
public interface HandoverOrderMapper extends BaseMapper<HandoverOrder> {
}
