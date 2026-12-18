import request from "@/utils/request";

/**
 * 应付付款单（FEAT-015）
 *
 * 流程：申请（0待审批）→ 批准（1已批准）→ 线下打款登记（2已支付）。
 * D-27 红线：不接支付通道，「已支付」只是财务在线下完成对公转账后的登记留痕（需填银行回单号）。
 * 防重复付款：同一张对账单只允许一张未作废的付款单。后端 /api/manager/payable-payment/**。
 */
const PAYMENT_BASE_URL = "/api/manager/payable-payment";

/** 付款单状态：0待审批 1已批准 2已支付 3已作废 */
export const PayablePaymentStatus = {
  APPLYING: 0,
  APPROVED: 1,
  PAID: 2,
  CANCELLED: 3,
} as const;

export const PAYABLE_PAYMENT_STATUS_LABELS: Record<number, string> = {
  0: "待审批",
  1: "已批准",
  2: "已支付",
  3: "已作废",
};

export interface PayablePaymentRecord {
  id: string;
  paymentNo: string;
  billId: string;
  carrierId: string;
  amount: number;
  status: number;
  applyBy?: string;
  applyTime?: string;
  approveBy?: string;
  approveTime?: string;
  payBy?: string;
  payTime?: string;
  /** 线下打款凭证号（银行回单号） */
  payVoucher?: string;
  remark?: string;
  createTime?: string;
}

export interface PayablePaymentPageQuery {
  page?: number;
  pageSize?: number;
  paymentNo?: string;
  carrierId?: string;
  billId?: string;
  status?: number;
}

const PayablePaymentAPI = {
  /** 申请付款（防重复：同账单存在未作废单时后端返回既有单） */
  apply(billId: string) {
    return request<unknown, PayablePaymentRecord>({
      url: `${PAYMENT_BASE_URL}/apply`,
      method: "post",
      params: { billId },
    });
  },

  /** 付款单分页（IPage：records / total） */
  page(params: PayablePaymentPageQuery) {
    return request<unknown, { records: PayablePaymentRecord[]; total: number }>({
      url: `${PAYMENT_BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 批准付款（0→1） */
  approve(id: string) {
    return request({ url: `${PAYMENT_BASE_URL}/${id}/approve`, method: "post" });
  },

  /** 线下打款登记（1→2，payVoucher 为银行回单号，必填） */
  pay(id: string, payVoucher: string) {
    return request({ url: `${PAYMENT_BASE_URL}/${id}/pay`, method: "post", params: { payVoucher } });
  },

  /** 作废付款单（0/1→3，已支付不可作废） */
  cancel(id: string) {
    return request({ url: `${PAYMENT_BASE_URL}/${id}/cancel`, method: "post" });
  },
};

export default PayablePaymentAPI;
