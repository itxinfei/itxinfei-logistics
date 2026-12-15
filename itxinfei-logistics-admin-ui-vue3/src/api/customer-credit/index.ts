import request from "@/utils/request";

const BASE_URL = "/api/manager/report/customer-credit";

/**
 * 客户价值报表（《79》卡 E ⑤ RPT-07）
 *
 * - POST /report/customer-credit/rebuild   重新归集（覆盖式，权限 report:customer-credit:rebuild）
 * - GET  /report/customer-credit/page      客户列表（金额倒序，附等级阈值）
 * - GET  /report/customer-credit/trend     单客户按月趋势
 *
 * 口径：金额取结算单 receivable_amount 合计（客户、应收方向）；单均 = 金额 ÷ 单数；
 * 等级 1~5 由后端阈值配置换算，前端只展示，不自己算。
 */

export interface CustomerCreditRow {
  id: string;
  clientId: string;
  /** 客户等级 1~5 */
  level: number;
  totalAmount: number;
  orderCount: number;
  avgAmount: number;
  statStart?: string | null;
  statEnd?: string | null;
  computeTime?: string | null;
}

export interface CustomerCreditPageResult {
  items: CustomerCreditRow[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
  /** 等级阈值（元），索引 0 对应等级 1 */
  thresholds: number[];
}

export interface CustomerCreditTrendPoint {
  /** yyyy-MM */
  month: string;
  amount: number;
  orderCount: number;
}

export interface CustomerCreditTrendResult {
  clientId: string;
  months: number;
  points: CustomerCreditTrendPoint[];
}

export interface CustomerCreditRebuildResult {
  clientCount: number;
  startDate?: string | null;
  endDate: string;
  levels: Array<{ level: number; threshold: number; clientCount: number; totalAmount: number }>;
  thresholds: number[];
}

const CustomerCreditAPI = {
  /** 重新归集（覆盖式） */
  rebuild(params?: { startDate?: string; endDate?: string }) {
    return request<unknown, CustomerCreditRebuildResult>({
      url: `${BASE_URL}/rebuild`,
      method: "post",
      params,
    });
  },

  /** 客户价值列表 */
  page(params: { page: number; pageSize: number; level?: number }) {
    return request<unknown, CustomerCreditPageResult>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 单客户按月趋势 */
  trend(clientId: string, months = 6) {
    return request<unknown, CustomerCreditTrendResult>({
      url: `${BASE_URL}/trend`,
      method: "get",
      params: { clientId, months },
    });
  },
};

export default CustomerCreditAPI;
