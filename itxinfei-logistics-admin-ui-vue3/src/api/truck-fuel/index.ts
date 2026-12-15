import request from "@/utils/request";

const BASE_URL = "/api/manager/truck-fuel";

/**
 * 油耗报表（《79》卡 E ① RPT-02）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-base）：
 * - GET    /truck-fuel/page    分页（truckId/startDate/endDate 过滤）
 * - GET    /truck-fuel/report  报表聚合（startDate/endDate 必填，truckId/fleetId 可选）
 * - POST   /truck-fuel         新增登记
 * - PUT    /truck-fuel/{id}    修改登记
 * - DELETE /truck-fuel/{id}    删除登记
 *
 * 口径：百公里油耗 = Σ油量 / Σ里程 × 100（先累加再相除），单位 L/100km。
 */

/** 数据来源：1 手工登记 / 2 OBD（预留）/ 3 油卡（预留） */
export enum FuelSource {
  MANUAL = 1,
  OBD = 2,
  CARD = 3,
}

export const FUEL_SOURCE_LABELS: Record<number, string> = {
  [FuelSource.MANUAL]: "手工登记",
  [FuelSource.OBD]: "OBD",
  [FuelSource.CARD]: "油卡",
};

/** 油耗登记记录（base XfTruckFuel 直出，ID 为 String） */
export interface TruckFuelRecord {
  id: string;
  truckId: string;
  /** 车牌号（列表冗余展示） */
  truckPlate?: string | null;
  /** 统计日期 yyyy-MM-dd */
  fuelDate: string;
  /** 区间行驶里程(km)，必须 > 0 */
  mileage: number;
  /** 加油量(L) */
  fuelVolume: number;
  /** 油费金额(元)，可空 */
  amount?: number | null;
  /** 1 手工 / 2 OBD / 3 油卡 */
  source: number;
  remark?: string | null;
}

/** 分页查询条件 */
export interface TruckFuelQuery {
  page: number;
  pageSize: number;
  truckId?: string;
  startDate?: string;
  endDate?: string;
}

/** 分页返回（与后端 PageResponse 对齐） */
export interface TruckFuelPageResult {
  items: TruckFuelRecord[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
}

/** 报表：单辆车聚合行 */
export interface FuelReportRow {
  truckId: string;
  truckPlate?: string | null;
  recordCount: number;
  mileage: number;
  fuelVolume: number;
  amount: number;
  /** 百公里油耗；里程为 0 时为 null（不返回 0 冒充） */
  fuelPer100km: number | null;
}

/** 报表：区间总体汇总 */
export interface FuelReportTotal {
  recordCount: number;
  mileage: number;
  fuelVolume: number;
  amount: number;
  fuelPer100km: number | null;
}

export interface FuelReportResult {
  rows: FuelReportRow[];
  total: FuelReportTotal;
  /** 单位固定 L/100km */
  unit: string;
  /** false 表示区间内没有任何登记，页面显示"未采集" */
  collected: boolean;
}

const TruckFuelAPI = {
  /** 分页查询登记明细 */
  page(params: TruckFuelQuery) {
    return request<unknown, TruckFuelPageResult>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 油耗报表（按车辆聚合 + 区间汇总） */
  report(params: { startDate: string; endDate: string; truckId?: string; fleetId?: string }) {
    return request<unknown, FuelReportResult>({
      url: `${BASE_URL}/report`,
      method: "get",
      params,
    });
  },

  /** 新增登记 */
  save(data: Partial<TruckFuelRecord>) {
    return request<unknown, TruckFuelRecord>({ url: BASE_URL, method: "post", data });
  },

  /** 修改登记 */
  update(id: string, data: Partial<TruckFuelRecord>) {
    return request<unknown, TruckFuelRecord>({
      url: `${BASE_URL}/${id}`,
      method: "put",
      data,
    });
  },

  /** 删除（逻辑删除） */
  remove(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/${id}`, method: "delete" });
  },
};

export default TruckFuelAPI;
