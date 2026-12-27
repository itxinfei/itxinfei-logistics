import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/finance/cost-expense";

/**
 * 加油/ETC 成本票据采集与审核归集（C23 / 《133》AC-6）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 oms /cost-expense）：
 * - GET  /page             分页（status/costType/collectStatus/plateNo/keyword/时间区间）
 * - POST /submit           手工登记（bill_no 幂等）
 * - POST /import           Excel 行批量导入（前端 exceljs 解析为 rows）
 * - POST /{id}/approve     审核通过（有趟次同事务回写 work_task_cost）
 * - POST /{id}/reject      审核驳回（原因必填，不计成本）
 * - POST /{id}/link-task   待归集票据补关联趟次
 *
 * 权限码：finance:cost-expense:page|import|approve（菜单 279/27901~3）
 */

/** 票据类型（字典 cost_expense_type：GAS/ETC/PICKUP/TIME_SLOT/OTHER） */
export enum CostType {
  GAS = "GAS",
  ETC = "ETC",
  PICKUP = "PICKUP",
  TIME_SLOT = "TIME_SLOT",
  OTHER = "OTHER",
}

export const COST_TYPE_LABELS: Record<string, string> = {
  [CostType.GAS]: "油费",
  [CostType.ETC]: "ETC通行费",
  [CostType.PICKUP]: "取件费",
  [CostType.TIME_SLOT]: "时段费",
  [CostType.OTHER]: "其他",
};

/** 审核状态（字典 cost_expense_status，字符串枚举，真源《07》cost_status） */
export enum CostStatus {
  PENDING = "PENDING",
  APPROVED = "APPROVED",
  REJECTED = "REJECTED",
}

export const COST_STATUS_LABELS: Record<string, string> = {
  [CostStatus.PENDING]: "待审核",
  [CostStatus.APPROVED]: "已通过",
  [CostStatus.REJECTED]: "已驳回",
};

/** 归集状态（字典 cost_collect_status） */
export enum CollectStatus {
  PENDING = "PENDING",
  COLLECTED = "COLLECTED",
  SKIPPED = "SKIPPED",
}

export const COLLECT_STATUS_LABELS: Record<string, string> = {
  [CollectStatus.PENDING]: "待归集",
  [CollectStatus.COLLECTED]: "已归集",
  [CollectStatus.SKIPPED]: "无需归集",
};

export interface CostExpenseRecord {
  id: string;
  billNo: string;
  plateNo?: string;
  truckId?: string;
  driverId?: string;
  driverName?: string;
  taskTransportId?: string;
  costType: string;
  amount: number | string;
  expenseTime: string;
  photoUrl?: string;
  source?: string;
  status: string;
  approveId?: string;
  approveTime?: string;
  approveRemark?: string;
  collectStatus?: string;
  taskCostId?: string;
  remark?: string;
  createBy?: string;
  createTime?: string;
}

export interface CostExpenseQuery {
  page: number;
  pageSize: number;
  status?: string;
  costType?: string;
  collectStatus?: string;
  plateNo?: string;
  keyword?: string;
  beginTime?: string;
  endTime?: string;
}

export interface CostExpenseImportRow {
  billNo?: string;
  plateNo?: string;
  driverName?: string;
  taskTransportId?: string | number;
  costType?: string;
  amount?: number | string;
  expenseTime?: string;
  photoUrl?: string;
  remark?: string;
}

export interface CostExpenseImportResult {
  total: number;
  successCount: number;
  duplicateCount: number;
  failCount: number;
  duplicateBillNos?: string[];
  failRows?: { row: number; reason: string }[];
}

const CostExpenseAPI = {
  page(params: CostExpenseQuery) {
    return request<unknown, IPageResult<CostExpenseRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  submit(data: Partial<CostExpenseRecord>) {
    return request<unknown, CostExpenseRecord>({
      url: `${BASE_URL}/submit`,
      method: "post",
      data,
    });
  },

  importRows(rows: CostExpenseImportRow[]) {
    return request<unknown, CostExpenseImportResult>({
      url: `${BASE_URL}/import`,
      method: "post",
      data: { rows },
    });
  },

  approve(id: string, remark?: string) {
    return request<unknown, CostExpenseRecord>({
      url: `${BASE_URL}/${id}/approve`,
      method: "post",
      data: { remark: remark?.trim() || undefined },
    });
  },

  reject(id: string, remark: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/reject`,
      method: "post",
      data: { remark: remark.trim() },
    });
  },

  linkTask(
    id: string,
    payload: { taskTransportId: string; truckId?: string; driverId?: string }
  ) {
    return request<unknown, CostExpenseRecord>({
      url: `${BASE_URL}/${id}/link-task`,
      method: "post",
      data: payload,
    });
  },
};

export default CostExpenseAPI;
