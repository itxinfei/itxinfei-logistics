import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/finance/offline-payment";

/**
 * 对公转账到账登记与核销（C18-POD-09 / 《133》AC-3）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 oms /offline-payment）：
 * - GET  /settlement-options  未结算应收结算单下拉
 * - GET  /page                分页（status/settlementOrderId/keyword）
 * - POST /submit              录款（回单号幂等）
 * - POST /{id}/bind           关联结算单
 * - POST /{id}/confirm        核销（0→1，同事务累加结算单已结算金额）
 * - POST /{id}/dispute        标记争议（0→2，原因必填）
 *
 * 权限码：finance:offline-payment:page|submit|bind|confirm|dispute（菜单 258/25801~5）
 */

/** 核销状态（字典 offline_payment_status：0 待核销 / 1 已核销 / 2 有争议） */
export enum OfflinePaymentStatus {
  PENDING = 0,
  CONFIRMED = 1,
  DISPUTED = 2,
}

export const OFFLINE_PAYMENT_STATUS_LABELS: Record<number, string> = {
  [OfflinePaymentStatus.PENDING]: "待核销",
  [OfflinePaymentStatus.CONFIRMED]: "已核销",
  [OfflinePaymentStatus.DISPUTED]: "有争议",
};

export interface OfflinePaymentRecord {
  id: string;
  receiptNo: string;
  payerName: string;
  amount: number | string;
  settlementOrderId?: string;
  status: OfflinePaymentStatus;
  confirmBy?: string;
  confirmTime?: string;
  remark?: string;
  createBy?: string;
  createTime?: string;
}

export interface OfflinePaymentQuery {
  page: number;
  pageSize: number;
  status?: number;
  settlementOrderId?: string;
  keyword?: string;
}

export interface SettlementOption {
  id: string;
  orderNo?: string;
  receivableAmount?: number | string;
  settledAmount?: number | string;
  status?: number;
}

const OfflinePaymentAPI = {
  settlementOptions() {
    return request<unknown, SettlementOption[]>({
      url: `${BASE_URL}/settlement-options`,
      method: "get",
    });
  },

  page(params: OfflinePaymentQuery) {
    return request<unknown, IPageResult<OfflinePaymentRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  submit(data: {
    receiptNo: string;
    payerName: string;
    amount: number | string;
    settlementOrderId?: string;
    remark?: string;
  }) {
    return request<unknown, OfflinePaymentRecord>({
      url: `${BASE_URL}/submit`,
      method: "post",
      data,
    });
  },

  bind(id: string, settlementOrderId: string) {
    return request<unknown, OfflinePaymentRecord>({
      url: `${BASE_URL}/${id}/bind`,
      method: "post",
      data: { settlementOrderId },
    });
  },

  confirm(id: string, remark?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/confirm`,
      method: "post",
      data: { remark: remark?.trim() || undefined },
    });
  },

  dispute(id: string, remark: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/dispute`,
      method: "post",
      data: { remark: remark.trim() },
    });
  },
};

export default OfflinePaymentAPI;
