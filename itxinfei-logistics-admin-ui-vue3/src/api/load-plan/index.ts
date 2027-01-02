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

/**
 * 车辆/司机状态联动预览（CAP-02 / C14b 第 10 步）。
 * 与 ReassignPendingTask 配合，构成「源头状态 → 事件 → 挂起 → 改派」闭环。
 */
export interface StatusLinkageItem {
  /** 档案主键 id（车辆 base_truck.id / 司机 base_truck_driver.id） */
  id: string;
  /** 展示名（车牌 / 司机姓名） */
  name: string;
  /** 司机关联账号 id */
  userId?: string;
}

/** 状态联动聚合结果 */
export interface StatusLinkageVO {
  /** 故障中的车辆（fault=1） */
  faultTrucks: StatusLinkageItem[];
  /** 离岗中的司机（duty_status=0） */
  offDutyDrivers: StatusLinkageItem[];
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

/** 运费分摊策略（POD-07 零担拼车拆分口径） */
export enum FreightShareStrategy {
  /** 按件数 */
  QUANTITY = "QUANTITY",
  /** 按重量（默认，零担计费主口径） */
  WEIGHT = "WEIGHT",
  /** 按体积 */
  VOLUME = "VOLUME",
  /** 均摊（兜底/降级） */
  EQUAL = "EQUAL",
}

/** 运费分摊入参：整车运费总额 + 拆分口径 */
export interface LoadPlanFreightParams {
  /** 整车运费总额（元），必填且不得为负 */
  totalFreight: number;
  /** 拆分口径，留空后端按 WEIGHT */
  strategy?: FreightShareStrategy;
}

/** 运费分摊明细行 */
export interface LoadPlanFreightItem {
  orderId?: string;
  transportOrderId?: string;
  /** 配载方案ID（拼车组/车辆） */
  planId?: string;
  /** 本单权重原始值（件数/重量kg/体积m³）；降级均摊时为空 */
  basisValue?: number;
  /** 权重分母快照（方案合计） */
  basisTotal?: number;
  /** 整车运费总额快照（元） */
  totalFreight?: number;
  /** 分摊比例 0~1 */
  shareRatio?: number;
  /** 分摊运费（元） */
  shareAmount?: number;
  strategy?: string;
  /** 1 表示缺数据降级为均摊 */
  degraded?: number;
  degradeReason?: string;
  batchNo?: string;
}

/** 运费分摊结果（试算与落库同结构，preview=true 表示未落库） */
export interface LoadPlanFreightView {
  planId?: string;
  requestedStrategy?: string;
  strategy?: string;
  degraded?: boolean;
  degradeReason?: string;
  totalFreight?: number;
  basisTotal?: number;
  orderCount?: number;
  /** 无客户订单号、未参与拆分的清单行数 */
  skipped?: number;
  allocatedSum?: number;
  batchNo?: string;
  preview?: boolean;
  items?: LoadPlanFreightItem[];
}

/** 停靠点类型（FTL-01 整车多点装卸） */
export enum LoadPlanStopType {
  /** 装货点 */
  PICKUP = 1,
  /** 卸货点 */
  DELIVERY = 2,
  /** 同点装卸 */
  BOTH = 3,
}

/** 停靠点状态 */
export enum LoadPlanStopStatus {
  /** 待执行 */
  PENDING = 0,
  /** 已到达 */
  ARRIVED = 1,
  /** 已完成 */
  DONE = 2,
  /** 已跳过 */
  SKIPPED = 3,
}

/** 停靠点装卸明细（action：1装货 2卸货） */
export interface LoadPlanStopItem {
  orderId?: string;
  transportOrderId?: string;
  cargoName?: string;
  action?: number;
  actionText?: string;
  quantity?: number;
  weight?: number;
  volume?: number;
}

/** 停靠点（后端视图，含该点明细与件重体汇总） */
export interface LoadPlanStop {
  id?: string;
  seq?: number;
  stopType?: number;
  stopTypeText?: string;
  orgId?: string;
  orgName?: string;
  address?: string;
  contactName?: string;
  contactPhone?: string;
  planArriveTime?: string;
  actualArriveTime?: string;
  actualLeaveTime?: string;
  /** 到达凭证，逗号分隔的多张图片 URL */
  arrivePicture?: string;
  /** 离点凭证，逗号分隔的多张图片 URL */
  leavePicture?: string;
  status?: number;
  statusText?: string;
  skipReason?: string;
  remark?: string;
  items?: LoadPlanStopItem[];
  itemCount?: number;
  loadQuantity?: number;
  loadWeight?: number;
  loadVolume?: number;
  unloadQuantity?: number;
}

/** 停靠序列视图（一趟车一条序列） */
export interface LoadPlanStopView {
  planId?: string;
  planNo?: string;
  planStatus?: number;
  startOrgId?: string;
  endOrgId?: string;
  allowableLoad?: number;
  allowableVolume?: number;
  stops?: LoadPlanStop[];
  totalStops?: number;
  stopsEmpty?: boolean;
  doneCount?: number;
  skippedCount?: number;
  pendingCount?: number;
  /** 当前应执行的停靠顺序（第一个未终态点），全部终态时为空 */
  currentSeq?: number;
  allFinished?: boolean;
  loadedQuantity?: number;
  loadedWeight?: number;
  loadedVolume?: number;
  unloadedQuantity?: number;
}

/** 停靠点保存入参（整批覆盖：按数组顺序落 seq 1..N） */
export interface LoadPlanStopSaveItem {
  stopType: number;
  orgId?: string;
  orgName?: string;
  address?: string;
  contactName?: string;
  contactPhone?: string;
  planArriveTime?: string;
  remark?: string;
  items: Array<{
    orderId: string;
    transportOrderId?: string;
    action: number;
    quantity?: number;
    weight?: number;
    volume?: number;
  }>;
}

const LoadPlanAPI = {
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

  /** 车辆/司机状态联动预览（CAP-02）：故障车辆与离岗司机名单，上游不可用时降级为空数组 */
  statusLinkage() {
    return request<unknown, StatusLinkageVO>({
      url: `${LOAD_PLAN_BASE_URL}/status-linkage`,
      method: "get",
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

  /** 运费分摊试算（POD-07，不落库；降级信息在 degraded/degradeReason） */
  freightPreview(id: string, data: LoadPlanFreightParams) {
    return request<unknown, LoadPlanFreightView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/freight/preview`,
      method: "post",
      data,
    });
  },

  /** 运费分摊确认（幂等覆盖：软删旧批次后落新批次，复称后可重算） */
  freightAllocate(id: string, data: LoadPlanFreightParams) {
    return request<unknown, LoadPlanFreightView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/freight`,
      method: "post",
      data,
    });
  },

  /** 查该方案当前运费分摊明细（未分摊时 items 为空数组） */
  freightList(id: string) {
    return request<unknown, LoadPlanFreightView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/freight`,
      method: "get",
    });
  },

  // ==================== FTL-01 整车多点装卸 ====================

  /** 查停靠序列（含每点明细、当前应执行点、完成度；未排停靠点时 stops 为空数组） */
  stops(id: string) {
    return request<unknown, LoadPlanStopView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/stops`,
      method: "get",
    });
  },

