import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/invoice";

/**
 * 电子发票（开票）—— P0-6c / FIN-1.2
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - GET  /invoice/page          分页（customerId/status 过滤）
 * - POST /invoice/apply         申请开票（按账单，金额与客户取自账单）
 * - POST /invoice/{id}/submit   提交申请（1待申请→2已申请）
 * - POST /invoice/{id}/issue    开具（测试环境自编发票号 TEST-+ts）
 * - POST /invoice/{id}/red      红冲（出一张红字发票，金额=-原票；原因必填）
 * - POST /invoice/{id}/mail     邮寄（3→4）
 * - POST /invoice/{id}/void     作废（→5，原因必填）
 *
 * 权限码：finance:invoice:apply|submit|issue|red|mail|void|page（具体码禁通配）
 */

/** 发票状态（后端 Invoice 常量口径，禁硬编码扩展） */
export enum InvoiceStatus {
  /** 待申请 */
  APPLIED = 1,
  /** 已申请 */
  REQUESTED = 2,
  /** 已开具 */
  ISSUED = 3,
  /** 已邮寄 */
  MAILED = 4,
  /** 已作废 */
  VOIDED = 5,
  /** 已红冲（蓝票被红字发票冲销，金额列不变） */
  RED = 6,
}

export const INVOICE_STATUS_LABELS: Record<number, string> = {
  [InvoiceStatus.APPLIED]: "待申请",
  [InvoiceStatus.REQUESTED]: "已申请",
  [InvoiceStatus.ISSUED]: "已开具",
  [InvoiceStatus.MAILED]: "已邮寄",
  [InvoiceStatus.VOIDED]: "已作废",
  [InvoiceStatus.RED]: "已红冲",
};

/** 发票性质（后端 Invoice 常量口径） */
export enum InvoiceKind {
  /** 蓝字发票（正常开具） */
  BLUE = 1,
  /** 红字发票（红冲，金额为负） */
  RED = 2,
}

export const INVOICE_KIND_LABELS: Record<number, string> = {
  [InvoiceKind.BLUE]: "蓝票",
  [InvoiceKind.RED]: "红票",
};

/** 票种（后端 Invoice 常量口径） */
export enum InvoiceType {
  /** 增值税普票（缺省） */
  GENERAL = 1,
  /** 增值税专票 */
  SPECIAL = 2,
}

export const INVOICE_TYPE_LABELS: Record<number, string> = {
  [InvoiceType.GENERAL]: "增值税普票",
  [InvoiceType.SPECIAL]: "增值税专票",
};

/** 发票记录（oms Invoice 实体直出） */
export interface InvoiceRecord {
  id: string;
  /** 发票号（issue 自编 TEST-+ts；未开具为空） */
  invoiceNo?: string;
  /** 关联账单 id（oms_freight_bill.id） */
  billId: number | string;
  /** 客户id（对齐 settle_object_id，散客=GUEST） */
  customerId: string;
  /** 客户名（BFF 经会员接口回填的昵称；GUEST 或回填失败时缺省） */
  customerName?: string;
  /** 开票金额（=账单应收总额） */
  amount: number;
  /** 票种：1普票 2专票 */
  type: InvoiceType;
  /** 状态：1待申请 2已申请 3已开具 4已邮寄 5已作废 */
  status: InvoiceStatus;
  /** 客户税号 */
  taxNo?: string;
  /** 邮寄地址 */
  mailAddress?: string;
  /** 开具时间 */
  invoiceTime?: string;
  /** 作废原因（status=5 必填） */
  voidReason?: string;
  /** 发票性质：1蓝字 2红字（红冲票，金额为负） */
  invoiceKind?: InvoiceKind;
  /** 红字发票关联的原蓝票 id */
  originalInvoiceId?: number | string;
  /** 红冲原因（invoiceKind=2 必填） */
  redReason?: string;
  remark?: string;
  createTime?: string;
}

export interface InvoiceQuery {
  page: number;
  pageSize: number;
  customerId?: string;
  status?: number;
}

const InvoiceAPI = {
  /** 分页查询 */
  page(params: InvoiceQuery) {
    return request<unknown, IPageResult<InvoiceRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 申请开票（按账单；同账单已有未作废发票由后端幂等拒绝 400） */
  apply(params: { billId: number | string; type?: InvoiceType; taxNo?: string; mailAddress?: string }) {
    return request<unknown, InvoiceRecord>({
      url: `${BASE_URL}/apply`,
      method: "post",
      params,
    });
  },

  /** 提交申请（1待申请→2已申请） */
  submit(id: string) {
    return request<unknown, InvoiceRecord>({
      url: `${BASE_URL}/${id}/submit`,
      method: "post",
    });
  },

  /** 开具（测试环境自编发票号） */
  issue(id: string) {
    return request<unknown, InvoiceRecord>({
      url: `${BASE_URL}/${id}/issue`,
      method: "post",
    });
  },

  /** 红冲（出一张红字发票，金额=-原票；一蓝一红，后端幂等拒绝重复红冲） */
  red(id: string, reason: string) {
    return request<unknown, InvoiceRecord>({
      url: `${BASE_URL}/${id}/red`,
      method: "post",
      params: { reason },
    });
  },

  /** 邮寄（3→4） */
  mail(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/mail`,
      method: "post",
    });
  },

  /** 作废（→5，原因必填） */
  void(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/void`,
      method: "post",
      params: { reason },
    });
  },
};

export default InvoiceAPI;
