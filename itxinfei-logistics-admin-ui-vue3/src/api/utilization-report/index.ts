import request from "@/utils/request";

const BASE_URL = "/api/manager/report/truck-utilization";

/**
 * RPT-06 车辆利用率（《79》卡 E ④）
 *
 * GET /report/truck-utilization?startDate&endDate
 * 由 web-manager 聚合：work 的趟次与空载（work_task_transport）+ base 的维保频次
 * （base_truck_maintenance，只算 type=1 维保）+ 车牌回填。
 *
 * 口径（与后端、与《20》§5.7 一致）：
 * - 空驶趟次率 = 空载趟次数 ÷ 总趟次数；空载取 loading_status=1；
 * - 统计范围 status ∈ {待执行,进行中,待确认,已完成}，已取消不计；
 * - 有效运营里程本轮无数据源（无 GPS 里程字段），恒为 null，页面显示"未采集"。
 */

/** 报表行：一台车 */
export interface UtilizationRow {
  truckId: string;
  truckPlate?: string | null;
  totalTrips: number;
  emptyTrips: number;
  /** 空驶趟次率，0~1 小数；总趟次为 0 时为 null */
  emptyRate: number | null;
  /** 维保次数（type=1），没有维保记录为 0（可解释的 0，不是未采集） */
  maintainCount: number;
  maintainAmount: number;
  /** 有效运营里程：当前恒为 null（未采集） */
  mileage: number | null;
}

export interface UtilizationResult {
  rows: UtilizationRow[];
  total: {
    truckCount: number;
    totalTrips: number;
    emptyTrips: number;
    emptyRate: number | null;
  };
  mileage: null;
  collected: boolean;
  /** 维保侧是否有数据（用于区分"没维保"和"没采集"） */
  maintainCollected: boolean;
  scopeNote?: string;
}

const UtilizationReportAPI = {
  report(params?: { startDate?: string; endDate?: string }) {
    return request<unknown, UtilizationResult>({
      url: BASE_URL,
      method: "get",
      params,
    });
  },
};

export default UtilizationReportAPI;
