package com.itxinfei.logistics.mapper.truck;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.truck.XfTruckLicense;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 车辆行驶证表  Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-20
 */
@Mapper
public interface XfTruckLicenseMapper extends BaseMapper<XfTruckLicense> {

    /**
     * 跨租户全量扫描未删除的行驶证（证照到期提醒 Job 使用）。
     *
     * <p>{@link InterceptorIgnore} 关闭 base 多租户插件的 tenant_id 条件，见《81-CMP 合规实施任务卡》T1。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT id, tenant_id, truck_id, engine_number, registration_date, mandatory_scrap,
                   expiration_date, overall_quality, allowable_weight, outside_dimensions,
                   validity_period, transport_certificate_number, transport_certificate_valid_until,
                   picture, create_by, create_time, update_by, update_time, deleted
            FROM base_truck_license WHERE deleted = 0
            """)
    List<XfTruckLicense> selectAllForScan();

}
