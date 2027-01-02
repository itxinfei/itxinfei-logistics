import request from "@/utils/request";

const BASE_URL = "/api/manager/truck-maintenance";

/**
 * 车辆维保/保险/违章登记（CMP，见《81-CMP 合规实施任务卡》T3）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-base）：
 * - GET    /truck-maintenance/page   分页（truckId/type/startDate/endDate 过滤）
 * - POST   /truck-maintenance        新增
 * - PUT    /truck-maintenance/{id}   修改
 * - DELETE /truck-maintenance/{id}   删除
 */

/** 记录类型：1 维保 / 2 保险 / 3 违章 */
export enum MaintenanceType {
  /** 维保 */
  REPAIR = 1,
  /** 保险 */
  INSURANCE = 2,
  /** 违章 */
  VIOLATION = 3,
}

export const MAINTENANCE_TYPE_LABELS: Record<number, string> = {
  [MaintenanceType.REPAIR]: "维保",
  [MaintenanceType.INSURANCE]: "保险",
  [MaintenanceType.VIOLATION]: "违章",
};

/** 登记记录（base XfTruckMaintenance 直出，ID 为 String） */
export interface TruckMaintenanceRecord {
  id: string;
  truckId: string;
  /** 车牌号（列表冗余展示） */
  truckPlate?: string | null;
  type: number;
  item: string;
  recordDate: string;
  nextDate?: string | null;
  /** 保险单号（type=2 保险时登记；列表/详情返回脱敏值 CMP-03④） */
  policyNo?: string | null;
  amount?: number | null;
  remark?: string | null;
}

/** 分页查询条件 */
export interface TruckMaintenanceQuery {
  page: number;
  pageSize: number;
  truckId?: string;
  type?: number;
  startDate?: string;
  endDate?: string;
}

export interface TruckMaintenancePageResult {
  items: TruckMaintenanceRecord[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
}

const TruckMaintenanceAPI = {
  /** 分页查询 */
  page(params: TruckMaintenanceQuery) {
    return request<unknown, TruckMaintenancePageResult>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 新增 */
  save(data: Partial<TruckMaintenanceRecord>) {
    return request<unknown, TruckMaintenanceRecord>({ url: BASE_URL, method: "post", data });
  },

  /** 修改 */
  update(id: string, data: Partial<TruckMaintenanceRecord>) {
    return request<unknown, TruckMaintenanceRecord>({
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

export default TruckMaintenanceAPI;
