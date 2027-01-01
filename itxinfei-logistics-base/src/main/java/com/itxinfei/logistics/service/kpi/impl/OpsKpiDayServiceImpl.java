package com.itxinfei.logistics.service.kpi;

import com.itxinfei.logistics.common.utils.IdWorker;
import com.itxinfei.logistics.entity.kpi.OpsKpiDay;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运营度量日快照服务实现（批 0 · 0.1 埋点）。
 *
 * <p><b>为什么走 JdbcTemplate 而不是 MyBatis-Plus</b>：base 装配了
 * {@code TenantLineInnerInterceptor}（不排除任何表）与机构域拦截器，跨域聚合 SQL
 * 会被强行追加业务租户条件（如给没有 tenant_id 的 {@code oms_order_exception} 也加一列），
 * 轻则结果恒空、重则 SQL 报错。度量读模型不受业务写路径管辖，故整条链走原生 SQL。</p>
 *
 * <p><b>覆盖式语义</b>：每次聚合先删该 (stat_date, metric_code) 的旧行再插本轮结果。
 * 因此「本日无数据」表现为<b>无行</b>，读取端据此显示「未采集」，绝不落 0。</p>
 *
 * @author itxinfei（心飞为你飞）
 * @since 2026-12-30
 */
@Slf4j
@Service
public class OpsKpiDayServiceImpl implements IOpsKpiDayService {

    /** 统一行映射：所有聚合 SQL 的列别名固定为 tenant_id / metric_value / sample_count / scope_note */
    private static final RowMapper<MetricRow> METRIC_ROW = (rs, rowNum) -> {
        MetricRow r = new MetricRow();
        r.tenantId = rs.getLong("tenant_id");
        r.value = rs.getBigDecimal("metric_value");
        Integer sample = rs.getObject("sample_count", Integer.class);
        r.sampleCount = sample == null ? 0 : sample;
        r.note = rs.getString("scope_note");
        return r;
    };

    private static final String INSERT_SQL = "INSERT INTO base_ops_kpi_day "
            + "(id, tenant_id, stat_date, metric_code, metric_value, sample_count, unit, scope_note, compute_time, create_time, update_time) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())";

    private final NamedParameterJdbcTemplate jdbc;
    private final IdWorker idWorker;

    public OpsKpiDayServiceImpl(NamedParameterJdbcTemplate jdbc, IdWorker idWorker) {
        this.jdbc = jdbc;
        this.idWorker = idWorker;
    }

