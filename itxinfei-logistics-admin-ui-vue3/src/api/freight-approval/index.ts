import request from "@/utils/request";

const BASE_URL = "/api/manager/freight-approval";

/**
 * 运费审批（POD-08 FR-104，《79》卡 H-4）—— 申请 → 审批 → 留痕，留痕可导出。
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - GET  /freight-approval/bill/{billId}          留痕 + hasPending
 * - POST /freight-approval/bill/{billId}/apply    提交申请
 * - PUT  /freight-approval/{id}/audit             审批（pass=true 通过 / false 驳回）
 * - PUT  /freight-approval/{id}/withdraw          撤回自己的申请
 * - GET  /freight-approval/export                 留痕导出行数据
 *
 * 🔴 D-27：审批通过 ≠ 打款。通过只代表内部同意付款并留痕，不触发任何支付动作。
 */

/** 审批单状态（后端 FreightApproval 常量口径，禁硬编码扩展） */
export enum FreightApprovalStatus {
  /** 待审批 */
  SUBMITTED = 0,
  /** 已通过（终态，通过仅内部记账） */
  APPROVED = 1,
  /** 已驳回（终态） */
  REJECTED = 2,
  /** 已撤回（终态） */
  WITHDRAWN = 3,
}

export const FREIGHT_APPROVAL_STATUS_LABELS: Record<number, string> = {
  [FreightApprovalStatus.SUBMITTED]: "待审批",
  [FreightApprovalStatus.APPROVED]: "已通过",
  [FreightApprovalStatus.REJECTED]: "已驳回",
  [FreightApprovalStatus.WITHDRAWN]: "已撤回",
};

/** 驳回理由枚举（后端 FreightApprovalRejectReason，白名单，禁自由文本） */
export const REJECT_REASON_LABELS: Record<string, string> = {
  AMOUNT_ERROR: "金额有误",
  PRICE_DIFF: "价格口径不符",
  DOC_MISSING: "单据缺失",
  DISPUTED: "客户争议未解",
  OTHER: "其他",
};

/** 审批单（后端 FreightApproval 实体直出，节选页面所需字段） */
export interface FreightApprovalRecord {
  id: string;
  billId: string;
  billNo: string;
  customerId: string;
  applyAmount: number;
  status: number;
  applyNote?: string;
  applyBy?: string;
  applyTime?: string;
  auditBy?: string;
  auditTime?: string;
  auditNote?: string;
  rejectReason?: string;
  createTime?: string;
}

export interface FreightApprovalListResult {
  rows: FreightApprovalRecord[];
  /** 该账单当前是否有待审批单（前端据此切换"申请/撤回"） */
  hasPending: boolean;
}

export interface FreightApprovalExportResult {
  rows: FreightApprovalRecord[];
  limit: number;
}

export default {
  /** 某账单的审批留痕（含 hasPending） */
  listByBill(billId: string) {
    return request<unknown, FreightApprovalListResult>({
      url: `${BASE_URL}/bill/${billId}`,
      method: "get",
    });
  },

  /** 提交付款审批申请（同一账单仅允许一张待审批单） */
  apply(billId: string, note?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/bill/${billId}/apply`,
      method: "post",
      params: { note },
    });
  },

  /** 审批：pass=true 通过；false 驳回（驳回落枚举理由） */
  audit(id: string, pass: boolean, rejectReason?: string, note?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/audit`,
      method: "put",
      params: { pass, rejectReason, note },
    });
  },

  /** 撤回自己的待审批申请 */
  withdraw(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/withdraw`,
      method: "put",
    });
  },

  /** 留痕导出（行数据，CSV 前端组装） */
  exportRows(billId?: string, limit = 1000) {
    return request<unknown, FreightApprovalExportResult>({
      url: `${BASE_URL}/export`,
      method: "get",
      params: { billId, limit },
    });
  },
};
