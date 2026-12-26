import request from "@/utils/request";

const COMPLAINT_BASE_URL = "/api/manager/complaint";

/**
 * 客服工单状态（《86》§7.3 6 态重做）
 * 1 已提交 → 2 已受理 → 3 已定责 → 4 已赔付 → 5 已关闭；1/2 → 6 已驳回
 * 流转由后端 StateTransitionValidator 统一校验，前端不得自行放宽。
 */
export enum ComplaintStatus {
  SUBMITTED = 1,
  ACCEPTED = 2,
  FAULT_CONFIRMED = 3,
  COMPENSATED = 4,
  CLOSED = 5,
  REJECTED = 6,
  /** 旧 5 态兼容别名 */
  PENDING = 1,
  PROCESSING = 2,
  RESOLVED = 3,
  CANCELLED = 6,
}

export const COMPLAINT_STATUS_LABELS: Record<number, string> = {
  [ComplaintStatus.SUBMITTED]: "已提交",
  [ComplaintStatus.ACCEPTED]: "已受理",
  [ComplaintStatus.FAULT_CONFIRMED]: "已定责",
  [ComplaintStatus.COMPENSATED]: "已赔付",
  [ComplaintStatus.CLOSED]: "已关闭",
  [ComplaintStatus.REJECTED]: "已驳回",
};

export const COMPLAINT_SOURCE_LABELS: Record<number, string> = {
  1: "客户端",
  2: "快递员",
  3: "后台代录",
};

export const COMPLAINT_PRIORITY_LABELS: Record<number, string> = {
  1: "紧急",
  2: "普通",
  3: "低",
};

/** 定责方向（复用 EXC-01 ResponsibleParty 口径；DRIVER 时须指定定责司机） */
export type ResponsibleParty = "DRIVER" | "COURIER" | "STATION" | "CARRIER" | "CUSTOMER";

export const RESPONSIBLE_PARTY_OPTIONS: { value: ResponsibleParty; label: string }[] = [
  { value: "DRIVER", label: "司机" },
  { value: "COURIER", label: "快递员" },
  { value: "STATION", label: "网点" },
  { value: "CARRIER", label: "承运商" },
  { value: "CUSTOMER", label: "客户" },
];

/** 工单类型（服务投诉轴，与 EXC-01 理赔类型正交，不复用） */
export type ComplaintType =
  | "ATTITUDE"
  | "DELAY"
  | "INFO_MISMATCH"
  | "OVERCHARGE"
  | "LOSS"
  | "DAMAGE"
  | "OTHER";

export const COMPLAINT_TYPE_OPTIONS: { value: ComplaintType; label: string }[] = [
  { value: "ATTITUDE", label: "服务态度" },
  { value: "DELAY", label: "时效延误" },
  { value: "INFO_MISMATCH", label: "信息不符" },
  { value: "OVERCHARGE", label: "乱收费" },
  { value: "LOSS", label: "丢件" },
  { value: "DAMAGE", label: "货物破损" },
  { value: "OTHER", label: "其他" },
];

/** SLA 场景（《86》§SPEC-3.3） */
export type ComplaintScene =
  | "VILLAGE_OUTLET"
  | "TRUNK_LINE"
  | "CROSS_BORDER"
  | "VALUE_ADDED"
  | "DEFAULT";

export const COMPLAINT_SCENE_OPTIONS: { value: ComplaintScene; label: string }[] = [
  { value: "VILLAGE_OUTLET", label: "村级网点（1h）" },
  { value: "TRUNK_LINE", label: "干线运输（4h）" },
  { value: "CROSS_BORDER", label: "跨境业务（8h）" },
  { value: "VALUE_ADDED", label: "增值服务（8h）" },
  { value: "DEFAULT", label: "其他（2h）" },
];

