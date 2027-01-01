package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.StayPoint;
import org.apache.ibatis.annotations.Mapper;

/**
 * 轨迹停留点 Mapper（《93》M7）
 *
 * <p>只靠 BaseMapper + QueryWrapper 足够：写入走 service 幂等策略（uk_truck_start），
 * 查询按车+时间范围。夜间回填在 base 用 JdbcTemplate 直写，不经本 mapper。</p>
 */
@Mapper
public interface StayPointMapper extends BaseMapper<StayPoint> {
}
