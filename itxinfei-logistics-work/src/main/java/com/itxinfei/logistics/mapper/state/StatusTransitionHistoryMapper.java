package com.itxinfei.logistics.mapper.state;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.state.StatusTransitionHistory;
import org.apache.ibatis.annotations.Mapper;

/**
 * 状态流转历史Mapper接口
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-07-01
 */
@Mapper
public interface StatusTransitionHistoryMapper extends BaseMapper<StatusTransitionHistory> {
}