    @Override
    public int aggregate(String statDate) {
        LocalDate date = LocalDate.parse(statDate);
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = date.plusDays(1).atStartOfDay();

        int rows = 0;
        rows += saveMetric(OpsKpiMetrics.ORDER_CREATED_COUNT, date,
                jdbc.query("SELECT tenant_id, COUNT(*) AS metric_value, COUNT(*) AS sample_count, "
                                + "NULL AS scope_note FROM oms_order "
                                + "WHERE create_time >= :start AND create_time < :end GROUP BY tenant_id",
                        params(start, end), METRIC_ROW));
        rows += saveMetric(OpsKpiMetrics.EXCEPTION_ORDER_COUNT, date,
                jdbc.query("SELECT o.tenant_id AS tenant_id, COUNT(*) AS metric_value, "
                                + "COUNT(*) AS sample_count, NULL AS scope_note "
                                + "FROM oms_order_exception e JOIN oms_order o ON o.id = e.order_id "
                                + "WHERE e.deleted = 0 AND e.create_time >= :start AND e.create_time < :end "
                                + "GROUP BY o.tenant_id",
                        params(start, end), METRIC_ROW));
        rows += saveMetric(OpsKpiMetrics.EXCEPTION_HANDLE_AVG_MIN, date,
                jdbc.query("SELECT o.tenant_id AS tenant_id, "
                                + "AVG(TIMESTAMPDIFF(SECOND, e.create_time, e.handle_time)) / 60 AS metric_value, "
                                + "COUNT(*) AS sample_count, '按处理完成日统计；仅含已处理单' AS scope_note "
                                + "FROM oms_order_exception e JOIN oms_order o ON o.id = e.order_id "
                                + "WHERE e.deleted = 0 AND e.handle_status = 2 "
                                + "AND e.handle_time >= :start AND e.handle_time < :end "
                                + "GROUP BY o.tenant_id",
                        params(start, end), METRIC_ROW));

        // 异常率：口径《55》附录 B.1.1「异常单数 ÷ 订单总数」。分子/分母同按当日 create_time、
        // 同按租户分组，避免跨租户混合；分母为 0（当日无订单）时不落行 → 页面显「未采集」。
        rows += saveMetric(OpsKpiMetrics.EXCEPTION_RATE, date,
                jdbc.query("SELECT o.tenant_id AS tenant_id, "
                                + "ROUND(COUNT(*) * 100.0 / NULLIF(d.day_orders, 0), 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按异常单创建日入日；当日异常单数÷当日订单总数（分母0=未采集）' AS scope_note "
                                + "FROM oms_order_exception e "
                                + "JOIN oms_order o ON o.id = e.order_id "
                                + "JOIN (SELECT tenant_id, COUNT(*) AS day_orders FROM oms_order "
                                + "      WHERE create_time >= :start AND create_time < :end GROUP BY tenant_id) d "
                                + "  ON d.tenant_id = o.tenant_id "
                                + "WHERE e.deleted = 0 AND e.create_time >= :start AND e.create_time < :end "
                                + "GROUP BY o.tenant_id, d.day_orders "
                                + "HAVING metric_value IS NOT NULL",
                        params(start, end), METRIC_ROW));

        // ---- work 域指标（work_task_transport，同库只读）----
        // 空驶趟次率：口径逐字对齐 RPT-06（work TruckUtilizationController /《20》§5.7），
        // 状态含 1 待执行/2 进行中/3 待确认/4 已完成，5 已取消不计。
        rows += saveMetric(OpsKpiMetrics.EMPTY_TRIP_RATE, date,
                jdbc.query("SELECT tenant_id, "
                                + "ROUND(SUM(CASE WHEN loading_status = 1 THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按 create_time 入日；分母为在途总趟次（状态1/2/3/4），分子为空载(loading_status=1)趟次' AS scope_note "
                                + "FROM work_task_transport "
                                + "WHERE status IN (1,2,3,4) AND create_time >= :start AND create_time < :end "
                                + "GROUP BY tenant_id",
                        params(start, end), METRIC_ROW));
        // 装载率：实际载重 ÷ 计划载重（重量口径）；行级 weight_utilization 仅作对照，不取均值以免小单权重大。
        rows += saveMetric(OpsKpiMetrics.LOADING_RATE, date,
                jdbc.query("SELECT tenant_id, "
                                + "ROUND(SUM(loaded_weight) * 100.0 / NULLIF(SUM(planned_weight), 0), 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按 create_time 入日；Σ实际载重÷Σ计划载重（planned_weight 全 0 时为未采集）' AS scope_note "
                                + "FROM work_task_transport "
                                + "WHERE status IN (1,2,3,4) AND create_time >= :start AND create_time < :end "
                                + "GROUP BY tenant_id",
                        params(start, end), METRIC_ROW));
        // 准时率：口径与 work TaskDashboardServiceImpl /《20》准点率一致，避免两套算法。
        // 分母只取「计划到达时间非空」的趟次：plan_arrival_time 为 NULL 时
        // `actual_arrival_time <= plan_arrival_time` 结果为 NULL，会被 CASE WHEN 计入「不准时」，
        // 把未排计划的趟次误判为迟到（2026-12-31 首份月报发现的口径瑕疵，已修）。
        rows += saveMetric(OpsKpiMetrics.ONTIME_RATE, date,
                jdbc.query("SELECT tenant_id, "
                                + "ROUND(SUM(CASE WHEN actual_arrival_time <= plan_arrival_time THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按 actual_arrival_time 入日；计划到达非空的已送达任务中实际到达≤计划到达占比（口径同《20》准点率）' AS scope_note "
                                + "FROM work_task_transport "
                                + "WHERE actual_arrival_time IS NOT NULL AND plan_arrival_time IS NOT NULL "
                                + "AND actual_arrival_time >= :start AND actual_arrival_time < :end "
                                + "GROUP BY tenant_id",
                        params(start, end), METRIC_ROW));

        // 查单成功率：客户查单成功 ÷ 查单总数（web-customer OrderTraceController 埋点上报）。
        // order_id 为字符串，CAST 回 BIGINT 关联 oms_order 取租户；解析不到的脏输入不计数。
        rows += saveMetric(OpsKpiMetrics.TRACE_QUERY_SUCCESS_RATE, date,
                jdbc.query("SELECT om.tenant_id AS tenant_id, "
                                + "ROUND(SUM(CASE WHEN l.success = 1 THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按 query_time 入日；客户查单成功÷总查单（order_id 解析不到订单的输入不计）' AS scope_note "
                                + "FROM base_trace_query_log l "
                                + "JOIN oms_order om ON om.id = CAST(l.order_id AS UNSIGNED) "
                                + "WHERE l.query_time >= :start AND l.query_time < :end "
                                + "GROUP BY om.tenant_id",
                        params(start, end), METRIC_ROW));

        // 结算准确率：口径《55》附录 B.1「对账差异笔数占比」（越低越好，目标 ≤0.5%）。
        // 数据源为 oms_freight_bill 确认时落库的 diff_flag；未落快照的历史账单不计入分母
        // （无数据按「未采集」处理，禁止以 0 冒充，D-64②）。
        rows += saveMetric(OpsKpiMetrics.SETTLEMENT_ACCURACY_RATE, date,
                jdbc.query("SELECT tenant_id AS tenant_id, "
                                + "ROUND(SUM(CASE WHEN diff_flag = 1 THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按确认日落日；对账差异笔数÷已完成对账账单数，越低越好（未落快照不计）' AS scope_note "
                                + "FROM oms_freight_bill "
                                + "WHERE deleted = 0 AND status IN (1, 2) AND diff_flag IS NOT NULL "
                                + "AND confirm_time >= :start AND confirm_time < :end "
                                + "GROUP BY tenant_id",
                        params(start, end), METRIC_ROW));

        // 对账工时：口径《55》附录 B.1.1「账单创建→确认时长」，按确认日落日。
        rows += saveMetric(OpsKpiMetrics.RECONCILE_AVG_HOURS, date,
                jdbc.query("SELECT tenant_id AS tenant_id, "
                                + "ROUND(AVG(TIMESTAMPDIFF(MINUTE, create_time, confirm_time)) / 60, 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按确认日落日；账单创建→确认平均小时数' AS scope_note "
                                + "FROM oms_freight_bill "
                                + "WHERE deleted = 0 AND status IN (1, 2) "
                                + "AND confirm_time IS NOT NULL AND create_time IS NOT NULL "
                                + "AND confirm_time >= create_time "
                                + "AND confirm_time >= :start AND confirm_time < :end "
                                + "GROUP BY tenant_id",
                        params(start, end), METRIC_ROW));

        // 调度响应时长：口径《55》B.1「订单创建→生成运输任务」。按运单取首个任务时间（MIN），
        // 关联链 work_transport_order_task → work_task_transport → work_transport_order.order_id → oms_order。
        // 复用旧任务时任务创建早于订单（算出负值）不计入，避免把「并入既有任务」误当成本次响应。
        rows += saveMetric(OpsKpiMetrics.DISPATCH_RESPONSE_MIN, date,
                jdbc.query("SELECT om.tenant_id AS tenant_id, "
                                + "ROUND(AVG(TIMESTAMPDIFF(SECOND, om.create_time, g.first_task_time)) / 60, 4) AS metric_value, "
                                + "COUNT(*) AS sample_count, "
                                + "'按首个运输任务生成日入日；订单创建→生成运输任务，复用旧任务(负值)剔除' AS scope_note "
                                + "FROM (SELECT l.transport_order_id, o.order_id, MIN(t.create_time) AS first_task_time "
                                + "FROM work_transport_order_task l "
                                + "JOIN work_task_transport t ON t.id = l.task_id AND t.deleted = 0 "
                                + "JOIN work_transport_order o ON o.id = l.transport_order_id AND o.deleted = 0 "
                                + "GROUP BY l.transport_order_id, o.order_id) g "
                                + "JOIN oms_order om ON om.id = g.order_id "
                                + "WHERE g.first_task_time >= :start AND g.first_task_time < :end "
                                + "AND g.first_task_time >= om.create_time "
                                + "GROUP BY om.tenant_id",
                        params(start, end), METRIC_ROW));

        log.info("[运营度量] {} 聚合完成，写入 {} 行", statDate, rows);
        return rows;
    }

