import request from "@/utils/request";

/**
 * 承运商固定路线包月（FTL-02）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的
 * ManagerCarrierRouteMonthlyController（薄转发 itxinfei-logistics-work /carrier-route-monthly）：
 * - GET  /dispatch/carrier-route-monthly/page                 协议分页
 * - POST /dispatch/carrier-route-monthly/save                 新增/编辑协议
 * - POST /dispatch/carrier-route-monthly/{id}/terminate       终止协议（reason 必填）
 * - GET  /dispatch/carrier-route-monthly/{monthlyId}/bill-preview   月度试算（不落库）
 * - POST /dispatch/carrier-route-monthly/{monthlyId}/bill           出核销单
 * - GET  /dispatch/carrier-route-monthly/bill/page            核销单分页
 * - GET  /dispatch/carrier-route-monthly/bill/{billId}        核销单详情（含逐趟明细）
 * - POST /dispatch/carrier-route-monthly/bill/{billId}/confirm | /settle | /void
 *
 * 服务端分页是 MyBatis-Plus Page（records/total/current/size/pages），不是 items/counts，
 * 前端按 records 取行、total 取总数。
 */
const BASE_URL = "/api/manager/dispatch/carrier-route-monthly";

/** 协议状态：1 生效 / 0 已终止 */
export enum RouteMonthlyStatus {
  ACTIVE = 1,
  TERMINATED = 0,
}

export const ROUTE_MONTHLY_STATUS_LABELS: Record<number, string> = {
  [RouteMonthlyStatus.ACTIVE]: "生效",
  [RouteMonthlyStatus.TERMINATED]: "已终止",
};

/** 核销单状态：0 待确认 / 1 已确认 / 2 已结算 / 3 已作废 */
export enum RouteMonthlyBillStatus {
  PENDING = 0,
  CONFIRMED = 1,
  SETTLED = 2,
  VOID = 3,
}

export const ROUTE_MONTHLY_BILL_STATUS_LABELS: Record<number, string> = {
  [RouteMonthlyBillStatus.PENDING]: "待确认",
  [RouteMonthlyBillStatus.CONFIRMED]: "已确认",
  [RouteMonthlyBillStatus.SETTLED]: "已结算",
  [RouteMonthlyBillStatus.VOID]: "已作废",
};

