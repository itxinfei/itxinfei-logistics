import request from "@/utils/request";

/**
 * 调度执行与人工干预（《79》卡 H-1）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 DispatchOpsController（薄转发至 dispatch）：
 * - GET  /dispatch-ops/page            执行记录分页（按机构）
 * - GET  /dispatch-ops/log/{id}        单次执行详情（订单分组 / 线路 / 车次车辆司机）
 * - GET  /dispatch-ops/exception/page  异常调度单（被排除的订单及原因）
 * - GET  /dispatch-ops/reasons         干预理由白名单
 * - POST /dispatch-ops/rerun           人工干预并重跑（先留痕后重跑）
 * - GET  /dispatch-ops/records         干预留痕
 */
const BASE_URL = "/api/manager/dispatch-ops";

/** 执行记录（disp_schedule_job_log），status 0=失败 1=成功 */
export interface DispatchLogRow {
  id: string;
  jobId?: string;
  beanName?: string;
  params?: string;
  status?: number;
  error?: string;
  times?: number;
  createTime?: string;
}

/** 分页壳（dispatch 的 PageResponse：page/pagesize/pages/counts/items） */
export interface DispatchLogPage {
  page: number;
  pagesize: number;
  pages: number;
  counts: number;
  items: DispatchLogRow[];
}

/** 阶段一/二结果：一次执行里某个「起点→终点」分组的分类与选路结果 */
export interface ClassifyGroupRow {
  id: string;
  startOrgId?: string;
  endOrgId?: string;
  startAgency?: string;
  endAgency?: string;
  classify?: string;
  total?: number;
  /** 途经机构（线路明细串起来的节点） */
  lineSet?: string[];
  /** 采用的运输线路名 */
  transportLineSet?: string[];
  tripsSet?: string[];
  truckSet?: string[];
  driverSet?: string[];
  cacheLineDTO?: { distance?: number; transferCount?: number; estimatedTime?: number };
}

/** 执行详情（scheduleLog/{id}） */
export interface DispatchLogDetail extends DispatchLogRow {
  orderClassifyLogDTOS?: ClassifyGroupRow[];
}

/** 异常调度单（被排除的订单） */
export interface DispatchExceptionRow {
  id: string;
  orderId?: string;
  orgId?: string;
  reason?: string;
  status?: number;
  remark?: string;
  createTime?: string;
  handleTime?: string;
}

export interface DispatchExceptionPage {
  records: DispatchExceptionRow[];
  total: number;
}

/** 干预理由选项 */
export interface InterveneReasonOption {
  code: string;
  label: string;
}

/** 干预留痕 */
export interface InterveneRecord {
  id: string;
  operateTime?: string;
  reasonEnum?: string;
  reasonLabel?: string;
  reasonDetail?: string;
  operator?: string;
}

/** 干预回执 */
export interface InterveneReceipt {
  orgId: string;
  jobId: string;
  scope: string;
  reasonEnum: string;
  reasonLabel: string;
  decisionLogId?: string;
  pendingExceptionBefore?: number;
  pendingExceptionAfter?: number;
  triggerCostMs?: number;
  logId?: string;
  logStatus?: number;
  logTimes?: number;
  logError?: string;
  logCreateTime?: string;
}

/** 干预入参 */
export interface InterveneForm {
  orgId: string;
  /** ALL=整链重跑；EXCEPTION=仅在有待处理异常单时重跑 */
  scope: "ALL" | "EXCEPTION";
  reasonEnum: string;
  note?: string;
}

/**
 * 路径重算结论状态（与后端 RouteRecalcStatus 枚举一一对应，M3《113》§SPEC-3）
 * PENDING 是唯一「需要调度处理」的结论，其余都是告知性结论，直接展示 message 即可。
 */
export type RouteRecalcStatusCode =
  | "PENDING"
  | "NO_PLAN"
  | "NOT_ASSIGNED"
  | "RATE_LIMITED"
  | "NOT_IMPROVED"
  | "NO_CANDIDATE"
  | "INVALID";

/** 路径重算结论（POST /dispatch-ops/routePlan/{id}/recalculate 的 data） */
export interface RouteRecalcResult {
  status: RouteRecalcStatusCode;
  /** 关联到的排线 id（NO_PLAN 时为空） */
  planId?: string;
  /** 结论说明（后端统一好的一句人话，前端直接弹） */
  message?: string;
  currentLineId?: string;
  currentDistance?: number;
  pendingLineId?: string;
  pendingDistance?: number;
}

/**
 * 末端路线重算结论状态（与后端 TerminalRouteStatus 枚举一一对应）。
 * SOLVED=已求解并回写顺序；NOT_ENOUGH_POINTS=带坐标的剩余点不足 2 个，保持原顺序不回写；
 * FAILED=求解或回写出错（异常已吞并记录，不影响快递员既有顺序）。
 */
export type TerminalRouteStatusCode = "SOLVED" | "NOT_ENOUGH_POINTS" | "FAILED";

/**
 * 末端路线重算结果（POST /dispatch-ops/terminalRoute/recalculate 的 data）。
 * 与干线重算不同：末端直接改快递员手上的执行顺序，没有待确认建议。
 */
