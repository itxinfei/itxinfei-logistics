package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OrderStatusHistory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 订单状态流转历史 Mapper（《112》末端节点数据源）
 */
@Mapper
public interface OrderStatusHistoryMapper extends BaseMapper<OrderStatusHistory> {
}
