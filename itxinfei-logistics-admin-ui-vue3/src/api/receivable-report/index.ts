import request from "@/utils/request";

const BASE_URL = "/api/manager/freight-bill";

/**
 * 账龄类报表（《79》卡 E ②③）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - GET /freight-bill/receivable-aging   RPT-04 账期回款（账龄四桶 + 回款率）
 * - GET /freight-bill/bad-debt           RPT-05 坏账账龄（>90 天未核销）
 *
 * 口径（与后端一致）：
 * - 账龄基准日 = 账单账期结束日 period_end，账龄天数 = 基准日 − periodEnd；
 * - 四桶 = 0-30 / 31-60 / 61-90 / 90+，只统计未核销金额；
 * - 回款率 = 已核销金额 ÷ 应收总额；分母为 0 时为 null（页面显示"无应收"）。
 */

/** RPT-04：单个客户的账龄聚合行 */
export interface ReceivableAgingRow {
  customerId: string;
  billCount: number;
  /** 应收合计（区间内非作废账单） */
  receivable: number;
  /** 已核销（status=2） */
  settled: number;
  /** 未核销 */
  outstanding: number;
  bucket0To30: number;
  bucket31To60: number;
  bucket61To90: number;
  bucketOver90: number;
  /** 回款率，0~1 之间的小数；无应收时为 null */
  repaymentRate: number | null;
}

export interface ReceivableAgingTotal {
  billCount: number;
  receivable: number;
  settled: number;
  outstanding: number;
  bucket0To30: number;
  bucket31To60: number;
  bucket61To90: number;
  bucketOver90: number;
  repaymentRate: number | null;
}

export interface ReceivableAgingResult {
  rows: ReceivableAgingRow[];
  total: ReceivableAgingTotal;
  endDate: string;
  collected: boolean;
  /** 口径说明（后端下发，避免前端硬编码解释） */
  scopeNote?: string;
}

/** RPT-05：坏账风险账单行 */
export interface BadDebtRow {
  billId: string;
  billNo: string;
  customerId: string;
  periodStart?: string | null;
  periodEnd?: string | null;
  agingDays: number;
  amount: number;
  /** 账单状态：0 待对账 / 1 已确认 / 4 争议中 */
  status: number;
  /** 已在争议中：前端不再提供"标记争议"按钮 */
  disputed: boolean;
}

export interface BadDebtResult {
  rows: BadDebtRow[];
  riskAmount: number;
  totalReceivable: number;
  /** 坏账率 = 风险金额 ÷ 总应收；总应收为 0 时为 null */
  riskRate: number | null;
  /** 风险门槛天数（默认 90，后端下发，前端不写死） */
  badDebtDays: number;
  endDate: string;
  collected: boolean;
  scopeNote?: string;
}

const ReceivableReportAPI = {
  /** RPT-04 账期回款（按客户聚合账龄四桶） */
  receivableAging(params?: { endDate?: string }) {
    return request<unknown, ReceivableAgingResult>({
      url: `${BASE_URL}/receivable-aging`,
      method: "get",
      params,
    });
  },

  /** RPT-05 坏账账龄（超门槛天数未核销） */
  badDebt(params?: { endDate?: string }) {
    return request<unknown, BadDebtResult>({
      url: `${BASE_URL}/bad-debt`,
      method: "get",
      params,
    });
  },
};

export default ReceivableReportAPI;
