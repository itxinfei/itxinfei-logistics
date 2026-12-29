import request from "@/utils/request";

/**
 * 配载方案（C8《77》§8.3 / §9.1）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 LoadPlanController：
 * - POST /dispatch/load-plan/preview   配载预览（不落库，管理端本地装配+引擎试算）
 * - POST /dispatch/load-plan/confirm   人工确认（转 WORK confirm）
 * - POST /dispatch/load-plan/page      分页
 * - GET  /dispatch/load-plan/{id}      详情
 * - POST /dispatch/load-plan/{id}/adjust | /manual-confirm | /seal | /unseal | /departure | /arrival | /cancel
 *
 * 写操作后端返回带 code 的 Result，由 request 拦截器统一判成败：成功解包 data，失败提示并 reject。
 */
const LOAD_PLAN_BASE_URL = "/api/manager/dispatch/load-plan";

/** 方案状态（1待人工 2已确认 3装车中 4已封签 5已卸车 6已取消 7已发车） */
export enum LoadPlanStatus {
  /** 待人工处理（自动调度未闭环） */
  PENDING_MANUAL = 1,
  /** 已确认 */
  CONFIRMED = 2,
  /** 装车中 */
  LOADING = 3,
  /** 已封签（发运门禁状态） */
  SEALED = 4,
  /** 已卸车 */
  UNLOADED = 5,
  /** 已取消 */
  CANCELLED = 6,
  /** 已发车（编码 7 为后补，避免与已落库的 5/6 冲突） */
  DEPARTED = 7,
}

/** 方案来源（1自动调度 2人工调度） */
export enum LoadPlanSource {
  AUTO = 1,
  MANUAL = 2,
}

/** 装载状态（1空载 2半载 3满载） */
export enum LoadingStatus {
  EMPTY = 1,
  HALF = 2,
  FULL = 3,
}

/** 清单装车状态（0待装 1已装 2异常 3人工豁免） */
export enum LoadOrderStatus {
  WAITING = 0,
  LOADED = 1,
  EXCEPTION = 2,
  MANUAL_EXEMPT = 3,
}

/** 装车清单行 */
export interface LoadPlanOrder {
  id?: string;
  planId?: string;
  taskId?: string;
  transportOrderId?: string;
  orderId?: string;
  cargoName?: string;
  cargoBarcode?: string;
  plannedQuantity?: number;
  plannedWeight?: number;
  plannedVolume?: number;
  loadedQuantity?: number;
  loadedWeight?: number;
  loadedVolume?: number;
  unloadedQuantity?: number;
  loadSeq?: number;
  unloadSeq?: number;
  dockCode?: string;
  loadStatus?: number;
  unloadStatus?: number;
  loadedTime?: string;
  unloadedTime?: string;
}

/** 配载方案 */
export interface LoadPlan {
  id: string;
  planNo?: string;
  taskId?: string;
  classifyId?: string;
  transportLineId?: string;
  tripsId?: string;
  truckId?: string;
  truckTypeId?: string;
  driverId?: string;
  startOrgId?: string;
  endOrgId?: string;
  status?: number;
  source?: number;
  allowableLoad?: number;
  allowableVolume?: number;
  measureLong?: number;
  measureWidth?: number;
  measureHigh?: number;
  weightSafetyFactor?: number;
  volumeFillFactor?: number;
  plannedQuantity?: number;
  plannedWeight?: number;
  plannedVolume?: number;
  loadedQuantity?: number;
  loadedWeight?: number;
  loadedVolume?: number;
  unloadedQuantity?: number;
  weightUtilization?: number;
  volumeUtilization?: number;
  loadingStatus?: number;
  waveNo?: string;
  dockCode?: string;
  sealNo?: string;
  planDepartureTime?: string;
  failReasonCode?: string;
  failReason?: string;
  confirmTime?: string;
  sealedTime?: string;
  unloadedTime?: string;
  cancelReason?: string;
  remark?: string;
  createTime?: string;
  orders?: LoadPlanOrder[];
  /** 线路名称（BFF 富化） */
  transportLineName?: string;
  /** 车次名称（BFF 富化） */
  tripsName?: string;
  /** 车牌号（BFF 富化） */
  licensePlate?: string;
  /** 车型名称（BFF 富化） */
  truckTypeName?: string;
  /** 司机姓名（BFF 富化） */
  driverName?: string;
  /** 起始机构名称（BFF 富化） */
  startOrgName?: string;
  /** 目的机构名称（BFF 富化） */
  endOrgName?: string;
}

