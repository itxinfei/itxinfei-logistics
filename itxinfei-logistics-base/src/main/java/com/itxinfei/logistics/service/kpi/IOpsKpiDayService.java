package com.itxinfei.logistics.service.kpi;

import com.itxinfei.logistics.entity.kpi.OpsKpiDay;

import java.util.List;
import java.util.Map;

/**
 * 运营度量日快照服务（批 0 · 0.1 埋点）。
 *
 * @author itxinfei（心飞为你飞）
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

    /**
     * 上报一次客户查单事件（度量埋点写入口，由 web-customer 经 Feign 异步调用）。
     *
     * @param orderId    订单ID（C 端协议为 String；非法输入原样留存以便留痕）
     * @param success    是否成功：true 成功 / false 失败（入参为空、越权、依赖异常等）
     * @param channel    查询渠道，空则取默认 customer_app
     * @param failReason 失败原因，成功时传 null
     */
    void recordTraceQuery(String orderId, boolean success, String channel, String failReason);
}
