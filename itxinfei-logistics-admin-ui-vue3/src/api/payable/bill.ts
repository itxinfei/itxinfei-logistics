import request from "@/utils/request";
import type { CarrierPayableRecord } from "@/api/payable";

/**
 * 承运商对账单（FEAT-015）
 *
 * 一张 = 一个承运商一个自然月的应付归集，是付款的凭据：
 * 生成时把「已确认且未归集」的应付行锁定进本单（bill_id 回写），总额只在差异增删时重算。
 * 状态 0待确认 → 1已确认 → 2已付款。后端 /api/manager/payable-bill/**。
 */
const BILL_BASE_URL = "/api/manager/payable-bill";

/** 对账单状态：0待确认 1已确认 2已付款 */
export const PayableBillStatus = {
  PENDING: 0,
  CONFIRMED: 1,
  PAID: 2,
} as const;

export const PAYABLE_BILL_STATUS_LABELS: Record<number, string> = {
  0: "待确认",
  1: "已确认",
  2: "已付款",
};

/** 差异原因（与后端 CarrierPayableBillDiff.REASON_* 一致） */
export const PayableBillDiffReason = {
  PRICE_DIFF: "PRICE_DIFF",
  PAYABLE_MISSING: "PAYABLE_MISSING",
  CLAIM_OPEN: "CLAIM_OPEN",
  OTHER: "OTHER",
} as const;

export const PAYABLE_BILL_DIFF_REASON_LABELS: Record<string, string> = {
  PRICE_DIFF: "单价口径差异",
  PAYABLE_MISSING: "应付未归集(补录)",
  CLAIM_OPEN: "理赔未结案扣款",
  OTHER: "其他",
};

export interface CarrierPayableBillRecord {
  id: string;
  billNo: string;
  carrierId: string;
  /** 账期 yyyy-MM */
  periodMonth: string;
  totalAmount: number;
  diffAmount: number;
  status: number;
  confirmBy?: string;
  confirmTime?: string;
  remark?: string;
  createTime?: string;
}

export interface PayableBillDiffRecord {
  id: string;
  billId: string;
  payableId?: string;
  /** 差异金额，可正可负 */
  amount: number;
  reason: string;
  remark?: string;
  createBy?: string;
  createTime?: string;
}

export interface PayableBillDetail {
  bill: CarrierPayableBillRecord;
  items: CarrierPayableRecord[];
  diffs: PayableBillDiffRecord[];
}

export interface PayableBillPageQuery {
  page?: number;
  pageSize?: number;
  billNo?: string;
  carrierId?: string;
  status?: number;
}

export interface PayableBillDiffPayload {
  payableId?: string;
  /** 字符串传参，后端按 BigDecimal 解析，避免前端浮点精度丢失 */
  amount: string;
  reason?: string;
  remark?: string;
}

const PayableBillAPI = {
  /**
   * 生成对账单（按承运商+账期归集已确认应付，幂等）
   *
   * 无可归集行时后端返回 400「无可归集的已确认应付，未生成对账单」。
   */
  generate(carrierId: string, month?: string) {
    return request<unknown, CarrierPayableBillRecord>({
      url: `${BILL_BASE_URL}/generate`,
      method: "post",
      params: { carrierId, month },
    });
  },

  /** 对账单分页（IPage：records / total） */
  page(params: PayableBillPageQuery) {
    return request<unknown, { records: CarrierPayableBillRecord[]; total: number }>({
      url: `${BILL_BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 对账单详情（含归集应付行与差异行） */
  detail(id: string) {
    return request<unknown, PayableBillDetail>({ url: `${BILL_BASE_URL}/${id}/detail`, method: "get" });
  },

  /** 确认对账单（0→1） */
  confirm(id: string, remark?: string) {
    return request({ url: `${BILL_BASE_URL}/${id}/confirm`, method: "post", params: { remark } });
  },

  /** 追加差异行并重算总额（仅待确认态） */
  addDiff(id: string, payload: PayableBillDiffPayload) {
    return request({
      url: `${BILL_BASE_URL}/${id}/diff`,
      method: "post",
      params: payload,
    });
  },

  /** 删除差异行并重算总额（仅待确认态） */
  removeDiff(diffId: string) {
    return request({ url: `${BILL_BASE_URL}/diff/remove`, method: "post", params: { diffId } });
  },
};

export default PayableBillAPI;