/** 方案预览-装箱结果中的一单 */
export interface PreviewBinItem {
  orderId?: string;
  senderName?: string;
  receiverName?: string;
  quantity?: number;
  weight?: number;
  volume?: number;
}

/** 方案预览-单车装箱结果 */
export interface PreviewBin {
  tripsId?: string;
  truckId?: string;
  licensePlate?: string;
  truckTypeId?: string;
  truckTypeName?: string;
  driverId?: string;
  driverName?: string;
  departureTime?: string;
  allowableLoad?: number;
  allowableVolume?: number;
  measureLong?: number;
  measureWidth?: number;
  measureHigh?: number;
  onlineStatus?: number;
  occupied?: boolean;
  quantity?: number;
  weight?: number;
  volume?: number;
  weightUtilization?: number;
  volumeUtilization?: number;
  orders?: PreviewBinItem[];
}

/** 方案预览-异常项 */
export interface PreviewIssue {
  typeName?: string;
  guidance?: string;
  message?: string;
  orderId?: string;
  truckId?: string;
}

/** 配载预览返回（不落库） */
export interface LoadPlanPreview {
  transportLineId?: string;
  transportLineName?: string;
  orderCount?: number;
  plannedQuantity?: number;
  plannedWeight?: number;
  plannedVolume?: number;
  measureComplete?: boolean;
  feasible?: boolean;
  bins?: PreviewBin[];
  issues?: PreviewIssue[];
}

/** 配载预览入参 */
export interface LoadPlanPreviewParams {
  /** 订单 id 列表；为空按当前网点全部待调度订单 */
  orderIds?: string[];
  /** 运输线路 id；为空按订单当前机构匹配首条启用线路 */
  transportLineId?: string;
}

/** 人工确认入参-清单行 */
export interface ConfirmOrderItem {
  orderId: string;
  quantity?: number;
  weight?: number;
  volume?: number;
}

/** 人工确认入参 */
export interface LoadPlanConfirmParams {
  classifyId?: string;
  transportLineId: string;
  tripsId?: string;
  truckId: string;
  driverId?: string;
  planDepartureTime?: string;
  allowableLoad?: number;
  allowableVolume?: number;
  measureLong?: number;
  measureWidth?: number;
  measureHigh?: number;
  remark?: string;
  orders: ConfirmOrderItem[];
}

/** 人工改派入参（换车／换人；原因码白名单见后端 LoadPlanReassignDTO） */
export interface LoadPlanReassignParams {
  /** 目标车辆 id，必填 */
  truckId: string;
  /** 目标司机 id，只换车不换人时可空 */
  driverId?: string;
  /** 原因码：VEHICLE_FAULT / DRIVER_OFFLINE / CUSTOMER_REQUEST / SCHEDULE_CONFLICT */
  reasonEnum: string;
  /** 补充说明，自由文本 */
  reason?: string;
}

/**
 * 改派挂起中任务（《85》批 22 · 调度页「改派联动」面板）。
 * graceUntil 为空＝无宽限（车辆故障类）或已转人工；orderIds 为名下货单 id 列表。
 */
export interface ReassignPendingTask {
  taskId: string;
  truckId?: string;
  startOrgId?: string;
  endOrgId?: string;
  taskStatus?: number;
  pauseReason?: string;
  graceUntil?: string;
  orderIds?: string[];
}

/** 方案分页查询条件 */
export interface LoadPlanQuery {
  page?: number;
  pageSize?: number;
  status?: number;
  truckId?: string;
  driverId?: string;
  startOrgId?: string;
  endOrgId?: string;
  planNo?: string;
  taskId?: string;
  source?: number;
}

