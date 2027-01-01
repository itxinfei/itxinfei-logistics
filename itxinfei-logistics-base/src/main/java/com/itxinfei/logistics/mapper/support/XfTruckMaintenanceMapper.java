package com.itxinfei.logistics.mapper.support;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.support.XfTruckMaintenance;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 车辆维保/保险/违章登记 Mapper。
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-09
 */
@Mapper
public interface XfTruckMaintenanceMapper extends BaseMapper<XfTruckMaintenance> {

    /**
     * 跨租户全量扫描有「下次到期日」的维保/保险记录（CMP-03 到期提醒 Job 使用）。
     *
     * <p>{@link InterceptorIgnore} 关闭 base 多租户插件的 tenant_id 条件；
     * 只取 type in (1 维保, 2 保险) 且 next_date 非空的记录，违章（3）不参与到期提醒。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT id, tenant_id, truck_id, type, item, record_date, next_date, amount, remark,
                   create_by, create_time, update_by, update_time, deleted
            FROM base_truck_maintenance
            WHERE deleted = 0 AND type IN (1, 2) AND next_date IS NOT NULL
            """)
    List<XfTruckMaintenance> selectAllForScan();

}
