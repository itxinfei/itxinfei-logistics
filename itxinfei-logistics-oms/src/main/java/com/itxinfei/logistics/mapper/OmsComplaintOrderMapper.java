package com.itxinfei.logistics.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.itxinfei.logistics.entity.OmsComplaintOrder;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 客服工单 Mapper（C19）。
 */
@Mapper
public interface OmsComplaintOrderMapper extends BaseMapper<OmsComplaintOrder> {

    /**
     * 按关闭时间归月，统计「已关闭且定责到司机」的工单数（KPI complaintCount 回写取数）。
     *
     * <p>口径（《86》§7.3 KPI 双轨统一）：只数 status=5 已关闭 且 fault_direction='DRIVER'
     * 且 responsible_driver_id 非空，与 EXC-01 理赔归因（monthDetail）是两个独立指标，不合并。
     * 租户过滤由多租户插件按上下文自动追加，故本方法不跳租户（rebuild 在租户上下文内调用）。</p>
     *
     * @param from 月首（含）
     * @param to   月末（含）
     * @return 每行 {driverId, cnt}
     */
    @Select("SELECT responsible_driver_id AS driverId, COUNT(*) AS cnt "
            + "FROM exc_complaint_order "
            + "WHERE deleted = 0 AND status = 5 AND fault_direction = 'DRIVER' "
            + "AND responsible_driver_id IS NOT NULL "
            + "AND resolve_time >= #{from} AND resolve_time <= #{to} "
            + "GROUP BY responsible_driver_id")
    List<Map<String, Object>> countClosedByDriverInMonth(@Param("from") LocalDateTime from,
                                                         @Param("to") LocalDateTime to);

    /**
     * 系统任务跨租户扫描未结工单（C19 Job94 SLA 监控）。
     *
     * <p>XXL-Job 线程无 HTTP 租户头，多租户插件会把普通 selectList 拼成 {@code tenant_id = 0}
     * 而漏扫真实租户数据（2026-12-26 单体 E2E general_log 实锤：库内有 tenant_id=1 的未结工单，
     * Job 却 scanned=0）。此处显式忽略租户插件扫全表，由 Service 按行 tenantId 分组并绑定
     * {@code TenantContextHolder} 后逐组处理；自定义 SQL 需手写逻辑删除条件 deleted=0。</p>
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM exc_complaint_order "
            + "WHERE deleted = 0 AND status IN (1, 2, 3, 4) AND sla_deadline IS NOT NULL")
    List<OmsComplaintOrder> selectSlaOpenAllTenants();
}