/** MyBatis-Plus 分页壳 */
export interface MpPage<T> {
  records: T[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

/** 包月协议（work_carrier_route_monthly） */
export interface RouteMonthlyRecord {
  id: string;
  carrierId?: string;
  carrierName?: string | null;
  transportLineId?: string;
  transportLineName?: string | null;
  tripsId?: string | null;
  tripsName?: string | null;
  periodStart?: string;
  periodEnd?: string;
  monthlyAmount?: number;
  /** 每期含趟次；null=不限趟 */
  includedTrips?: number | null;
  excessUnitPrice?: number | null;
  settleDay?: number | null;
  status?: number;
  terminateReason?: string | null;
  terminateTime?: string | null;
  remark?: string | null;
  createTime?: string;
}

/** 协议保存入参（承运商与线路建好后不可改，改线路请终止后新建） */
export interface RouteMonthlySavePayload {
  id?: string;
  carrierId: string;
  carrierName?: string;
  transportLineId: string;
  transportLineName?: string;
  tripsId?: string | null;
  tripsName?: string | null;
  periodStart: string;
  periodEnd: string;
  monthlyAmount: number;
  includedTrips?: number | null;
  excessUnitPrice?: number | null;
  settleDay?: number | null;
  remark?: string;
}

/** 核销单（work_carrier_route_monthly_bill） */
export interface RouteMonthlyBillRecord {
  id: string;
  billNo: string;
  monthlyId?: string;
  carrierId?: string;
  carrierName?: string | null;
  transportLineId?: string;
  transportLineName?: string | null;
  billingMonth?: string;
  billingStart?: string;
  billingEnd?: string;
  monthlyAmount?: number;
  includedTrips?: number | null;
  excessUnitPrice?: number | null;
  tripCount?: number;
  excessTrips?: number;
  excessAmount?: number;
  totalAmount?: number;
  status?: number;
  confirmTime?: string | null;
  settleTime?: string | null;
  voidReason?: string | null;
  voidTime?: string | null;
  remark?: string | null;
  createTime?: string;
}

/** 核销明细一行（一趟配载方案） */
export interface RouteMonthlyBillDetailRow {
  id?: string;
  billId?: string;
  loadPlanId?: string;
  planNo?: string;
  truckId?: string;
  departTime?: string;
  tripSeq?: number;
  /** 0 含趟内 / 1 超趟 */
  excessFlag?: number;
  amount?: number;
}

/** 月度试算结果（不落库） */
export interface RouteMonthlyBillPreview {
  monthlyId?: string;
  carrierId?: string;
  carrierName?: string;
  transportLineId?: string;
  transportLineName?: string;
  tripsId?: string | null;
  tripsName?: string | null;
  billingMonth?: string;
  billingStart?: string;
  billingEnd?: string;
  /** 金额字段服务端按字符串小数返回，展示前统一 toMoney */
  monthlyAmount?: number | string;
  includedTrips?: number | null;
  excessUnitPrice?: number | string | null;
  tripCount?: number;
  excessTrips?: number;
  excessAmount?: number | string;
  totalAmount?: number | string;
  /** 属本期但已被其它核销单结算掉的趟次数量 */
  settledExcludedCount?: number;
  trips?: Array<{
    loadPlanId?: string;
    planNo?: string;
    truckId?: string;
    departTime?: string;
    tripSeq?: number;
    excessFlag?: number;
    amount?: number | string;
  }>;
}

export interface RouteMonthlyQuery {
  page: number;
  pageSize: number;
  carrierId?: string;
  transportLineId?: string;
  status?: number;
  keyword?: string;
}

export interface RouteMonthlyBillQuery {
  page: number;
  pageSize: number;
  monthlyId?: string;
  carrierId?: string;
  billingMonth?: string;
  status?: number;
}

const CarrierRouteMonthlyAPI = {
  page(params: RouteMonthlyQuery) {
    return request<unknown, MpPage<RouteMonthlyRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  save(data: RouteMonthlySavePayload) {
    return request<unknown, RouteMonthlyRecord>({
      url: `${BASE_URL}/save`,
      method: "post",
      data,
    });
  },

  terminate(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/terminate`,
      method: "post",
      params: { reason },
    });
  },

  /** 月度核销试算：返回趟次、超趟、金额与逐趟明细，不落库 */
  billPreview(monthlyId: string, billingMonth: string) {
    return request<unknown, RouteMonthlyBillPreview>({
      url: `${BASE_URL}/${monthlyId}/bill-preview`,
      method: "get",
      params: { billingMonth },
    });
  },

  /** 按试算结果出核销单（同协议同月唯一，重复出单后端拒绝） */
  generateBill(monthlyId: string, billingMonth: string) {
    return request<unknown, RouteMonthlyBillRecord>({
      url: `${BASE_URL}/${monthlyId}/bill`,
      method: "post",
      params: { billingMonth },
    });
  },

  billPage(params: RouteMonthlyBillQuery) {
    return request<unknown, MpPage<RouteMonthlyBillRecord>>({
      url: `${BASE_URL}/bill/page`,
      method: "get",
      params,
    });
  },

  billDetail(billId: string) {
    return request<unknown, { bill: RouteMonthlyBillRecord; details: RouteMonthlyBillDetailRow[] }>({
      url: `${BASE_URL}/bill/${billId}`,
      method: "get",
    });
  },

  confirmBill(billId: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/bill/${billId}/confirm`,
      method: "post",
    });
  },

  settleBill(billId: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/bill/${billId}/settle`,
      method: "post",
    });
  },

  voidBill(billId: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/bill/${billId}/void`,
      method: "post",
      params: { reason },
    });
  },
};

/** 金额展示：统一两位小数，空值给占位符（服务端可能给字符串或科学计数） */
export function toMoney(value: number | string | null | undefined, empty = "-"): string {
  if (value === null || value === undefined || value === "") return empty;
  const num = typeof value === "number" ? value : Number(value);
  if (Number.isNaN(num)) return empty;
  return num.toFixed(2);
}

export default CarrierRouteMonthlyAPI;
