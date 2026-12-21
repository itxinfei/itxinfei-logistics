package com.itxinfei.logistics.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.auth.entity.StaffOfflineSyncRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 网点离线操作同步记录 Mapper（《110》§2.5）。走租户插件自动隔离。
 */
@Mapper
public interface StaffOfflineSyncRecordMapper extends BaseMapper<StaffOfflineSyncRecord> {
}