/** 客服工单记录（字段契约 oms exc_complaint_order，旧字段保留兼容） */
export interface ComplaintRecord {
  id: string;
  orderNo: string;
  orderId?: string;
  memberId?: string;
  source: number;
  reasonType?: ComplaintType;
  /** @deprecated 兼容旧字段，等同 reasonType */
  type?: ComplaintType;
  title: string;
  description: string;
  attachments?: string;
  priority: number;
  status: ComplaintStatus;
  handlerId?: string;
  faultDirection?: ResponsibleParty;
  /** @deprecated 兼容旧字段，等同 faultDirection */
  responsibleParty?: ResponsibleParty;
  responsibleDriverId?: string;
  faultDetail?: string;
  handleResult?: string;
  rejectReason?: string;
  closeRemark?: string;
  /** @deprecated 兼容旧字段，等同 exceptionClaimId */
  claimId?: string;
  exceptionClaimId?: string;
  deadline?: string;
  complaintScene?: ComplaintScene;
  slaDeadline?: string;
  slaBreached?: number;
  escalationLevel?: number;
  /** @deprecated 兼容旧字段，等同 resolveTime */
  closeTime?: string;
  resolveTime?: string;
  createBy?: string;
  createTime?: string;
  updateBy?: string;
  updateTime?: string;
  statusName?: string;
  typeName?: string;
}

export interface IPageResult<T> {
  records: T[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

export interface ComplaintPageQuery {
  page: number;
  pageSize: number;
  orderId?: number;
  status?: ComplaintStatus;
  source?: number;
  type?: ComplaintType;
  responsibleParty?: ResponsibleParty;
  overdue?: boolean;
  complaintScene?: ComplaintScene;
  escalationLevel?: number;
}

export interface ComplaintCreatePayload {
  type: ComplaintType;
  title: string;
  description: string;
  /** 关联运单可空（无单投诉） */
  orderId?: number;
  priority?: number;
  /** 1客户端 2快递员 3后台代录；管理端新建固定 3 */
  source?: number;
  /** 附件 URL（一期预留，不挂） */
  attachments?: string;
  complaintScene?: ComplaintScene;
}

export interface ComplaintProcessPayload {
  responsibleParty: ResponsibleParty;
  /** 责任方为 DRIVER 时必填（KPI complaintCount 归因键） */
  responsibleDriverId?: number;
  faultDetail?: string;
  /** @deprecated 兼容旧入参，等同 faultDetail */
  handleResult?: string;
}

export interface ComplaintCompensatePayload {
  handleResult?: string;
  exceptionClaimId?: number;
}

export interface ComplaintRejectPayload {
  rejectReason: string;
}

const ComplaintAPI = {
  page(params: ComplaintPageQuery) {
    return request<unknown, IPageResult<ComplaintRecord>>({
      url: `${COMPLAINT_BASE_URL}/page`,
      method: "get",
      params,
    });
  },
  detail(id: string) {
    return request<unknown, ComplaintRecord>({
      url: `${COMPLAINT_BASE_URL}/${id}`,
      method: "get",
    });
  },
  create(data: ComplaintCreatePayload) {
    return request<unknown, unknown>({
      url: COMPLAINT_BASE_URL,
      method: "post",
      data,
    });
  },
  accept(id: string) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/accept`,
      method: "put",
    });
  },
  fault(id: string, data: ComplaintProcessPayload) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/fault`,
      method: "put",
      data,
    });
  },
  process(id: string, data: ComplaintProcessPayload) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/process`,
      method: "put",
      data,
    });
  },
  compensate(id: string, data: ComplaintCompensatePayload) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/compensate`,
      method: "put",
      data,
    });
  },
  close(id: string) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/close`,
      method: "put",
    });
  },
  reject(id: string, data: ComplaintRejectPayload) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/reject`,
      method: "put",
      data,
    });
  },
  cancel(id: string) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/cancel`,
      method: "put",
    });
  },
  toClaim(id: string) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/to-claim`,
      method: "post",
    });
  },
};

export default ComplaintAPI;
