package com.itxinfei.logistics.mapper.support;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.support.XfTruckFuel;
import org.apache.ibatis.annotations.Mapper;

/**
 * 车辆油耗登记 Mapper（《79》卡 E ① RPT-02）。
 */
@Mapper
public interface XfTruckFuelMapper extends BaseMapper<XfTruckFuel> {
}
