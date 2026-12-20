import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/rate-card";

/**
 * 费率卡（FEAT-004 平台级标准费率）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - GET  /rate-card/page         分页（keyword/status/receiverCityId 过滤，不含明细）
 * - GET  /rate-card/{id}         详情（卡头 + 明细）
 * - POST /rate-card              新增/修改（卡头 + 明细整体覆盖）
 * - POST /rate-card/{id}/publish 发布（发布前完整校验）
 * - POST /rate-card/{id}/disable 停用（不再参与计费）
 * - POST /rate-card/{id}/enable  启用（回到已发布态）
 *
 * 计价优先级：客户协议价 > 费率卡 > Drools 默认规则。
 */

/** 费率卡状态（后端 RateCard 常量口径，禁硬编码扩展） */
export enum RateCardStatus {
  /** 草稿：可反复保存，不参与计费 */
  DRAFT = 1,
  /** 已发布：参与计费 */
  PUBLISHED = 2,
  /** 已停用：不参与计费，可再启用 */
  DISABLED = 3,
}

export const RATE_CARD_STATUS_LABELS: Record<number, string> = {
  [RateCardStatus.DRAFT]: "草稿",
  [RateCardStatus.PUBLISHED]: "已发布",
  [RateCardStatus.DISABLED]: "已停用",
};

/** 明细类型（后端 RateCardItem 常量口径） */
export enum RateCardItemType {
  /** 基础运费（重量段） */
  BASE = 1,
  /** 附加费 */
  FEE = 2,
}

export const ITEM_TYPE_LABELS: Record<number, string> = {
  [RateCardItemType.BASE]: "基础运费",
  [RateCardItemType.FEE]: "附加费",
};

/** 计价方式（后端 RateCardItem 常量口径） */
export enum RateCardPriceType {
  /** 按票 */
  PER_WAYBILL = 1,
  /** 按吨 */
  PER_TON = 2,
}

export const RATE_CARD_PRICE_TYPE_LABELS: Record<number, string> = {
  [RateCardPriceType.PER_WAYBILL]: "按票",
  [RateCardPriceType.PER_TON]: "按吨",
};

/** 费率卡卡头（oms RateCard 实体直出） */
export interface RateCardRecord {
  id: string;
  cardNo: string;
  cardName: string;
  receiverCityId?: string | null;
  receiverCountyId?: string | null;
  effectiveFrom: string;
  effectiveTo?: string | null;
  status: number;
  remark?: string;
  createTime?: string;
  updateTime?: string;
}

/** 费率卡明细（oms RateCardItem 实体直出；基础运费与附加费字段按 itemType 取用） */
export interface RateCardItemRecord {
  id?: string;
  cardId?: string;
  /** 前端本地行标识（编辑弹窗增删行用；不提交后端） */
  key?: string;
  itemType: number;
  seq?: number;
  weightMin?: number | null;
  weightMax?: number | null;
  priceType?: number | null;
  price?: number | null;
  discount?: number | null;
  feeCode?: string | null;
  calcType?: number | null;
  fixedAmount?: number | null;
  ratio?: number | null;
  remark?: string;
}

/** 详情响应：卡头 + 明细 */
export interface RateCardDetail {
  card: RateCardRecord;
  items: RateCardItemRecord[];
}

export interface RateCardQuery {
  page: number;
  pageSize: number;
  keyword?: string;
  status?: number;
  receiverCityId?: string;
}

/** 保存请求体：卡头 + 明细整体提交 */
export interface RateCardSavePayload {
  card: Partial<RateCardRecord>;
  items: RateCardItemRecord[];
}

const RateCardAPI = {
  /** 分页查询（不含明细） */
  page(params: RateCardQuery) {
    return request<unknown, IPageResult<RateCardRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 详情（卡头 + 明细） */
  detail(id: string) {
    return request<unknown, RateCardDetail>({ url: `${BASE_URL}/${id}`, method: "get" });
  },

  /** 新增/修改（id 空=新增；明细整体覆盖） */
  save(data: RateCardSavePayload) {
    return request<unknown, unknown>({ url: BASE_URL, method: "post", data });
  },

  /** 发布（发布前完整校验，失败返回 400 提示） */
  publish(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/${id}/publish`, method: "post" });
  },

  /** 停用 */
  disable(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/${id}/disable`, method: "post" });
  },

  /** 启用（回到已发布态，需通过发布校验） */
  enable(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/${id}/enable`, method: "post" });
  },
};

export default RateCardAPI;