export interface TerminalRouteResult {
  status: TerminalRouteStatusCode;
  /** 结论说明（后端统一好的一句人话，前端直接弹） */
  message?: string;
  courierId?: string;
  /** 实际参与求解的点数（有坐标的剩余任务） */
  solvedPoints?: number;
  /** 回写成功的任务数 */
  updatedTasks?: number;
  /** 求解引擎：OR_TOOLS / LOCAL_GREEDY */
  engine?: string;
  /** 算法码：4=OR-Tools 路由求解，2=本地贪心+2opt */
  algorithm?: number;
  /** 新顺序总行驶距离（米） */
  totalMeters?: number;
  /** 求解耗时（毫秒） */
  solveDurationMs?: number;
}

/** 末端路线停靠点行（CourierRoutePointDTO；网点未维护坐标时 lng/lat 为空） */
export interface CourierRoutePointRow {
  /** 后端 taskId 为 Long，JSON 里是数字；老接口字符串透传也要兼容 */
  taskId?: string | number;
  orderId?: string;
  /** 1取件 2派件 */
  taskType?: number;
  /** 任务状态：1待执行 2进行中 3待确认 */
  status?: number;
  /** 当前末端路线顺序号（1 起；空=未排线，排在最后） */
  seq?: number;
  orgId?: string;
  orgName?: string;
  lng?: string;
  lat?: string;
}

/** 路线版本历史行（disp_route_plan_version_history，最近变更在前） */
export interface RouteVersionRow {
  id: string;
  routePlanId?: string;
  routeVersion?: number;
  oldLineId?: string;
  newLineId?: string;
  oldDistance?: number;
  newDistance?: number;
  oldEstimatedTime?: number;
  newEstimatedTime?: number;
  /** DEVIATE_ROUTE / ETA_DEVIATION / MANUAL */
  reason?: string;
  /** SYSTEM（告警/超时自动）/ DISPATCHER（调度手动或确认） */
  triggeredBy?: string;
  operatorId?: string;
  createTime?: string;
}

const DispatchOpsAPI = {
  page(params: { page: number; pageSize: number; orgId?: string; jobId?: string }) {
    return request<unknown, DispatchLogPage>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  logDetail(id: string) {
    return request<unknown, DispatchLogDetail>({
      url: `${BASE_URL}/log/${id}`,
      method: "get",
    });
  },

  exceptionPage(params: { page: number; pageSize: number; orgId?: string; status?: number }) {
    return request<unknown, DispatchExceptionPage>({
      url: `${BASE_URL}/exception/page`,
      method: "get",
      params,
    });
  },

  reasons() {
    return request<unknown, InterveneReasonOption[]>({
      url: `${BASE_URL}/reasons`,
      method: "get",
    });
  },

  rerun(data: InterveneForm) {
    return request<unknown, InterveneReceipt>({
      url: `${BASE_URL}/rerun`,
      method: "post",
      data,
    });
  },

  records(params: { orgId: string; limit?: number }) {
    return request<unknown, InterveneRecord[]>({
      url: `${BASE_URL}/records`,
      method: "get",
      params,
    });
  },

  /**
   * 手动触发路径重算（仅已指派排线；结论 message 由后端统一给出，前端直接弹）。
   * 权限 dispatch:ops:rerun。
   */
  routePlanRecalculate(id: string) {
    return request<unknown, RouteRecalcResult>({
      url: `${BASE_URL}/routePlan/${id}/recalculate`,
      method: "post",
    });
  },

  /** 确认路线建议（切生效、版本 +1，并经 outbox 发 ROUTE_RECALCULATED）。权限 dispatch:ops:rerun */
  routePlanRecalcConfirm(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/routePlan/${id}/recalc/confirm`,
      method: "post",
    });
  },

  /** 驳回路线建议（保留原线路，原因写进排线备注）。权限 dispatch:ops:rerun */
  routePlanRecalcReject(id: string, reason?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/routePlan/${id}/recalc/reject`,
      method: "post",
      params: { reason },
    });
  },

  /** 路线历史版本（最近变更在前）。权限 dispatch:ops:view */
  routePlanVersions(id: string) {
    return request<unknown, RouteVersionRow[]>({
      url: `${BASE_URL}/routePlan/${id}/versions`,
      method: "get",
    });
  },

  /**
   * 手动重排某快递员的剩余末端停靠点（直接生效，无确认闭环；结论 message 由后端统一给出）。
   * 权限 dispatch:ops:rerun。
   */
  terminalRouteRecalculate(courierId: string) {
    return request<unknown, TerminalRouteResult>({
      url: `${BASE_URL}/terminalRoute/recalculate`,
      method: "post",
      params: { courierId },
    });
  },

  /** 查某快递员当前末端路线（按 route_seq 升序）。权限 dispatch:ops:view */
  terminalRouteToday(courierId: string) {
    return request<unknown, CourierRoutePointRow[]>({
      url: `${BASE_URL}/terminalRoute/today`,
      method: "get",
      params: { courierId },
    });
  },

  /**
   * 人工调序：按拖拽后的任务顺序直接落 route_seq（不求解、无确认，结论 message 由后端给）。
   * 未列出的剩余任务由后端按原顺序补在末尾；传入不属于该快递员的任务 id 会整单拒绝。
   * 权限 dispatch:ops:rerun（与重算同权限）。
   */
  terminalRouteAdjust(courierId: string, taskIds: string[]) {
    return request<unknown, TerminalRouteResult>({
      url: `${BASE_URL}/terminalRoute/adjust`,
      method: "post",
      data: { courierId, taskIds },
    });
  },
};

export default DispatchOpsAPI;
