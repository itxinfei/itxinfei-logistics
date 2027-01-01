package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.TransportOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 运单表 Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2020-01-06
 */
@Mapper
public interface TransportOrderMapper extends BaseMapper<TransportOrder> {
}
