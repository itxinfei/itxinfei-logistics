import request from "@/utils/request";

/**
 * 人工排线 / 波次（FEAT-006）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 RoutePlanController
 * （薄转发至 dispatch 的 /routePlan）：
 * - POST /route-plan/generate  生成排线（顺序 + 预计里程）
 * - GET  /route-plan/page     排线分页（status / lineId 过滤）
 * - GET  /route-plan/{id}     排线详情（含按 seq 升序的执行顺序）
 * - PUT  /route-plan/{id}/cancel  取消排线（仅草稿态）
 * - PUT  /route-plan/{id}/assign  整批指派（草稿 → 配载确认，产出方案/任务并回填）
 * - PUT  /route-plan/{id}/withdraw  整批撤回（清下游 + 回退草稿）
 */
const BASE_URL = "/api/manager/route-plan";

/** 排线状态：1=草稿 2=已指派 3=已取消 */
export type RoutePlanStatus = 1 | 2 | 3;

/** 排线主单（disp_route_plan） */
export interface RoutePlanRow {
  id: string;
  planNo?: string;
  lineId?: string;
  startOrgId?: string;
  endOrgId?: string;
  status?: RoutePlanStatus;
  orderCount?: number;
  /** 预计里程 km（取线路距离，可能为 null） */
  totalDistance?: number;
  assignTruckId?: string;
  assignTime?: string;
  /** 整批指派产出的配载方案 id（work_load_plan.id） */
  workPlanId?: string;
  /** 整批指派产出的运输任务 id（task_transport.id） */
  workTaskId?: string;
  remark?: string;
  createTime?: string;
  updateTime?: string;
  // ---- M3 智能路径重算（《113》§SPEC-3）----
  /** 路线版本号（首次生效 +1，缺省视为 1） */
  routeVersion?: number;
  /** 重算状态：null/0=无建议 1=待确认 2=已生效 3=已驳回 */
  recalcStatus?: number;
  /** 待确认的建议线路 id（recalcStatus=1 时有值） */
  pendingLineId?: string;
  /** 建议线路里程 km */
  pendingDistance?: number;
  /** 建议线路预计时长(分钟) */
  pendingEstimatedTime?: number;
  /** 触发原因 DEVIATE_ROUTE / ETA_DEVIATION / MANUAL */
  pendingReason?: string;
  /** 建议生成时间 */
  pendingTime?: string;
  /** 最近一次生效时间 */
  recalculatedAt?: string;
  /** 最近一次生效的触发原因 */
  recalculateReason?: string;
  /** 累计重算次数 */
  recalculateCount?: number;
}

/** 排线明细（disp_route_plan_order），seq 即执行顺序 */
export interface RoutePlanOrderRow {
  id: string;
  planId?: string;
  seq?: number;
  orderId?: string;
  orderNo?: string;
  receiverName?: string;
  receiverAddress?: string;
}

/** 排线详情 */
export interface RoutePlanDetail {
  plan?: RoutePlanRow;
  orders?: RoutePlanOrderRow[];
}

/** 生排线入参 */
export interface RoutePlanGenerateParams {
  /** 待调度订单 id 列表 */
  orderIds: string[];
  /** 指定线路 id（可选；不传按首单当前机构自动匹配启用线路） */
  lineId?: string;
  remark?: string;
}

/** 分页结果（MyBatis-Plus Page） */
export interface RoutePlanPage {
  records: RoutePlanRow[];
  total: number;
  current?: number;
  size?: number;
  pages?: number;
}

/** 整批指派入参 */
export interface RoutePlanAssignParams {
  /** 承运车辆 id（必填） */
  truckId: string;
  /** 车次 id（可选；不传用车辆任一可用绑定的车次） */
  tripsId?: string;
}

/** 整批指派结果 */
export interface RoutePlanAssignResult {
  planId?: string;
  workPlanId?: string;
  taskId?: string;
  waveNo?: string;
  orderCount: number;
  startOrgId?: string;
  endOrgId?: string;
}

const RoutePlanAPI = {
  /** 生成排线 */
  generate(data: RoutePlanGenerateParams) {
    return request<unknown, RoutePlanDetail>({
      url: `${BASE_URL}/generate`,
      method: "post",
      data,
    });
  },

  /** 排线分页 */
  page(params: { page: number; pageSize: number; status?: number; lineId?: string }) {
    return request<unknown, RoutePlanPage>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 排线详情 */
  detail(id: string) {
    return request<unknown, RoutePlanDetail>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  /** 取消排线（仅草稿态） */
  cancel(id: string, reason?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/cancel`,
      method: "put",
      params: { reason },
    });
  },

  /** 整批指派（草稿排线 → 配载确认，产出方案/任务并回填排线） */
  assign(id: string, data: RoutePlanAssignParams) {
    return request<unknown, RoutePlanAssignResult>({
      url: `${BASE_URL}/${id}/assign`,
      method: "put",
      data,
    });
  },

  /** 整批撤回（清下游 + 排线回退草稿，幂等可重试） */
  withdraw(id: string, reason?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/withdraw`,
      method: "put",
      params: { reason },
    });
  },
};

export default RoutePlanAPI;
