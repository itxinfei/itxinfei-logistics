package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.CarrierPayable;
import org.apache.ibatis.annotations.Mapper;

/**
 * 承运商应付 Mapper（《79》卡 D）
 */
@Mapper
public interface CarrierPayableMapper extends BaseMapper<CarrierPayable> {
}
