package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.TaskPickupDispatch;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 取件、派件任务信息表 Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-30
 */
@Mapper
public interface TaskPickupDispatchMapper extends BaseMapper<TaskPickupDispatch> {
}
