import request from "@/utils/request";

const EXCEPTION_CLAIM_BASE_URL = "/api/manager/exception-claim";

/**
 * 异常理赔状态（EXC-01 三段式，真源《07》§11.8）
 *
 * 1登记 → 2已定责 → 3已赔付；4已取消（仅登记态可取消）。
 * 流转由后端 StateTransitionValidator 统一校验，前端不得自行放宽。
 */
export enum ExceptionClaimStatus {
  REGISTERED = 1,
  RESPONSIBILITY_CONFIRMED = 2,
  COMPENSATED = 3,
  CANCELLED = 4,
}

export const EXCEPTION_CLAIM_STATUS_LABELS: Record<number, string> = {
  [ExceptionClaimStatus.REGISTERED]: "登记",
  [ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED]: "已定责",
  [ExceptionClaimStatus.COMPENSATED]: "已赔付",
  [ExceptionClaimStatus.CANCELLED]: "已取消",
};

/** 责任方（枚举名，落库 oms_exception_claim.responsible_party） */
export type ResponsibleParty = "DRIVER" | "COURIER" | "STATION" | "CARRIER" | "CUSTOMER";

export const RESPONSIBLE_PARTY_OPTIONS: { value: ResponsibleParty; label: string }[] = [
  { value: "DRIVER", label: "司机" },
  { value: "COURIER", label: "快递员" },
  { value: "STATION", label: "网点" },
  { value: "CARRIER", label: "承运商" },
  { value: "CUSTOMER", label: "客户" },
];

/**
 * 异常类型（与一线上报 netty ExceptionType 同值域，禁止另起第二套分类）
 */
export type ExceptionClaimType =
  | "GOODS_DAMAGED"
  | "REJECTED"
  | "ADDRESS_ERROR"
  | "VEHICLE_BREAKDOWN"
  | "CARGO_LOSS"
  | "DELAY"
  | "OTHER";

export const EXCEPTION_TYPE_OPTIONS: { value: ExceptionClaimType; label: string }[] = [
  { value: "GOODS_DAMAGED", label: "货物破损" },
  { value: "REJECTED", label: "客户拒收" },
  { value: "ADDRESS_ERROR", label: "地址错误" },
  { value: "VEHICLE_BREAKDOWN", label: "车辆故障" },
  { value: "CARGO_LOSS", label: "货物损失" },
  { value: "DELAY", label: "延误" },
  { value: "OTHER", label: "其他异常" },
];

/** 定责理由（枚举白名单，禁自由文本——FR-75 留痕纪律） */
export type ResponsibilityReason =
  | "GOODS_DAMAGED"
  | "CARGO_LOSS"
  | "DELAY"
  | "ADDRESS_ERROR"
  | "VEHICLE_BREAKDOWN"
  | "REJECTED"
  | "OTHER";

export const RESPONSIBILITY_REASON_OPTIONS: { value: ResponsibilityReason; label: string }[] = [
  { value: "GOODS_DAMAGED", label: "货物破损" },
  { value: "CARGO_LOSS", label: "货物丢失/损失" },
  { value: "DELAY", label: "延误" },
  { value: "ADDRESS_ERROR", label: "地址错误/无法联系" },
  { value: "VEHICLE_BREAKDOWN", label: "车辆故障" },
  { value: "REJECTED", label: "客户拒收" },
  { value: "OTHER", label: "其他" },
];

/** 赔付方式（🔴 赔付不入支付通道，仅记账） */
export type CompensateType = "FREIGHT_DEDUCTION" | "OFFLINE_TRANSFER";

export const COMPENSATE_TYPE_OPTIONS: { value: CompensateType; label: string }[] = [
  { value: "FREIGHT_DEDUCTION", label: "运费减免" },
  { value: "OFFLINE_TRANSFER", label: "线下转账登记" },
];

