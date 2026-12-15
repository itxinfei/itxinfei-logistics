package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.DriverKpiMonth;
import org.apache.ibatis.annotations.Mapper;

/**
 * 司机月度绩效快照 Mapper（《79》卡 F ①）。
 *
 * <p>只有单表读写，归集逻辑全在 Service 里，不写自定义 SQL。</p>
 */
@Mapper
public interface DriverKpiMonthMapper extends BaseMapper<DriverKpiMonth> {
}
