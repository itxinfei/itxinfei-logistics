package com.itxinfei.logistics.mapper.station;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.station.StationCheckin;
import org.apache.ibatis.annotations.Mapper;

/**
 * 场站到场签到 Mapper（FEAT-027）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Mapper
public interface StationCheckinMapper extends BaseMapper<StationCheckin> {
}
