import request from "@/utils/request";

const COMPLAINT_BASE_URL = "/api/manager/complaint";

/**
 * 客服工单状态（C19，1待受理 → 2处理中 → 3已解决 → 4已关闭 / 1→5已取消）
 *
 * 流转由后端 StateTransitionValidator 统一校验，前端不得自行放宽。
 */
export enum ComplaintStatus {
  PENDING = 1,
  PROCESSING = 2,
  RESOLVED = 3,
  CLOSED = 4,
  CANCELLED = 5,
}

export const COMPLAINT_STATUS_LABELS: Record<number, string> = {
  [ComplaintStatus.PENDING]: "待受理",
  [ComplaintStatus.PROCESSING]: "处理中",
  [ComplaintStatus.RESOLVED]: "已解决",
  [ComplaintStatus.CLOSED]: "已关闭",
  [ComplaintStatus.CANCELLED]: "已取消",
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

/** 责任方（复用 EXC-01 ResponsibleParty 口径；DRIVER 时须指定定责司机） */
export type ResponsibleParty = "DRIVER" | "COURIER" | "STATION" | "CARRIER" | "CUSTOMER";

export const RESPONSIBLE_PARTY_OPTIONS: { value: ResponsibleParty; label: string }[] = [
  { value: "DRIVER", label: "司机" },
  { value: "COURIER", label: "快递员" },
  { value: "STATION", label: "网点" },
  { value: "CARRIER", label: "承运商" },
  { value: "CUSTOMER", label: "客户" },
];

/** 工单类型（服务投诉轴，与 EXC-01 理赔类型正交，不复用；见《C19落地方案》D2） */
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

/** 客服工单记录（字段契约 oms exc_complaint_order） */
export interface ComplaintRecord {
  id: string;
  orderNo: string;
  orderId?: string;
  source: number;
  type: ComplaintType;
  title: string;
  description: string;
  attachments?: string;
  priority: number;
  status: ComplaintStatus;
  handlerId?: string;
  responsibleParty?: ResponsibleParty;
  responsibleDriverId?: string;
  handleResult?: string;
  /** 破损转理赔回填 oms_exception_claim.id */
  claimId?: string;
  deadline?: string;
  closeTime?: string;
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
}

export interface ComplaintProcessPayload {
  responsibleParty: ResponsibleParty;
  /** 责任方为 DRIVER 时必填（KPI complaintCount 归因键） */
  responsibleDriverId?: number;
  handleResult: string;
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
  process(id: string, data: ComplaintProcessPayload) {
    return request<unknown, unknown>({
      url: `${COMPLAINT_BASE_URL}/${id}/process`,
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
