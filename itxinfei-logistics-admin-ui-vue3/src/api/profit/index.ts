import request from "@/utils/request";

const BASE_URL = "/api/manager/profit";

/**
 * 成本利润与 C26 精细分摊（《135》阶段一 A 组；后端 ManagerProfitController → work ProfitController）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 work）：
 * - GET  /task/{taskId}                 单趟利润（收入/成本/毛利 + 成本明细）
 * - GET  /order/{orderId}               单订单利润（C26 起优先读持久化分摊）
 * - GET  /summary                       近 200 趟按月汇总
 * - GET  /ranking                       近 200 趟利润 Top5 / Bottom5
 * - POST /allocation/task/{taskId}      按趟重算分摊（可带 strategy 覆盖）
 * - GET  /allocation/task/{taskId}      查询趟分摊批次明细
 * - GET  /allocation/order/{orderId}    查询订单跨趟分摊明细
 * - GET  /share-config?taskId=          查询策略/比例配置（含租户默认，taskId 可空）
 * - POST /share-config                  保存趟级或租户默认策略/人工比例
 *
 * 后端 9 个端点统一 @SaCheckPermission("finance:profit:*")；
 * 前端按钮按 D-68 三段式精确码控制（finance:profit:allocate/config），
 * 菜单与角色绑定见仓库外 D:\MyCode\_c26_menu_init_20261229.sql。
 */

/** 分摊策略（与 WorkCostAllocation 常量一致） */
export enum AllocationStrategy {
  EQUAL = "EQUAL",
  RATIO = "RATIO",
  MILEAGE = "MILEAGE",
  DURATION = "DURATION",
  WEIGHT = "WEIGHT",
  VOLUME = "VOLUME",
}

export const STRATEGY_LABELS: Record<string, string> = {
  [AllocationStrategy.EQUAL]: "均摊",
  [AllocationStrategy.RATIO]: "人工比例",
  [AllocationStrategy.MILEAGE]: "按里程",
  [AllocationStrategy.DURATION]: "按时长",
  [AllocationStrategy.WEIGHT]: "按重量",
  [AllocationStrategy.VOLUME]: "按体积",
};

/**
 * 策略说明：MILEAGE/DURATION/WEIGHT/VOLUME 的订单级权重数据当前未采集，
 * 引擎自动降级 EQUAL 并在结果 degraded/degradeReason 标注；RATIO 比例非法或缺失也降级。
 */
export const STRATEGY_HINTS: Record<string, string> = {
  [AllocationStrategy.EQUAL]: "按趟内订单数平均分摊，系统默认兜底策略。",
  [AllocationStrategy.RATIO]: "按配置的订单人工比例分摊，比例合计应为 100%；仅支持配置到具体趟次，不能设为租户默认。",
  [AllocationStrategy.MILEAGE]: "按订单里程分摊；订单级里程尚未采集，当前会自动降级为均摊并标注原因。",
  [AllocationStrategy.DURATION]: "按订单运输时长分摊；订单级时长尚未采集，当前会自动降级为均摊并标注原因。",
  [AllocationStrategy.WEIGHT]: "按订单重量分摊；订单级重量尚未采集，当前会自动降级为均摊并标注原因。",
  [AllocationStrategy.VOLUME]: "按订单体积分摊；订单级体积尚未采集，当前会自动降级为均摊并标注原因。",
};

/** 趟成本类型（TaskCost 常量） */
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
  [TaskCostType.TOLL]: "通行费",
  [TaskCostType.REPAIR]: "维修费",
  [TaskCostType.FINE]: "罚款",
  [TaskCostType.LABOR]: "人工",
  [TaskCostType.OTHER]: "其他",
};

/** 利润汇总公共字段（ProfitServiceImpl.baseVo；marginRate 后端已拼百分号字符串，无收入时为 null） */
export interface ProfitBase {
  income?: number | string | null;
  cost?: number | string | null;
  profit?: number | string | null;
  marginRate?: string | null;
}

/** 趟成本明细行（work_task_cost） */
export interface TaskCostItem {
  id: string;
  taskTransportId?: string;
  truckId?: string;
  driverId?: string;
  costType?: string;
  amount?: number | string;
  occurTime?: string;
  voucher?: string;
  operator?: string;
  remark?: string;
}