/** 分页结果（对齐后端 PageResponse：items/counts/pages/page/pagesize） */
export interface LoadPlanPageResult {
  items: LoadPlan[];
  counts: number;
  pages: number;
  page: number;
  pagesize: number;
}

/** 通用返回壳（写操作失败时拦截器已提示并 reject，这里只表达成功语义） */
export interface LoadPlanResult<T = unknown> {
  code: number;
  msg: string;
  data: T;
}

const LoadPlanAPI = {
  /** 配载预览（不落库） */
  preview(data: LoadPlanPreviewParams) {
    return request<unknown, LoadPlanPreview>({
      url: `${LOAD_PLAN_BASE_URL}/preview`,
      method: "post",
      data,
    });
  },

  /** 人工确认配载方案 */
  confirm(data: LoadPlanConfirmParams) {
    return request<unknown, LoadPlan>({
      url: `${LOAD_PLAN_BASE_URL}/confirm`,
      method: "post",
      data,
    });
  },

  /** 方案分页 */
  page(query: LoadPlanQuery) {
    return request<unknown, LoadPlanPageResult>({
      url: `${LOAD_PLAN_BASE_URL}/page`,
      method: "post",
      data: query,
      params: { page: query.page ?? 1, pageSize: query.pageSize ?? 10 },
    });
  },

  /** 方案详情（含装车清单） */
  detail(id: string) {
    return request<unknown, LoadPlan>({
      url: `${LOAD_PLAN_BASE_URL}/${id}`,
      method: "get",
    });
  },

  /**
   * 按运输任务查配载方案（含清单），供任务详情展示装载率/封签号/扫码进度；
   * 任务尚未配载时后端 code=0、data=null，这里如实返回 null（正常态，非错误）。
   */
  byTask(taskId: string) {
    return request<unknown, LoadPlan | null>({
      url: `${LOAD_PLAN_BASE_URL}/task/${taskId}`,
      method: "get",
    });
  },

  /** 发车前调整 */
  adjust(id: string, data: Record<string, unknown>) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/adjust`,
      method: "post",
      data,
    });
  },

  /** 异常件人工豁免 */
  manualConfirm(id: string, params: { transportOrderId: string; exceptionCode?: string; exceptionRemark?: string }) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/manual-confirm`,
      method: "post",
      params,
    });
  },

  /** 代封签 */
  seal(id: string, data?: { sealNo?: string; dockCode?: string }) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/seal`,
      method: "post",
      data: data ?? {},
    });
  },

  /** 发车前解封 */
  unseal(id: string, remark?: string) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/unseal`,
      method: "post",
      params: { remark },
    });
  },

  /** 发车（须已封签；触发运输任务转 PROCESSING 并写实际发车时间） */
  departure(id: string) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/departure`,
      method: "post",
    });
  },

  /** 到车（全部卸车核验完成后调用，方案转已卸车） */
  arrival(id: string) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/arrival`,
      method: "post",
    });
  },

  /** 取消方案并释放资源 */
  cancel(id: string, reason?: string) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/cancel`,
      method: "post",
      params: { reason },
    });
  },

  /**
   * 改派挂起中任务列表（不限宽限是否到期）。
   * 后端裸数组返回，拦截器原样透传；work 不可用时降级为空列表。
   */
  reassignPending(limit?: number) {
    return request<unknown, ReassignPendingTask[]>({
      url: `${LOAD_PLAN_BASE_URL}/reassign-pending`,
      method: "get",
      params: limit ? { limit } : undefined,
    });
  },

  /**
   * 人工改派（换车／换人）。与 adjust 的分工：adjust 只用于未配载完成前的常规调整，
   * 本接口面向「车/人异常」场景——含已装车与在途任务，由调度填明原因码后强制改绑。
   */
  reassign(id: string, data: LoadPlanReassignParams) {
    return request<unknown, LoadPlanResult>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/reassign`,
      method: "post",
      data,
    });
  },
};

export default LoadPlanAPI;
