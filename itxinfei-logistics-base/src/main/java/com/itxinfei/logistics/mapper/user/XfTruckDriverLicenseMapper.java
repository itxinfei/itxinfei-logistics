package com.itxinfei.logistics.mapper.user;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.user.XfTruckDriverLicense;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 司机驾驶证表  Mapper 接口
 * </p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2019-12-20
 */
@Mapper
public interface XfTruckDriverLicenseMapper extends BaseMapper<XfTruckDriverLicense> {

    /**
     * 跨租户全量扫描未删除的驾驶证（证照到期提醒 Job 使用）。
     *
     * <p>{@link InterceptorIgnore} 关闭 base 多租户插件的 tenant_id 条件，见《81-CMP 合规实施任务卡》T1。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT id, tenant_id, driver_id, allowable_type, initial_certificate_date, valid_period,
                   license_valid_until, license_number, driver_age, license_type,
                   qualification_certificate, qualification_valid_until, pass_certificate,
                   picture, create_by, create_time, update_by, update_time, deleted
            FROM base_driver_license WHERE deleted = 0
            """)
    List<XfTruckDriverLicense> selectAllForScan();

}
