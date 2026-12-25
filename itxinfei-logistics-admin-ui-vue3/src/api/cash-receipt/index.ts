import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/finance/cash-receipt";

/**
 * 线下现金收款核对（C18 / 《117》卡 A-1）
 *
 * 经网关 /api/manager 访问 web-manager（薄转发 itxinfei-logistics-oms /cash-receipt）：
 * - GET  /page            分页（status/orderId/driverId 过滤）
 * - POST /{id}/confirm    财务确认（0→1，备注选填）
 * - POST /{id}/dispute    财务标记争议（0→2，原因必填）
 *
 * 权限码：finance:cash-receipt:page|confirm|dispute（菜单 257/25701~3）
 */

/** 核对状态（字典 cash_receipt_status：0 待核对 / 1 已确认 / 2 有争议） */
export enum CashReceiptStatus {
  PENDING = 0,
  CONFIRMED = 1,
  DISPUTED = 2,
}

export const CASH_RECEIPT_STATUS_LABELS: Record<number, string> = {
  [CashReceiptStatus.PENDING]: "待核对",
  [CashReceiptStatus.CONFIRMED]: "已确认",
  [CashReceiptStatus.DISPUTED]: "有争议",
};

export interface CashReceiptRecord {
  id: string;
  orderId: string;
  driverId: string;
  /** 金额（后端 decimal 序列化为字符串或数字） */
  amount: number | string;
  /** 收款凭证照片 URL（必传） */
  photoUrl: string;
  status: CashReceiptStatus;
  confirmBy?: string;
  confirmTime?: string;
  /** 核对备注 / 争议原因 */
  remark?: string;
  createBy?: string;
  createTime?: string;
}

export interface CashReceiptQuery {
  page: number;
  pageSize: number;
  status?: number;
  orderId?: string;
  driverId?: string;
}

const CashReceiptAPI = {
  /** 分页查询 */
  page(params: CashReceiptQuery) {
    return request<unknown, IPageResult<CashReceiptRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 确认收款（备注选填；仅待核对可操作） */
  confirm(id: string, remark?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/confirm`,
      method: "post",
      data: { remark: remark?.trim() || undefined },
    });
  },

  /** 标记争议（原因必填，后端二次强制校验） */
  dispute(id: string, remark: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/dispute`,
      method: "post",
      data: { remark: remark.trim() },
    });
  },
};

export default CashReceiptAPI;

/**
 * 凭证地址兼容：http(s)/data 原样返回；相对 /api 路径在 dev 下补 VITE_API_BASE
 * （axios 实例自带 baseURL，但 <img src> 不走 axios，需手动拼）。
 */
export function resolveCashPhoto(url?: string | null): string {
  if (!url) return "";
  if (/^https?:\/\//i.test(url) || url.startsWith("data:") || url.startsWith("blob:")) {
    return url;
  }
  const base = import.meta.env.VITE_API_BASE || "";
  if (base && url.startsWith("/api/")) {
    return base.replace(/\/$/, "") + url;
  }
  return url;
}
