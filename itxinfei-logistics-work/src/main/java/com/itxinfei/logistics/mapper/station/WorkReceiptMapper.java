package com.itxinfei.logistics.mapper.station;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.station.WorkReceipt;
import org.apache.ibatis.annotations.Mapper;

/**
 * 回单管理 Mapper（FEAT-028）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-20
 */
@Mapper
public interface WorkReceiptMapper extends BaseMapper<WorkReceipt> {
}