/** GET /profit/task/{taskId} */
export interface TaskProfit extends ProfitBase {
  taskId: string;
  orderCount?: number;
  costItems?: TaskCostItem[];
}

/** GET /profit/order/{orderId} */
export interface OrderProfit extends ProfitBase {
  orderId: string;
  taskTransportId?: string | null;
  allocationStrategy?: string;
  allocationDegraded?: number;
  allocationDegradeReason?: string | null;
  allocationBatchNo?: string | null;
  allocationPersisted?: boolean;
  allocation?: string;
}

/** GET /profit/summary 行 */
export interface MonthProfit extends ProfitBase {
  month: string;
  tripCount?: number;
}

/** GET /profit/ranking 行（近 200 趟） */
export interface RankTrip extends ProfitBase {
  taskId: string;
  month?: string;
}

export interface ProfitRanking {
  top: RankTrip[];
  bottom: RankTrip[];
}

/** 分摊明细行（work_cost_allocation） */
export interface AllocationItem {
  id: string;
  taskTransportId: string;
  transportOrderId?: string | null;
  orderId: string;
  taskCostId?: string | null;
  strategy: string;
  /** 0~1 小数 */
  shareRatio: number | string;
  shareAmount: number | string;
  basisValue?: number | string | null;
  basisTotal?: number | string | null;
  degraded?: number;
  degradeReason?: string | null;
  batchNo: string;
  createTime?: string;
}

/** POST /profit/allocation/task/{taskId} 返回 */
export interface AllocateResult {
  taskId: string;
  requestedStrategy?: string;
  strategy: string;
  degraded?: boolean;
  degradeReason?: string | null;
  batchNo: string;
  totalCost: number | string;
  allocatedSum: number | string;
  orderCount: number;
  items: AllocationItem[];
}

/** 分摊策略/比例配置行（cost_share_config） */
export interface ShareConfig {
  id: string;
  /** 空＝租户默认策略头 */
  taskTransportId?: string | null;
  strategy: string;
  /** RATIO 明细行的目标订单；策略头为空 */
  orderId?: string | null;
  shareRatio?: number | string | null;
  priority?: number;
  enabled?: number;
  remark?: string;
  createTime?: string;
}

/** POST /profit/share-config 请求体 */
export interface SaveShareConfigPayload {
  /** 空/不传＝保存租户默认策略（RATIO 不允许全局） */
  taskId?: string | null;
  strategy: string;
  remark?: string;
  items?: { orderId: string; shareRatio: number }[];
}

const ProfitAPI = {
  taskProfit(taskId: string | number) {
    return request<unknown, TaskProfit>({
      url: `${BASE_URL}/task/${taskId}`,
      method: "get",
    });
  },

  orderProfit(orderId: string | number) {
    return request<unknown, OrderProfit>({
      url: `${BASE_URL}/order/${orderId}`,
      method: "get",
    });
  },

  summary() {
    return request<unknown, MonthProfit[]>({
      url: `${BASE_URL}/summary`,
      method: "get",
    });
  },

  ranking() {
    return request<unknown, ProfitRanking>({
      url: `${BASE_URL}/ranking`,
      method: "get",
    });
  },

  allocateTask(taskId: string | number, strategy?: AllocationStrategy | string) {
    return request<unknown, AllocateResult>({
      url: `${BASE_URL}/allocation/task/${taskId}`,
      method: "post",
      data: { strategy: strategy || null },
    });
  },

  taskAllocation(taskId: string | number) {
    return request<unknown, AllocationItem[]>({
      url: `${BASE_URL}/allocation/task/${taskId}`,
      method: "get",
    });
  },

  orderAllocation(orderId: string | number) {
    return request<unknown, AllocationItem[]>({
      url: `${BASE_URL}/allocation/order/${orderId}`,
      method: "get",
    });
  },

  listShareConfig(taskId?: string | number | null) {
    return request<unknown, ShareConfig[]>({
      url: `${BASE_URL}/share-config`,
      method: "get",
      params: taskId ? { taskId } : undefined,
    });
  },

  saveShareConfig(payload: SaveShareConfigPayload) {
    return request<unknown, ShareConfig[]>({
      url: `${BASE_URL}/share-config`,
      method: "post",
      data: payload,
    });
  },
};

export default ProfitAPI;
