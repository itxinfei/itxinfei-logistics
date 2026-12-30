import request from "@/utils/request";

const BASE_URL = "/api/manager/kpi/ops";

/**
 * 运营度量基线（批 0 · 0.1 埋点 / 0.2 看板）。
 *
 * 数据链：base 的 XXL-Job 每日聚合 → base_ops_kpi_day → web-manager BFF
 * （OpsKpiController，权限码 kpi:ops:report / kpi:ops:day）→ 本页。
 *
 * 口径真源《55-功能需求详细规格》附录 B.1 / B.1.1（D-71）；后端常量见
 * base OpsKpiMetrics，本文件的指标清单必须与之逐条对齐。
 *
 * 「未采集」口径（D-64②）：某指标当月无任何有效快照行时，后端不会返回该项，
 * 前端用固定清单补齐并显示「未采集」，禁止以 0 冒充。
 */

/** 单个指标的展示元数据 */
export interface OpsKpiMeta {
  /** 指标编码，与 base_ops_kpi_day.metric_code / OpsKpiMetrics 一致 */
  code: string;
  name: string;
  unit: string;
  /** sum=计数类（月内求和）；avg=比率/时长类（按样本数加权平均） */
  agg: "sum" | "avg";
  /** 越低越好（如结算准确率=对账差异笔数占比），页面据此标注提示 */
  lowerBetter?: boolean;
}

/**
 * 看板固定指标清单：顺序即展示顺序，与《55》附录 B.1 / B.1.1 对齐（2026-12-30 拍板）。
 *
 * - B.1 六项：状态机一致性 / 调度响应时长 / 空驶趟次率（原「空驶率」口径已订正）/ 查单成功率 /
 *   合规红线 / 结算准确率；
 * - B.1.1 三项拆行：下单量 / 异常单数 / 异常率 / 异常平均处理时长 / 对账工时；
 * - 末尾两项（装载率 / 运输任务准时率）为实现的运营扩展项，不在附录 B 内，展示于末位。
 *
 * 后端月报只返回实际有数据的指标，缺失项由本清单补齐为「未采集」。
 */
export const OPS_KPI_METRICS: OpsKpiMeta[] = [
  {
    code: "status_consistency",
    name: "状态机一致性",
    unit: "笔",
    agg: "sum",
    lowerBetter: true,
  },
  { code: "dispatch_response_min", name: "调度响应时长", unit: "分钟", agg: "avg" },
  { code: "empty_trip_rate", name: "空驶趟次率", unit: "%", agg: "avg" },
  { code: "trace_query_success_rate", name: "查单成功率", unit: "%", agg: "avg" },
  { code: "compliance_gate_rate", name: "合规红线", unit: "%", agg: "avg" },
  {
    code: "settlement_accuracy_rate",
    name: "结算准确率",
    unit: "%",
    agg: "avg",
    lowerBetter: true,
  },
  { code: "order_created_count", name: "下单量", unit: "笔", agg: "sum" },
  { code: "exception_order_count", name: "异常单数", unit: "笔", agg: "sum" },
  { code: "exception_rate", name: "异常率", unit: "%", agg: "avg" },
  { code: "exception_handle_avg_min", name: "异常平均处理时长", unit: "分钟", agg: "avg" },
  { code: "reconcile_avg_hours", name: "对账工时", unit: "小时", agg: "avg" },
  { code: "loading_rate", name: "装载率", unit: "%", agg: "avg" },
  { code: "ontime_rate", name: "运输任务准时率", unit: "%", agg: "avg" },
];

/** 月报中的一项（后端仅返回有数据的指标） */
export interface OpsKpiMetricItem {
  metricCode: string;
  name: string;
  unit: string;
  daysCovered: number;
  sampleCount: number;
  scopeNote: string | null;
  /** 计数类月合计；比率/时长类为 null */
  totalValue: number | null;
  /** 比率/时长类按样本数加权均值；计数类为 null */
  avgValue: number | null;
}

export interface OpsKpiReport {
  tenantId: number | null;
  month: string;
  metricCount: number;
  metrics: OpsKpiMetricItem[];
}

/** 日快照行 */
export interface OpsKpiDayRow {
  id: number;
  statDate: string;
  metricCode: string;
  metricValue: number | null;
  sampleCount: number;
  unit: string;
  scopeNote: string | null;
  computeTime: string | null;
}

// 注意：base 的 /day 经 Result.put("data", List) 直接以数组作为 data（与 /report 的
// 对象结构不同），请求层剥壳后拿到的就是行数组本身，故本接口返回 OpsKpiDayRow[]。

/** 卡片模型：固定清单 + 后端实际值 */
export interface OpsKpiCard extends OpsKpiMeta {
  /** null 表示未采集（该指标当月无有效快照行） */
  value: number | null;
  sampleCount: number;
  daysCovered: number;
  scopeNote: string | null;
}

/** 把后端月报按固定清单补齐成完整卡片序列，缺项标记为未采集 */
export function toMetricCards(report: OpsKpiReport | null): OpsKpiCard[] {
  const byCode = new Map((report?.metrics ?? []).map((item) => [item.metricCode, item]));
  return OPS_KPI_METRICS.map((meta) => {
    const hit = byCode.get(meta.code);
    return {
      ...meta,
      value: hit ? (meta.agg === "sum" ? hit.totalValue : hit.avgValue) : null,
      sampleCount: hit?.sampleCount ?? 0,
      daysCovered: hit?.daysCovered ?? 0,
      scopeNote: hit?.scopeNote ?? null,
    };
  });
}

const OpsKpiAPI = {
  /** 月度运营基线报表（月报） */
  report(month: string) {
    return request<unknown, OpsKpiReport>({
      url: `${BASE_URL}/report`,
      method: "get",
      params: { month },
    });
  },

  /** 按条件查日快照（含明细与口径备注）；剥壳后为行数组 */
  day(params: { startDate?: string; endDate?: string; metricCode?: string }) {
    return request<unknown, OpsKpiDayRow[]>({
      url: `${BASE_URL}/day`,
      method: "get",
      params,
    });
  },

  /** 触发某日聚合（覆盖式幂等；补数/冒烟用，等价于 Job 带参执行） */
  aggregate(statDate: string) {
    return request<unknown, { statDate: string; rows: number }>({
      url: `${BASE_URL}/aggregate`,
      method: "post",
      params: { statDate },
    });
  },
};

export default OpsKpiAPI;
