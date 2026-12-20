import request from "@/utils/request";

/**
 * 场站作业（FEAT-027/028）
 *
 * 经网关 /api/manager/station 前缀访问 itxinfei-logistics-web-manager 的 ManagerStationController：
 * - 签到 / 交接 / 回单透传 WORK（itxinfei-logistics-work /station）
 * - 回单挂账透传 OMS（itxinfei-logistics-oms /receipt-suspense）
 *
 * 写操作后端返回带 code 的 Result，由 request 拦截器统一判成败：成功解包 data，失败提示并 reject。
 */
const STATION_BASE_URL = "/api/manager/station";

/** 交接状态：1待交接 2双方已确认 3已取消 */
export enum HandoverStatus {
  PENDING = 1,
  CONFIRMED = 2,
  CANCELLED = 3,
}

/** 交接确认方 */
export enum HandoverSide {
  /** 交方 */
  FROM = "FROM",
  /** 接方 */
  TO = "TO",
}

/** 回单状态：1待传 2已传 3已归档 4已核销 */
export enum ReceiptState {
  PENDING = 1,
  UPLOADED = 2,
  ARCHIVED = 3,
  VERIFIED = 4,
}

/** 回单来源：1 POD照片 2司机交付凭证 3管理端补传 */
export enum ReceiptSource {
  POD = 1,
  DRIVER = 2,
  MANUAL = 3,
}

/** 挂账处理状态：1待补传（阻断结算）2已补传 3已核销 */
export enum SuspenseStatus {
  PENDING = 1,
  UPLOADED = 2,
  VERIFIED = 3,
}

/** 到场签到记录（work_station_checkin） */
export interface StationCheckin {
  id?: string;
  planId?: string;
  taskTransportId?: string;
  truckId?: string;
  checkinTime?: string;
  checkinBy?: string;
  dockCode?: string;
  remark?: string;
  createTime?: string;
}

/** 到场签到入参 */
export interface CheckinParams {
  planId: string;
  /** 为空时按方案带出 */
  taskTransportId?: string;
  /** 为空时按方案带出 */
  truckId?: string;
  /** 分配的装车口/月台编码 */
  dockCode?: string;
  remark?: string;
}

/** 货物交接单（work_handover_order） */
export interface HandoverOrder {
  id?: string;
  handoverNo?: string;
  planId?: string;
  taskTransportId?: string;
  status?: number;
  fromOrgId?: string;
  fromUserId?: string;
  fromSignImg?: string;
  fromConfirmTime?: string;
  toOrgId?: string;
  toUserId?: string;
  toSignImg?: string;
  toConfirmTime?: string;
  damagedQuantity?: number;
  damageRemark?: string;
  cancelReason?: string;
  createTime?: string;
}

/** 交接确认入参 */
export interface HandoverConfirmParams {
  handoverId: string;
  /** FROM 交方 / TO 接方 */
  side: HandoverSide | string;
  signImg?: string;
  damagedQuantity?: number;
  damageRemark?: string;
}

/** 回单（work_receipt） */
export interface WorkReceipt {
  id?: string;
  taskTransportId?: string;
  transportOrderId?: string;
  orderId?: string;
  source?: number;
  fileUrl?: string;
  state?: number;
  uploadBy?: string;
  uploadTime?: string;
  archiveBy?: string;
  archiveTime?: string;
  verifyBy?: string;
  verifyTime?: string;
  remark?: string;
  createTime?: string;
}

/** 回单上传/补传入参 */
export interface ReceiptUploadParams {
  taskTransportId: string;
  transportOrderId?: string;
  orderId?: string;
  /** 来源；管理端补传固定 3 */
  source?: ReceiptSource | number;
  fileUrl: string;
  remark?: string;
}

/** 回单查询条件 */
export interface ReceiptQuery {
  page?: number;
  pageSize?: number;
  taskTransportId?: string;
  orderId?: string;
  state?: number;
  source?: number;
}

/** 回单缺失挂账（oms_receipt_suspense） */
export interface ReceiptSuspense {
  id?: string;
  orderId?: string;
  transportTaskId?: string;
  /** 挂账原因；当前仅 RECEIPT_MISSING */
  reason?: string;
  status?: number;
  /** 补传后的回单 URL */
  fileUrl?: string;
  /** 是否仍阻断结算：1是 0否 */
  settleBlocked?: number;
  registerBy?: string;
  registerTime?: string;
  handleBy?: string;
  handleTime?: string;
  remark?: string;
}

