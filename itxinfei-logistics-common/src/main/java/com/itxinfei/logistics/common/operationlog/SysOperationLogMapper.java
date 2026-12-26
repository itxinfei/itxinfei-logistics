package com.itxinfei.logistics.common.operationlog;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 操作/登录日志 Mapper（统一入口，仅写入；查询统计归 itxinfei-logistics-auth）。
 *
 * <p>放在 common 包下但会被各服务的 MyBatis-Plus 默认扫描收编（各服务启动类均在
 * {@code com.itxinfei.logistics} 根包，@Mapper 注解由 starter 自动注册），无需各模块再建副本。</p>
 */
@Mapper
public interface SysOperationLogMapper extends BaseMapper<SysOperationLog> {
}
