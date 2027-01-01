package com.itxinfei.logistics.mapper.user;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.user.XfTruckDriver;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * <p>
 * 驾龄  Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-20
 */
@Mapper
public interface XfTruckDriverMapper extends BaseMapper<XfTruckDriver> {

    /**
     * 更新司机<b>在岗状态</b>（CAP-02 / C14b）。
     *
     * <p>按司机档案主键 id 更新，只改 duty_status 一列；走当前租户隔离。</p>
     *
     * @param driverId   司机档案主键 id（base_truck_driver.id）
     * @param dutyStatus 在岗状态：1 在岗 / 0 离岗
     * @return 受影响行数（0 表示档案不存在或已删除）
     */
    @Update("UPDATE base_truck_driver SET duty_status = #{dutyStatus} WHERE id = #{driverId} AND deleted = 0")
    int updateDutyStatus(@Param("driverId") Long driverId, @Param("dutyStatus") Integer dutyStatus);
}
