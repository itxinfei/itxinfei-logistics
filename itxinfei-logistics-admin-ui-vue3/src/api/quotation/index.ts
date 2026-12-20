import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";
// 计价方式口径与价格协议共用同一套常量（禁第二处定义）
import { PRICE_TYPE_LABELS, PriceType } from "@/api/price-agreement";

const BASE_URL = "/api/manager/quotation";

/**
 * 报价单（FEAT-003 报价单与协议价管理）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - POST /quotation               新增/修改（body 含 items 明细）
 * - GET  /quotation/{id}          详情（含明细）
 * - GET  /quotation/page          分页（memberId/status/keyword 过滤）
 * - POST /quotation/{id}/convert  转协议价（写入 oms_price_agreement，回写 agreementId）
 * - POST /quotation/{id}/void     作废
 *
 * 口径：报价单不参与计费；「过期自动失效」由协议的 effective_to + 下单业务日期判定实现。
 */

/** 报价单状态（后端 Quotation 常量口径，禁硬编码扩展） */
export enum QuotationStatus {
  /** 草稿 */
  DRAFT = 1,
  /** 已转协议（不可再转、价格条款不可改） */
  CONVERTED = 2,
  /** 已作废 */
  VOID = 3,
}

export const QUOTATION_STATUS_LABELS: Record<number, string> = {
  [QuotationStatus.DRAFT]: "草稿",
  [QuotationStatus.CONVERTED]: "已转协议",
  [QuotationStatus.VOID]: "已作废",
};

/** 费用项类型（后端 QuotationItem 常量口径） */
export enum FeeType {
  /** 基础运费 */
  FREIGHT = 1,
  /** 保价费 */
  INSURANCE = 2,
  /** 上楼搬运 */
  HANDLING = 3,
  /** 其他 */
  OTHER = 4,
}

export const FEE_TYPE_LABELS: Record<number, string> = {
  [FeeType.FREIGHT]: "基础运费",
  [FeeType.INSURANCE]: "保价费",
  [FeeType.HANDLING]: "上楼搬运",
  [FeeType.OTHER]: "其他费用",
};

export { PRICE_TYPE_LABELS, PriceType };

/** 报价明细行 */
export interface QuotationItemInput {
  id?: string;
  itemName: string;
  feeType: number;
  amount: number | null;
  remark?: string;
  sortNo?: number;
}

/** 报价单记录（oms Quotation 实体直出） */
export interface QuotationRecord {
  id: string;
  quotationNo: string;
  memberId: string;
  memberName?: string | null;
  lineId?: number | null;
  goodsTypeId?: number | null;
  priceType: number;
  weightMin?: number | null;
  weightMax?: number | null;
  price: number;
  discount: number;
  effectiveFrom: string;
  effectiveTo?: string | null;
  totalAmount?: number | null;
  status: number;
  agreementId?: number | null;
  remark?: string;
  createTime?: string;
  items?: QuotationItemInput[];
}

export interface QuotationQuery {
  page: number;
  pageSize: number;
  memberId?: string;
  status?: number;
  keyword?: string;
}

const QuotationAPI = {
  /** 新增/修改（id 空=新增；明细以 items 全量提交，后端整体替换） */
  save(data: Partial<QuotationRecord>) {
    return request<unknown, unknown>({ url: BASE_URL, method: "post", data });
  },

  /** 详情（含明细） */
  detail(id: string) {
    return request<unknown, QuotationRecord>({ url: `${BASE_URL}/${id}`, method: "get" });
  },

  /** 分页查询 */
  page(params: QuotationQuery) {
    return request<unknown, IPageResult<QuotationRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 转协议价；返回新协议ID */
  convert(id: string) {
    return request<unknown, string>({ url: `${BASE_URL}/${id}/convert`, method: "post" });
  },

  /** 作废 */
  void(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/${id}/void`, method: "post" });
  },
};

export default QuotationAPI;