/** 异常理赔记录（字段契约见《08》A.1 / oms_exception_claim） */
export interface ExceptionClaimRecord {
  id: string;
  orderId: string;
  tranOrderId?: string;
  exceptionType: ExceptionClaimType;
  responsibleParty?: ResponsibleParty;
  responsibilityReason?: ResponsibilityReason;
  compensateAmount?: number;
  compensateType?: CompensateType;
  status: ExceptionClaimStatus;
  /** 结案时限（登记时间 + 阈值天数），超期读时计算 */
  deadline?: string;
  remark?: string;
  registerBy?: string;
  registerTime?: string;
  confirmBy?: string;
  confirmTime?: string;
  compensateBy?: string;
  compensateTime?: string;
  cancelBy?: string;
  cancelTime?: string;
  createTime?: string;
  /** 是否超期（未结状态且已过 deadline） */
  overdue?: boolean;
  /** 后端翻译好的展示名，列表直接可用 */
  statusName?: string;
  responsiblePartyName?: string;
  compensateTypeName?: string;
  responsibilityReasonName?: string;
}

/** 后端 IPage 分页结构（Result.data） */
export interface IPageResult<T> {
  records: T[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

/** 理赔分页查询条件 */
export interface ExceptionClaimPageQuery {
  page: number;
  pageSize: number;
  orderId?: number;
  status?: ExceptionClaimStatus;
  responsibleParty?: ResponsibleParty;
  exceptionType?: ExceptionClaimType;
  /** 只看超期单 */
  overdue?: boolean;
}

/** 登记入参 */
export interface ExceptionClaimRegisterPayload {
  orderId: number;
  tranOrderId?: number;
  exceptionType: ExceptionClaimType;
  remark: string;
}

/** 定责入参 */
export interface ExceptionClaimConfirmPayload {
  responsibleParty: ResponsibleParty;
  responsibilityReason: ResponsibilityReason;
}

/** 赔付入参 */
export interface ExceptionClaimCompensatePayload {
  compensateAmount: number;
  compensateType: CompensateType;
  remark: string;
}

/** 导出条件（与分页筛选一致，不分页） */
export interface ExceptionClaimExportQuery {
  orderId?: number;
  status?: ExceptionClaimStatus;
  responsibleParty?: ResponsibleParty;
  exceptionType?: ExceptionClaimType;
  overdue?: boolean;
}

/** 导出行（后端 exportRows 中文表头 Map，列序固定） */
export type ExceptionClaimExportRow = Record<string, string | number | null | undefined>;

const ExceptionClaimAPI = {
  /** 分页查询 */
  page(params: ExceptionClaimPageQuery) {
    return request<unknown, IPageResult<ExceptionClaimRecord>>({
      url: `${EXCEPTION_CLAIM_BASE_URL}/page`,
      method: "get",
      params,
    });
  },
  /** 登记理赔 */
  register(data: ExceptionClaimRegisterPayload) {
    return request<unknown, unknown>({
      url: EXCEPTION_CLAIM_BASE_URL,
      method: "post",
      data,
    });
  },
  /** 定责（登记 → 已定责） */
  confirmResponsibility(id: string, data: ExceptionClaimConfirmPayload) {
    return request<unknown, unknown>({
      url: `${EXCEPTION_CLAIM_BASE_URL}/${id}/responsibility`,
      method: "put",
      data,
    });
  },
  /** 赔付确认（已定责 → 已赔付） */
  compensate(id: string, data: ExceptionClaimCompensatePayload) {
    return request<unknown, unknown>({
      url: `${EXCEPTION_CLAIM_BASE_URL}/${id}/compensate`,
      method: "put",
      data,
    });
  },
  /** 取消理赔（仅登记态） */
  cancel(id: string) {
    return request<unknown, unknown>({
      url: `${EXCEPTION_CLAIM_BASE_URL}/${id}/cancel`,
      method: "put",
    });
  },
  /** 导出留痕（JSON 行数组，前端组 CSV 下载） */
  export(params: ExceptionClaimExportQuery) {
    return request<unknown, ExceptionClaimExportRow[]>({
      url: `${EXCEPTION_CLAIM_BASE_URL}/export`,
      method: "get",
      params,
    });
  },
};

export default ExceptionClaimAPI;
