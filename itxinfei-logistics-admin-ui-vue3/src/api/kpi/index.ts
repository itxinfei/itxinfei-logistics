import request from "@/utils/request";

const BASE_URL = "/api/manager/kpi";

/**
 * 司机/承运商绩效与末端时效（《79》卡 F）。
 *
 * - 司机记分卡：POST /kpi/driver/rebuild 重算当月快照；GET /kpi/driver/page 读快照
 * - 末端时效（DIS-04）：GET /kpi/courier/timeliness，派件"接单→妥投"时长分布
 * - 承运商记分卡：POST /kpi/carrier/rebuild 聚合重算；GET /kpi/carrier/page 读快照
 *
 * 口径统一在后端：前端只展示，不自己算比率与 σ 标记。
 */

export interface KpiSigma {
  mean: number | null;
  std: number | null;
  samples: number;
  threshold: number;
}

export interface DriverKpiRow {
  id?: string;
  statMonth: string;
  driverId: string;
  driverName?: string | null;
  jobCount: number;
  completedCount: number;
  onTimeCount: number;
  lateCount: number;
  /** 准时率%，分母 0 时为 null（显示"未采集"） */
  onTimeRate: number | null;
  avgDelayMinutes: number | null;
  exceptionCount: number;
  claimAmount: number;
  /** 投诉次数：系统暂无投诉模块，当前恒 0（字段已预留） */
  complaintCount: number;
  /** 0 正常 / 1 显著偏高 / 2 显著偏低 */
  sigmaFlag: number;
  sigmaZ: number | null;
}

export interface DriverKpiSummary {
  month: string;
  driverCount: number;
  jobCount: number;
  /** 全月准时率%（有到达时间的作业为分母） */
  onTimeRate: number | null;
  exceptionCount: number;
  claimAmount: number;
  flaggedCount: number;
  collected: boolean;
}

export interface DriverKpiPageResult {
  data: DriverKpiRow[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
  summary: DriverKpiSummary;
}

export interface DriverKpiRebuildResult {
  month: string;
  driverCount: number;
  sigma: KpiSigma;
  rows: DriverKpiRow[];
  scopeNote: string;
}

export interface CourierBucket {
  label: string;
  count: number;
  ratio: number | null;
}

export interface CourierTimelinessRow {
  courierId: string;
  taskCount: number;
  avgMinutes: number;
  maxMinutes: number;
  overtimeCount: number;
  overtimeRate: number | null;
}

export interface CourierTimelinessResult {
  month: string;
  overtimeMinutes: number;
  buckets: CourierBucket[];
  total: {
    taskCount: number;
    avgMinutes: number | null;
    overtimeCount: number;
    overtimeRate: number | null;
  };
  rows: CourierTimelinessRow[];
  collected: boolean;
  scopeNote: string;
}

export interface CarrierKpiRow {
  id?: string;
  statMonth: string;
  carrierId: string;
  carrierName?: string | null;
  taskCount: number;
  onTimeCount: number;
  lateCount: number;
  onTimeRate: number | null;
  exceptionCount: number;
  exceptionRate: number | null;
  claimAmount: number;
  sigmaFlag: number;
  sigmaZ: number | null;
}

export interface CarrierKpiSummary {
  month: string;
  carrierCount: number;
  taskCount: number;
  onTimeRate: number | null;
  exceptionCount: number;
  claimAmount: number;
  flaggedCount: number;
  collected: boolean;
}

export interface CarrierKpiPageResult {
  data: CarrierKpiRow[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
  summary: CarrierKpiSummary;
}

export interface CarrierKpiRebuildResult {
  month: string;
  carrierCount: number;
  sigma: KpiSigma;
  rows: CarrierKpiRow[];
  scopeNote: string;
}

const DriverKpiAPI = {
  /** 按月重算司机绩效（覆盖式） */
  rebuild(month: string) {
    return request<unknown, DriverKpiRebuildResult>({
      url: `${BASE_URL}/driver/rebuild`,
      method: "post",
      params: { month },
    });
  },

  /** 司机绩效快照列表（后端把 counts/pages/summary 与 data 平级返回，需 raw 拿全量） */
  page(params: { page: number; pageSize: number; month?: string; driverId?: string }) {
    return request<unknown, DriverKpiPageResult>({
      url: `${BASE_URL}/driver/page`,
      method: "get",
      params,
      raw: true,
    });
  },

  /** 末端时效（派件 接单→妥投） */
  courierTimeliness(month: string) {
    return request<unknown, CourierTimelinessResult>({
      url: `${BASE_URL}/courier/timeliness`,
      method: "get",
      params: { month },
    });
  },

  /** 导出当月司机绩效数据行（CSV 由页面组装，与决策留痕/应付导出同套路） */
  exportRows(month: string) {
    return request<unknown, DriverKpiRow[]>({
      url: `${BASE_URL}/driver/export`,
      method: "get",
      params: { month },
    });
  },
};

const CarrierKpiAPI = {
  /** 按月聚合重算承运商绩效 */
  rebuild(month: string) {
    return request<unknown, CarrierKpiRebuildResult>({
      url: `${BASE_URL}/carrier/rebuild`,
      method: "post",
      params: { month },
    });
  },

  /** 承运商绩效快照列表（后端把 counts/pages/summary 与 data 平级返回，需 raw 拿全量） */
  page(params: { page: number; pageSize: number; month?: string; carrierId?: string }) {
    return request<unknown, CarrierKpiPageResult>({
      url: `${BASE_URL}/carrier/page`,
      method: "get",
      params,
      raw: true,
    });
  },
};

export { DriverKpiAPI, CarrierKpiAPI };
export default DriverKpiAPI;
