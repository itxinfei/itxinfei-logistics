package com.itxinfei.logistics.mapper.carrier;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.carrier.XfCarrier;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 承运商 Mapper（DSP-2）
 */
@Mapper
public interface XfCarrierMapper extends BaseMapper<XfCarrier> {

    /**
     * 跨租户扫描需关注许可证到期的承运商（CAP-01 证照到期提醒 Job 使用）。
     *
     * <p>{@link InterceptorIgnore} 关闭 base 多租户插件的 tenant_id 条件；
     * 只取「合作中且已登记许可证有效期」的承运商，暂停/黑名单/未登记证照不参与提醒。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT id, tenant_id, code, name, license_no, license_expiry, status
            FROM base_carrier
            WHERE deleted = 0 AND status = 1 AND license_expiry IS NOT NULL
            """)
    List<XfCarrier> selectAllForScan();
}
