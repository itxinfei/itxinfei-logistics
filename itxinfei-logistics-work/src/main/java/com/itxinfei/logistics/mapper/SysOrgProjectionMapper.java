package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.SysOrgProjection;
import org.apache.ibatis.annotations.Mapper;

/**
 * sys_org 只读投影 Mapper（111 取网点层级/经营性质；不写）
 */
@Mapper
public interface SysOrgProjectionMapper extends BaseMapper<SysOrgProjection> {
}
