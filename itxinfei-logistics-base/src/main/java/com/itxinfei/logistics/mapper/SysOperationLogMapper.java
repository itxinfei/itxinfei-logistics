package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.SysOperationLog;
import org.apache.ibatis.annotations.Mapper;

/**
 * 操作/登录日志 Mapper（跨服务审计埋点：仅写入，查询归 itxinfei-logistics-auth 统一出口）。
 */
@Mapper
public interface SysOperationLogMapper extends BaseMapper<SysOperationLog> {
}