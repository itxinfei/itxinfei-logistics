import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/pay-refund";

/**
 * 退款申请两级审批登记态（PAY-03，《137》）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 oms /pay-refund-apply）：
 * - GET  /page            分页（status/orderId/keyword/时间区间）
 * - GET  /{id}            详情
 * - POST /submit          发起（orderId + 金额/原因，落库为待初审）
 * - POST /{id}/first      初审（pass=true 转待终审；false 驳回，原因必填）
 * - POST /{id}/final      终审（pass=true 转审批通过；false 驳回）
 * - POST /{id}/cancel     作废（仅申请人本人）
 * - POST /{id}/record     登记线下退款（不调用渠道 API）
 *
 * 权限码（sys_menu 25906~25910 + 既有 21013）：
 *   order:refund 发起/作废（21013）、order:refund:list 列表/详情（25907）、
 *   order:refund:first 初审（25908）、order:refund:final 终审（25909）、
 *   order:refund:record 登记（25910）。
 *
 * 🔴 登记态口径：真实支付通道挂起，「已完成」只表示线下退款已登记，不代表资金已退回。
 */

/** 退款申请状态（真源 PayRefundApplyStatus / StateTransitionValidator） */
export enum RefundApplyStatus {
  /** 待初审 */
  PENDING_FIRST = 1,
  /** 待终审 */
  PENDING_FINAL = 2,
  /** 审批通过（待登记线下退款） */
  APPROVED = 3,
  /** 已驳回（终态） */
  REJECTED = 4,
  /** 已作废（终态） */
  CANCELLED = 5,
  /** 已完成（线下退款已登记，终态） */
  REFUND_RECORDED = 6,
}

export const REFUND_STATUS_LABELS: Record<number, string> = {
  [RefundApplyStatus.PENDING_FIRST]: "待初审",
  [RefundApplyStatus.PENDING_FINAL]: "待终审",
  [RefundApplyStatus.APPROVED]: "审批通过",
  [RefundApplyStatus.REJECTED]: "已驳回",
  [RefundApplyStatus.CANCELLED]: "已作废",
  [RefundApplyStatus.REFUND_RECORDED]: "已完成",
};

/** 状态标签色调：进行中的两态用 warning/primary，成功绿，失败灰红 */
export const REFUND_STATUS_TAG_TYPES: Record<number, "warning" | "primary" | "success" | "danger" | "info"> = {
  [RefundApplyStatus.PENDING_FIRST]: "warning",
  [RefundApplyStatus.PENDING_FINAL]: "primary",
  [RefundApplyStatus.APPROVED]: "success",
  [RefundApplyStatus.REJECTED]: "danger",
  [RefundApplyStatus.CANCELLED]: "info",
  [RefundApplyStatus.REFUND_RECORDED]: "success",
};

/** 支付渠道展示 */
export const PAY_CHANNEL_LABELS: Record<string, string> = {
  wechat: "微信支付",
  alipay: "支付宝",
  mock: "模拟支付",
};

export interface RefundApplyRecord {
  id: string;
  /** 退款申请单号 RF+yyyyMMdd+4位日序号 */
  applyNo: string;
  orderId: string;
  paymentOrderId: string;
  payNo?: string;
  payChannel?: string;
  refundAmount: number | string;
  refundReason?: string;
  status: number;
  firstReviewer?: string;
  firstReviewTime?: string;
  firstReviewRemark?: string;
  finalReviewer?: string;
  finalReviewTime?: string;
  finalReviewRemark?: string;
  /** 最近一次驳回/作废原因 */
  rejectReason?: string;
  voucherNo?: string;
  voucherUrl?: string;
  actualRefundAmount?: number | string;
  reverseAmount?: number | string;
  reverseReason?: string;
  refundFinishTime?: string;
  createBy?: string;
  createTime?: string;
}

export interface RefundApplyQuery {
  page: number;
  pageSize: number;
  status?: number | "";
  orderId?: string;
  keyword?: string;
  beginTime?: string;
  endTime?: string;
}

/** 发起退款申请入参 */
export interface RefundSubmitPayload {
  orderId: string;
  refundAmount: number;
  refundReason?: string;
  /** 账单已对账/已核销时必填 */
  reverseAmount?: number;
  reverseReason?: string;
}

/** 审批入参：pass=true 通过；pass=false 驳回且 reason 必填 */
export interface RefundReviewPayload {
  pass: boolean;
  remark?: string;
}

/** 登记线下退款入参 */
export interface RefundRecordPayload {
  voucherNo: string;
  voucherUrl?: string;
  actualRefundAmount: number;
  reverseAmount?: number;
  reverseReason?: string;
}

const PayRefundAPI = {
  page(params: RefundApplyQuery) {
    return request<unknown, IPageResult<RefundApplyRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  detail(id: string) {
    return request<unknown, RefundApplyRecord>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  submit(data: RefundSubmitPayload) {
    return request<unknown, RefundApplyRecord>({
      url: `${BASE_URL}/submit`,
      method: "post",
      data,
    });
  },

  firstReview(id: string, data: RefundReviewPayload) {
    return request<unknown, RefundApplyRecord>({
      url: `${BASE_URL}/${id}/first`,
      method: "post",
      data,
    });
  },

  finalReview(id: string, data: RefundReviewPayload) {
    return request<unknown, RefundApplyRecord>({
      url: `${BASE_URL}/${id}/final`,
      method: "post",
      data,
    });
  },

  cancel(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/cancel`,
      method: "post",
      data: { reason },
    });
  },

  recordOffline(id: string, data: RefundRecordPayload) {
    return request<unknown, RefundApplyRecord>({
      url: `${BASE_URL}/${id}/record`,
      method: "post",
      data,
    });
  },
};

export default PayRefundAPI;