    @Override
    public List<OpsKpiDay> list(Long tenantId, String startDate, String endDate, String metricCode) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, tenant_id, stat_date, metric_code, metric_value, sample_count, "
                        + "unit, scope_note, compute_time, create_time, update_time "
                        + "FROM base_ops_kpi_day WHERE stat_date >= :start AND stat_date <= :end");
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("start", Date.valueOf(LocalDate.parse(startDate)));
        p.put("end", Date.valueOf(LocalDate.parse(endDate)));
        if (tenantId != null) {
            sql.append(" AND tenant_id = :tenantId");
            p.put("tenantId", tenantId);
        }
        if (metricCode != null && !metricCode.trim().isEmpty()) {
            sql.append(" AND metric_code = :metricCode");
            p.put("metricCode", metricCode);
        }
        sql.append(" ORDER BY stat_date, metric_code");
        return jdbc.query(sql.toString(), p, (rs, i) -> {
            OpsKpiDay d = new OpsKpiDay();
            d.setId(rs.getLong("id"));
            d.setTenantId(rs.getLong("tenant_id"));
            d.setStatDate(rs.getObject("stat_date", LocalDate.class));
            d.setMetricCode(rs.getString("metric_code"));
            d.setMetricValue(rs.getBigDecimal("metric_value"));
            d.setSampleCount(rs.getObject("sample_count", Integer.class));
            d.setUnit(rs.getString("unit"));
            d.setScopeNote(rs.getString("scope_note"));
            d.setComputeTime(rs.getObject("compute_time", LocalDateTime.class));
            d.setCreateTime(rs.getObject("create_time", LocalDateTime.class));
            d.setUpdateTime(rs.getObject("update_time", LocalDateTime.class));
            return d;
        });
    }

    @Override
    public Map<String, Object> monthlyReport(Long tenantId, String month) {
        LocalDate from = LocalDate.parse(month + "-01");
        LocalDate to = from.plusMonths(1).minusDays(1);
        List<OpsKpiDay> days = list(tenantId, from.toString(), to.toString(), null);

        Map<String, List<OpsKpiDay>> byMetric = new LinkedHashMap<>();
        for (OpsKpiDay d : days) {
            byMetric.computeIfAbsent(d.getMetricCode(), k -> new ArrayList<>()).add(d);
        }

        List<Map<String, Object>> metrics = new ArrayList<>();
        for (Map.Entry<String, List<OpsKpiDay>> e : byMetric.entrySet()) {
            String code = e.getKey();
            List<OpsKpiDay> rows = e.getValue();

            BigDecimal valueSum = BigDecimal.ZERO;
            long sampleSum = 0;
            BigDecimal weighted = BigDecimal.ZERO;
            String note = null;
            for (OpsKpiDay r : rows) {
                note = r.getScopeNote() != null ? r.getScopeNote() : note;
                if (r.getMetricValue() == null) {
                    continue;
                }
                int sample = r.getSampleCount() == null ? 0 : r.getSampleCount();
                valueSum = valueSum.add(r.getMetricValue());
                sampleSum += sample;
                weighted = weighted.add(r.getMetricValue().multiply(BigDecimal.valueOf(sample)));
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("metricCode", code);
            item.put("name", OpsKpiMetrics.nameOf(code));
            item.put("unit", OpsKpiMetrics.unitOf(code));
            item.put("daysCovered", rows.size());
            item.put("sampleCount", sampleSum);
            item.put("scopeNote", note);
            if (isSumType(code)) {
                item.put("totalValue", scale(valueSum));
                item.put("avgValue", null);
            } else {
                // 比率/时长类：按样本数加权平均，避免「先算率再平均」的口径失真
                item.put("totalValue", null);
                item.put("avgValue", sampleSum == 0 ? null : scale(weighted.divide(BigDecimal.valueOf(sampleSum), 6, RoundingMode.HALF_UP)));
            }
            metrics.add(item);
        }

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("tenantId", tenantId);
        report.put("month", month);
        report.put("metricCount", metrics.size());
        report.put("metrics", metrics);
        return report;
    }

    /** 计数类指标按月求和；比率/时长类按月加权平均 */
    private boolean isSumType(String code) {
        return OpsKpiMetrics.ORDER_CREATED_COUNT.equals(code)
                || OpsKpiMetrics.EXCEPTION_ORDER_COUNT.equals(code)
                || OpsKpiMetrics.STATUS_CONSISTENCY.equals(code);
    }

    private static BigDecimal scale(BigDecimal v) {
        return v.setScale(4, RoundingMode.HALF_UP);
    }

    /**
     * 客户查单事件落库（查单成功率的数据源）。
     *
     * <p>由 web-customer 经 Feign 异步上报；order_id 原样存字符串（C 端协议为 String，
     * 非法输入也要留痕），聚合时再 CAST 回 BIGINT 关联 oms_order 取租户。</p>
     */
    @Override
    public void recordTraceQuery(String orderId, boolean success, String channel, String failReason) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("id", idWorker.nextId());
        p.put("orderId", orderId);
        p.put("channel", channel == null || channel.trim().isEmpty() ? "customer_app" : channel.trim());
        p.put("success", success ? 1 : 0);
        p.put("failReason", failReason != null && failReason.length() > 255
                ? failReason.substring(0, 255) : failReason);
        jdbc.update("INSERT INTO base_trace_query_log "
                        + "(id, order_id, channel, success, fail_reason, query_time, create_time) "
                        + "VALUES (:id, :orderId, :channel, :success, :failReason, NOW(), NOW())",
                p);
    }

    /**
     * 覆盖式保存单个指标：先删旧行，再批量插入。
     *
     * @return 实际插入行数（无数据返回 0，且不残留旧值）
     */
    private int saveMetric(String code, LocalDate statDate, List<MetricRow> rows) {
        jdbc.getJdbcTemplate().update(
                "DELETE FROM base_ops_kpi_day WHERE stat_date = ? AND metric_code = ?",
                Date.valueOf(statDate), code);
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        LocalDateTime now = LocalDateTime.now();
        String unit = OpsKpiMetrics.unitOf(code);
        jdbc.getJdbcTemplate().batchUpdate(INSERT_SQL, rows, rows.size(), (ps, r) -> {
            ps.setLong(1, idWorker.nextId());
            ps.setLong(2, r.tenantId);
            ps.setDate(3, Date.valueOf(statDate));
            ps.setString(4, code);
            ps.setBigDecimal(5, r.value);
            ps.setInt(6, r.sampleCount);
            ps.setString(7, unit);
            ps.setString(8, r.note);
            ps.setObject(9, now);
        });
        return rows.size();
    }

    private static Map<String, Object> params(LocalDateTime start, LocalDateTime end) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("start", start);
        p.put("end", end);
        return p;
    }

    /** 聚合查询结果行（内部载体，不落库） */
    private static final class MetricRow {
        private long tenantId;
        private BigDecimal value;
        private int sampleCount;
        private String note;
    }
}