  /**
   * 生成初始停靠序列（一装一卸，全部订单挂点）。
   * 已有未打卡序列时须显式 overwrite=true（后端 409 拒绝静默覆盖）；已产生打卡记录时一律拒绝。
   */
  stopGenerate(id: string, overwrite = false) {
    return request<unknown, LoadPlanStopView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/stops/generate`,
      method: "post",
      params: { overwrite },
    });
  },

  /** 全量保存停靠序列（重排 + 明细重建；已打卡不可重排） */
  stopSave(id: string, stops: LoadPlanStopSaveItem[]) {
    return request<unknown, LoadPlanStopView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/stops`,
      method: "put",
      data: { stops },
    });
  },

  /** 停靠点到达打卡（picture 为到达凭证，逗号分隔多张图片 URL） */
  stopArrive(id: string, stopId: string, picture?: string) {
    return request<unknown, LoadPlanStopView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/stops/${stopId}/arrive`,
      method: "post",
      params: { picture },
    });
  },

  /** 停靠点完成打卡（按顺序执行，回写方案装载量；picture 为离点凭证） */
  stopComplete(id: string, stopId: string, picture?: string) {
    return request<unknown, LoadPlanStopView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/stops/${stopId}/complete`,
      method: "post",
      params: { picture },
    });
  },

  /** 跳过停靠点（须填原因，跳点不计入装卸汇总） */
  stopSkip(id: string, stopId: string, reason: string) {
    return request<unknown, LoadPlanStopView>({
      url: `${LOAD_PLAN_BASE_URL}/${id}/stops/${stopId}/skip`,
      method: "post",
      params: { reason },
    });
  },
};

export default LoadPlanAPI;
