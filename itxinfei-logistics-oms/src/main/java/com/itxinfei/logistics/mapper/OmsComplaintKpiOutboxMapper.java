package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OmsComplaintKpiOutbox;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 工单关闭 → 司机 KPI 回写本地消息表 Mapper（C19）。
 */
@Mapper
public interface OmsComplaintKpiOutboxMapper extends BaseMapper<OmsComplaintKpiOutbox> {

    /**
     * 系统任务跨租户扫描待补偿 KPI 消息（PENDING=0 / FAILED=2）。
     *
     * <p>XXL-Job 线程无 HTTP 租户头，普通 selectList 会被多租户插件拼成 tenant_id=0 漏扫；
     * 此处忽略租户插件扫全表，由 Service 按行 tenantId 分组并绑定 TenantContextHolder 后重试。
     * 2026-12-26 单体 E2E general_log 实锤 tenant_id=0 后新增。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM oms_complaint_kpi_outbox WHERE status IN (0, 2) ORDER BY create_time ASC")
    List<OmsComplaintKpiOutbox> selectPendingAllTenants();
}