/** 挂账处理入参 */
export interface SuspenseHandleParams {
  id: string;
  /** 2 已补传 / 3 已核销 */
  status: SuspenseStatus | number;
  fileUrl?: string;
  remark?: string;
}

/** 挂账分页查询条件 */
export interface SuspenseQuery {
  page?: number;
  pageSize?: number;
  status?: number;
  orderId?: string;
  reason?: string;
}

/** 分页结果（MyBatis-Plus Page：records/total/current/size/pages） */
export interface PageResult<T> {
  records: T[];
  total: number;
  current: number;
  size: number;
  pages: number;
}

/** 通用返回壳（写操作失败时拦截器已提示并 reject，这里只表达成功语义） */
export interface StationResult<T = unknown> {
  code: number;
  msg: string;
  data: T;
}

const WorkStationAPI = {
  // ==================== 到场签到 ====================

  /** 到场签到（幂等，重复签到返回既有记录） */
  checkin(data: CheckinParams) {
    return request<unknown, StationCheckin>({
      url: `${STATION_BASE_URL}/checkin`,
      method: "post",
      data,
    });
  },

  /** 按配载方案查签到记录（无记录时 data=null，属正常态） */
  findCheckin(planId: string) {
    return request<unknown, StationCheckin | null>({
      url: `${STATION_BASE_URL}/checkin/${planId}`,
      method: "get",
    });
  },

  // ==================== 交接单 ====================

  /** 创建交接单（一方案一条，已存在直接返回既有） */
  createHandover(planId: string) {
    return request<unknown, HandoverOrder>({
      url: `${STATION_BASE_URL}/handover-order`,
      method: "post",
      params: { planId },
    });
  },

  /** 交接确认（交方/接方各自签字，双方到齐才生效） */
  confirmHandover(data: HandoverConfirmParams) {
    return request<unknown, HandoverOrder>({
      url: `${STATION_BASE_URL}/handover-order/confirm`,
      method: "post",
      data,
    });
  },

  /** 按配载方案查交接单（无记录时 data=null，属正常态） */
  findHandover(planId: string) {
    return request<unknown, HandoverOrder | null>({
      url: `${STATION_BASE_URL}/handover-order/${planId}`,
      method: "get",
    });
  },

  // ==================== 回单 ====================

  /** 回单上传/补传（同一运输任务重复上传覆盖最新一条） */
  uploadReceipt(data: ReceiptUploadParams) {
    return request<unknown, WorkReceipt>({
      url: `${STATION_BASE_URL}/receipt/upload`,
      method: "post",
      data,
    });
  },

  /** 回单分页（POST body 传条件 + query 传分页） */
  pageReceipt(query: ReceiptQuery) {
    return request<unknown, PageResult<WorkReceipt>>({
      url: `${STATION_BASE_URL}/receipt/page`,
      method: "post",
      data: query,
      params: { page: query.page ?? 1, pageSize: query.pageSize ?? 10 },
    });
  },

  /** 按运输任务查回单列表 */
  listReceiptByTask(taskTransportId: string) {
    return request<unknown, WorkReceipt[]>({
      url: `${STATION_BASE_URL}/receipt/task/${taskTransportId}`,
      method: "get",
    });
  },

  /** 回单归档（仅「已传」可归档） */
  archiveReceipt(id: string, operatorId?: string) {
    return request<unknown, StationResult>({
      url: `${STATION_BASE_URL}/receipt/${id}/archive`,
      method: "post",
      params: { operatorId },
    });
  },

  /** 回单核销（仅「已归档」可核销） */
  verifyReceipt(id: string, operatorId?: string) {
    return request<unknown, StationResult>({
      url: `${STATION_BASE_URL}/receipt/${id}/verify`,
      method: "post",
      params: { operatorId },
    });
  },

  // ==================== 回单挂账（OMS） ====================

  /** 挂账分页（status 缺省只看阻断中的待补传） */
  suspensePage(query: SuspenseQuery) {
    return request<unknown, PageResult<ReceiptSuspense>>({
      url: `${STATION_BASE_URL}/suspense/page`,
      method: "get",
      params: query,
    });
  },

  /** 挂账处理（已补传/已核销，解除结算阻断） */
  suspenseHandle(data: SuspenseHandleParams) {
    return request<unknown, number>({
      url: `${STATION_BASE_URL}/suspense/handle`,
      method: "post",
      data,
    });
  },
};

export default WorkStationAPI;
