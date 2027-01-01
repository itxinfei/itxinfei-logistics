package com.itxinfei.logistics.mapper.loadplan;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.loadplan.WorkLoadScanEvent;
import org.apache.ibatis.annotations.Mapper;

/**
 * 配载装车扫码事件 Mapper（只追加）
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-11-26
 */
@Mapper
public interface WorkLoadScanEventMapper extends BaseMapper<WorkLoadScanEvent> {
}
