package com.itxinfei.logistics.mapper.carrier;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.carrier.CarrierKpiMonth;
import org.apache.ibatis.annotations.Mapper;

/**
 * 承运商月度绩效快照 Mapper（《79》卡 F ②），单表读写。
 */
@Mapper
public interface CarrierKpiMonthMapper extends BaseMapper<CarrierKpiMonth> {
}
