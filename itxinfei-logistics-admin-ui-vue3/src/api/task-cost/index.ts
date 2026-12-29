import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/cost";

/**
 * 趟次成本（P0-6d / OPS-4，表 work_task_cost）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 itxinfei-logistics-work /cost）：
 * - POST ""                 录入成本（后端 @RequestParam，参数走 query）
 * - GET  /task/{taskId}     某趟成本明细 + 合计
 * - POST /page              分页（taskTransportId/truckId/costType）
 *
 * 口径：利润 = Σ(趟关联订单金额) − Σ(work_task_cost)，与「利润核算」页同源；
 * 成本票据（finance:cost-expense）审核通过回写本表（油费→FUEL、ETC→TOLL），两条链最终同一张表。
 *
 * 权限码：finance:cost:page|save（后端 @SaCheckPermission("finance:cost:*")）
 */

/** 成本类型（字典 task_cost_type：与 TaskCost.TYPE_* 常量一致） */
export enum TaskCostType {
  FUEL = "FUEL",
  TOLL = "TOLL",
  REPAIR = "REPAIR",
  FINE = "FINE",
  LABOR = "LABOR",
  OTHER = "OTHER",
}

export const TASK_COST_TYPE_LABELS: Record<string, string> = {
  [TaskCostType.FUEL]: "油费",
  [TaskCostType.TOLL]: "过路费",
  [TaskCostType.REPAIR]: "维修费",
  [TaskCostType.FINE]: "罚款",
  [TaskCostType.LABOR]: "人工费",
  [TaskCostType.OTHER]: "其他",
};

export interface TaskCostRecord {
  id: string;
  /** 运输任务id（趟次，work_task_transport.id） */
  taskTransportId: string;
  truckId?: string;
  driverId?: string;
  costType: string;
  /** 金额（后端 decimal 序列化为字符串或数字） */
  amount: number | string;
  /** 发生时间 yyyy-MM-dd HH:mm:ss */
  occurTime: string;
  /** 凭证图片地址 */
  voucher?: string;
  /** 录入人 */
  operator?: string;
  remark?: string;
  createBy?: string;
  createTime?: string;
}

export interface TaskCostQuery {
  page: number;
  pageSize: number;
  taskTransportId?: string;
  truckId?: string;
  costType?: string;
}

export interface TaskCostDetail {
  items: TaskCostRecord[];
  /** 该趟成本合计 */
  total: number | string;
}

/** 录入载荷（与后端 @RequestParam 一一对应） */
export interface TaskCostSavePayload {
  taskTransportId: string;
  truckId?: string;
  driverId?: string;
  costType: string;
  amount: number | string;
  occurTime: string;
  voucher?: string;
  remark?: string;
}

const TaskCostAPI = {
  /** 录入成本（后端用 @RequestParam 接，必须走 params） */
  save(payload: TaskCostSavePayload) {
    return request<unknown, TaskCostRecord>({
      url: BASE_URL,
      method: "post",
      params: payload,
    });
  },

  /** 某趟成本明细 + 合计 */
  taskDetail(taskId: string | number) {
    return request<unknown, TaskCostDetail>({
      url: `${BASE_URL}/task/${taskId}`,
      method: "get",
    });
  },

  /** 成本分页 */
  page(params: TaskCostQuery) {
    return request<unknown, IPageResult<TaskCostRecord>>({
      url: `${BASE_URL}/page`,
      method: "post",
      params,
    });
  },
};

export default TaskCostAPI;

/** 金额展示统一两位小数 */
export function formatCostAmount(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}
