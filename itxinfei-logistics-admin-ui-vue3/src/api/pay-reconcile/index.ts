import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/finance/pay-reconcile";

/**
 * 渠道对账文件导入与差异比对（PAY-04，《138》）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 oms /pay-reconcile）：
 * - GET  /page          批次分页（channel/status/日期区间/关键字）
 * - GET  /{id}          批次详情
 * - GET  /{id}/details  明细分页（matchStatus/关键字）
 * - POST /import        导入账单行（rows + reconcileDate + channel + fileName）
 * - POST /{id}/confirm  确认核对
 *
 * 权限码（sys_menu 283/28301~28304）：finance:pay-reconcile:page|detail|import|confirm。
 *
 * 🔴 登记态口径（D-65 + Q-X46）：只做导入、比对与留痕，不产生资金动作；
 * 差异处置复用已有线下/对公核销入口（POD-09），本页不提供新的核销能力。
 */

/** 对账批次状态（真源 PayReconcileBatchStatus / StateTransitionValidator） */
export enum ReconcileBatchStatus {
  /** 待核对 */
  PENDING = 0,
  /** 已核对 */
  CONFIRMED = 1,
}

export const BATCH_STATUS_LABELS: Record<number, string> = {
  [ReconcileBatchStatus.PENDING]: "待核对",
  [ReconcileBatchStatus.CONFIRMED]: "已核对",
};

export const BATCH_STATUS_TAG_TYPES: Record<number, "warning" | "success"> = {
  [ReconcileBatchStatus.PENDING]: "warning",
  [ReconcileBatchStatus.CONFIRMED]: "success",
};

/** 逐笔匹配状态（真源 PayReconcileMatchStatus） */
export enum ReconcileMatchStatus {
  /** 待匹配（导入初始值，正常流程不会落库） */
  UNMATCHED = 0,
  /** 已匹配 */
  MATCHED = 1,
  /** 我方有渠道无 */
  OURS_ONLY = 2,
  /** 渠道有我方无 */
  CHANNEL_ONLY = 3,
  /** 金额不符 */
  AMOUNT_MISMATCH = 4,
}

export const MATCH_STATUS_LABELS: Record<number, string> = {
  [ReconcileMatchStatus.UNMATCHED]: "待匹配",
  [ReconcileMatchStatus.MATCHED]: "已匹配",
  [ReconcileMatchStatus.OURS_ONLY]: "我方有渠道无",
  [ReconcileMatchStatus.CHANNEL_ONLY]: "渠道有我方无",
  [ReconcileMatchStatus.AMOUNT_MISMATCH]: "金额不符",
};

/** 差异类状态（2/3/4）：列表高亮与筛选共用同一份判定 */
export const DIFF_MATCH_STATUSES: number[] = [
  ReconcileMatchStatus.OURS_ONLY,
  ReconcileMatchStatus.CHANNEL_ONLY,
  ReconcileMatchStatus.AMOUNT_MISMATCH,
];

export const MATCH_STATUS_TAG_TYPES: Record<number, "info" | "success" | "warning" | "danger"> = {
  [ReconcileMatchStatus.UNMATCHED]: "info",
  [ReconcileMatchStatus.MATCHED]: "success",
  [ReconcileMatchStatus.OURS_ONLY]: "warning",
  [ReconcileMatchStatus.CHANNEL_ONLY]: "danger",
  [ReconcileMatchStatus.AMOUNT_MISMATCH]: "danger",
};

/** 对账渠道（与后端 SUPPORTED_CHANNELS 一致） */
export const RECONCILE_CHANNEL_LABELS: Record<string, string> = {
  wechat: "微信支付",
  alipay: "支付宝",
  mock: "模拟支付",
};

export interface PayReconcileBatchRecord {
  id: string;
  /** 批次号 RC+yyyyMMdd+4位日序号 */
  batchNo: string;
  reconcileDate: string;
  channel: string;
  fileName?: string;
  totalCount: number;
  totalAmount: number | string;
  matchedCount: number;
  diffCount: number;
  status: number;
  confirmBy?: string;
  confirmTime?: string;
  remark?: string;
  createBy?: string;
  createTime?: string;
}

export interface PayReconcileDetailRecord {
  id: string;
  batchId: string;
  /** 账单第几行（自 1 起；我方多出来的行没有行号） */
  rowNo?: number;
  channelTradeNo?: string;
  payNo?: string;
  amount: number | string;
  payTime?: string;
  matchStatus: number;
  /** 我方支付单主键（字符串型） */
  ourPayOrderId?: string;
  ourPayNo?: string;
  ourAmount?: number | string;
  orderId?: string;
  orderNo?: string;
  handleRemark?: string;
}

export interface PayReconcileQuery {
  page: number;
  pageSize: number;
  channel?: string;
  status?: number | "";
  beginDate?: string;
  endDate?: string;
  keyword?: string;
}

export interface PayReconcileDetailQuery {
  page: number;
  pageSize: number;
  matchStatus?: number | "";
  keyword?: string;
}

/** 账单行（ExcelJS 解析结果，字段名与模板表头一致） */
export interface PayReconcileImportRow {
  channelTradeNo?: string;
  payNo?: string;
  amount?: number | string;
  payTime?: string;
}

/** 导入结果（坏行不整批回滚，合法行照常入库） */
export interface PayReconcileImportResult {
  total: number;
  failCount: number;
  failRows: { row: number; reason: string }[];
  batchId: string | null;
  batchNo: string | null;
  matchedCount: number;
  diffCount: number;
}

const PayReconcileAPI = {
  page(params: PayReconcileQuery) {
    return request<unknown, IPageResult<PayReconcileBatchRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  detail(id: string) {
    return request<unknown, PayReconcileBatchRecord>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  details(id: string, params: PayReconcileDetailQuery) {
    return request<unknown, IPageResult<PayReconcileDetailRecord>>({
      url: `${BASE_URL}/${id}/details`,
      method: "get",
      params,
    });
  },

  importRows(data: { rows: PayReconcileImportRow[]; reconcileDate: string; channel: string; fileName: string }) {
    return request<unknown, PayReconcileImportResult>({
      url: `${BASE_URL}/import`,
      method: "post",
      data,
    });
  },

  confirm(id: string, remark?: string) {
    return request<unknown, PayReconcileBatchRecord>({
      url: `${BASE_URL}/${id}/confirm`,
      method: "post",
      data: { remark },
    });
  },
};

export default PayReconcileAPI;
