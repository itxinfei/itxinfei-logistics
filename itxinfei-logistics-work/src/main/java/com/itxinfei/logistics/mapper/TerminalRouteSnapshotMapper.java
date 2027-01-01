package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.TerminalRouteSnapshot;
import org.apache.ibatis.annotations.Mapper;

/**
 * 末端路线快照 Mapper（《109》§4.3，写入端）。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-31
 */
@Mapper
public interface TerminalRouteSnapshotMapper extends BaseMapper<TerminalRouteSnapshot> {
}
