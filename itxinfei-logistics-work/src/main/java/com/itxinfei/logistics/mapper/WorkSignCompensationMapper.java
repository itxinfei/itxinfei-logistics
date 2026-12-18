package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.WorkSignCompensation;
import org.apache.ibatis.annotations.Mapper;

/**
 * 妥投本地消息补偿表 Mapper（C2 / SIG-006）
 *
 * @author Claude Code
 * @since 2026-12-18
 */
@Mapper
public interface WorkSignCompensationMapper extends BaseMapper<WorkSignCompensation> {
}
