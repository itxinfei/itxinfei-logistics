package com.itxinfei.logistics.service.kpi;

import com.itxinfei.logistics.entity.kpi.OpsKpiDay;

import java.util.List;
import java.util.Map;

/**
 * 运营度量日快照服务（批 0 · 0.1 埋点）。
 *
 * @author itxinfei
 * @since 2026-12-30
 */
public interface IOpsKpiDayService {

    /**
     * 覆盖式聚合某自然日的全部已注册指标（先删该日旧行再插本轮结果）。
     *
     * @param statDate 统计日期，格式 yyyy-MM-dd
     * @return 本次写入行数
     */
    int aggregate(String statDate);

    /**
     * 按条件查日快照（月报与看板取数）。
     *
     * @param tenantId    租户ID，null 表示不限（仅内部/超管场景）
     * @param startDate   起始日期（含），yyyy-MM-dd
     * @param endDate     结束日期（含），yyyy-MM-dd
     * @param metricCode  指标编码，null 表示全部
     */
    List<OpsKpiDay> list(Long tenantId, String startDate, String endDate, String metricCode);

    /**
     * 月报：按指标分组汇总某自然月（计数类求和、比率/时长类按样本加权平均）。
     *
     * @param tenantId 租户ID
     * @param month    月份，格式 yyyy-MM
     */
    Map<String, Object> monthlyReport(Long tenantId, String month);
}
