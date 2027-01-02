import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/carrier";

/**
 * 承运商/外协运力池（DSP-2 第一期 / CAP-01）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-base）：
 * - POST /carrier            新增/修改承运商
 * - GET  /carrier/page       分页（code/name/status 过滤）
 * - GET  /carrier/{id}       详情（含挂靠车辆/司机）
 * - POST /carrier/{id}/status 状态流转（1合作中/0暂停/2黑名单）
 * - POST /carrier/truck      挂靠车辆新增/修改
 * - POST /carrier/driver     挂靠司机新增/修改
 * - GET  /carrier/capacity   运力池查询
 */

/** 承运商状态（后端 XfCarrier 常量口径，禁硬编码扩展） */
export enum CarrierStatus {
  /** 暂停 */
  SUSPENDED = 0,
  /** 合作中 */
  ACTIVE = 1,
  /** 黑名单 */
  BLACKLIST = 2,
}

export const CARRIER_STATUS_LABELS: Record<number, string> = {
  [CarrierStatus.SUSPENDED]: "暂停",
  [CarrierStatus.ACTIVE]: "合作中",
  [CarrierStatus.BLACKLIST]: "黑名单",
};

/** 结算方式（后端 XfCarrier 常量口径） */
export enum SettleType {
  /** 现结 */
  CASH = 1,
  /** 月结 */
  MONTHLY = 2,
  /** 趟结 */
  PER_TRIP = 3,
}

export const SETTLE_TYPE_LABELS: Record<number, string> = {
  [SettleType.CASH]: "现结",
  [SettleType.MONTHLY]: "月结",
  [SettleType.PER_TRIP]: "趟结",
};

/** 外协车辆/司机状态（0 禁用 / 1 正常 / 2 在途） */
export enum CarrierMemberStatus {
  /** 禁用 */
  DISABLED = 0,
  /** 正常 */
  NORMAL = 1,
  /** 在途 */
  IN_TRANSIT = 2,
}

export const CARRIER_MEMBER_STATUS_LABELS: Record<number, string> = {
  [CarrierMemberStatus.DISABLED]: "禁用",
  [CarrierMemberStatus.NORMAL]: "正常",
  [CarrierMemberStatus.IN_TRANSIT]: "在途",
};

/** 承运商记录（base XfCarrier 实体直出） */
export interface CarrierRecord {
  id: string;
  code: string;
  name: string;
  licenseNo?: string | null;
  licenseExpiry?: string | null;
  /** 合同编号（FEAT-007） */
  contractNo?: string | null;
  /** 合同到期日（FEAT-007，仅预警展示，不阻断接单） */
  contractExpiry?: string | null;
  contactName?: string | null;
  contactPhone?: string | null;
  settleType: number;
  status: number;
  remark?: string | null;
  createTime?: string;
}

export interface CarrierQuery {
  page: number;
  pageSize: number;
  code?: string;
  name?: string;
  status?: number;
}

/** 外协车辆记录 */
export interface CarrierTruckRecord {
  id: string;
  carrierId: string;
  licensePlate: string;
  truckTypeId?: number | string | null;
  allowableLoad?: number | null;
  allowableVolume?: number | null;
  status: number;
  createTime?: string;
}

/** 外协司机记录 */
export interface CarrierDriverRecord {
  id: string;
  carrierId: string;
  name: string;
  phone?: string | null;
  licenseNo?: string | null;
  status: number;
  createTime?: string;
}

/** 运力池条目（车辆字段 + carrierName） */
export interface CapacityItem {
  id: string;
  carrierId: string;
  carrierName?: string | null;
  licensePlate: string;
  truckTypeId?: number | string | null;
  allowableLoad?: number | null;
  allowableVolume?: number | null;
  status: number;
  /** 承运商许可证有效期（FEAT-007，base 已过滤过期，此处用于展示） */
  licenseExpiry?: string | null;
  /** 承运商合同到期日（FEAT-007） */
  contractExpiry?: string | null;
}

/** 承运商线路竞价（CAP-01 ④） */

/** 竞价报价状态（后端 XfCarrierBid 常量口径） */
export enum BidStatus {
  /** 停用 */
  DISABLED = 0,
  /** 启用 */
  ENABLED = 1,
}

export const BID_STATUS_LABELS: Record<number, string> = {
  [BidStatus.DISABLED]: "停用",
  [BidStatus.ENABLED]: "启用",
};

/** 竞价计价单位（后端 XfCarrierBid.PRICE_UNIT_* 口径） */
export enum BidPriceUnit {
  /** 元/趟 */
  TRIP = 1,
  /** 元/吨 */
  TON = 2,
  /** 元/方 */
  VOLUME = 3,
}

export const BID_PRICE_UNIT_LABELS: Record<number, string> = {
  [BidPriceUnit.TRIP]: "元/趟",
  [BidPriceUnit.TON]: "元/吨",
  [BidPriceUnit.VOLUME]: "元/方",
};

/** 承运商线路竞价报价 */
export interface CarrierBidRecord {
  id: string;
  lineId: string;
  lineName?: string | null;
  carrierId: string;
  carrierName?: string | null;
  /** 计价单位 1元/趟 2元/吨 3元/方（编辑时不可改） */
  priceUnit: number;
  /** 计价单位名称（后端返回，列表展示用） */
  priceUnitName?: string | null;
  /** 报价（按 priceUnit 计价） */
  price: number;
  /** 承诺时效（小时） */
  estimatedHours: number;
  validFrom?: string | null;
  validTo?: string | null;
  status: number;
  /** 是否中标 0否 1是（同线路同计价单位唯一） */
  awarded: number;
  awardTime?: string | null;
  remark?: string | null;
  createTime?: string;
}

/** 比价候选（后端已按 报价→时效→近一月准时率 排序，rank=1 为推荐） */
export interface CarrierBidCompareItem {
  rank: number;
  recommended: boolean;
  bidId: string;
  lineId: string;
  lineName?: string | null;
  carrierId: string;
  carrierName?: string | null;
  priceUnit?: number;
  priceUnitName?: string | null;
  price: number;
  estimatedHours: number;
  validFrom?: string | null;
  validTo?: string | null;
  awarded: number;
  licenseExpiry?: string | null;
  onTimeRate?: number | null;
  statMonth?: string | null;
}

/** 比价结果：当前有效中标摘要 */
export interface CarrierBidAwarded {
  bidId: string;
  carrierId: string;
  carrierName?: string | null;
  price: number;
  estimatedHours: number;
  validTo?: string | null;
}

/** 比价结果（按线路 + 计价单位） */
export interface CarrierBidCompareResult {
  lineId: string;
  lineName?: string | null;
  priceUnit: number;
  priceUnitName?: string | null;
  awarded: CarrierBidAwarded | null;
  candidates: CarrierBidCompareItem[];
}

export interface CarrierBidQuery {
  page: number;
  pageSize: number;
  lineId?: string;
  carrierId?: string;
  priceUnit?: number;
  status?: number;
}

/** 合同状态（后端 XfCarrierContract 常量口径） */
export enum ContractStatus {
  /** 已终止 */
  TERMINATED = 0,
  /** 履行中 */
  ACTIVE = 1,
}

export const CONTRACT_STATUS_LABELS: Record<number, string> = {
  [ContractStatus.TERMINATED]: "已终止",
  [ContractStatus.ACTIVE]: "履行中",
};

/** 承运商合同台账记录（base XfCarrierContract 实体直出） */
export interface CarrierContractRecord {
  id: string;
  carrierId: string;
  contractNo: string;
  contractName?: string | null;
  signDate?: string | null;
  startDate: string;
  endDate: string;
  amount?: number | string | null;
  status: number;
  terminateReason?: string | null;
  terminateTime?: string | null;
  remark?: string | null;
  createTime?: string;
}

const CarrierAPI = {
  /** 新增/修改承运商（id 空=新增） */
  save(data: Partial<CarrierRecord>) {
    return request<unknown, unknown>({ url: BASE_URL, method: "post", data });
  },

  /** 分页查询 */
  page(params: CarrierQuery) {
    return request<unknown, IPageResult<CarrierRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 详情（含挂靠车辆/司机） */
  detail(id: string) {
    return request<unknown, { carrier: CarrierRecord; trucks: CarrierTruckRecord[]; drivers: CarrierDriverRecord[] }>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  /** 查看证件号明文（敏感操作，需 base:carrier:reveal；独立权限+审计） */
  getDetailPlaintext(id: string) {
    return request<unknown, { carrier: CarrierRecord; trucks: CarrierTruckRecord[]; drivers: CarrierDriverRecord[] }>({
      url: `${BASE_URL}/${id}/plaintext`,
      method: "get",
    });
  },

  /** 状态流转（1合作中/0暂停/2黑名单） */
  changeStatus(id: string, status: CarrierStatus) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/status`,
      method: "post",
      params: { status },
    });
  },

  /** 挂靠车辆新增/修改（id 空=新增） */
  saveTruck(data: Partial<CarrierTruckRecord>) {
    return request<unknown, unknown>({ url: `${BASE_URL}/truck`, method: "post", data });
  },

  /** 挂靠司机新增/修改（id 空=新增） */
  saveDriver(data: Partial<CarrierDriverRecord>) {
    return request<unknown, unknown>({ url: `${BASE_URL}/driver`, method: "post", data });
  },

  /** 运力池查询 */
  capacity(params: { keyword?: string; truckTypeId?: number | string; minLoad?: number }) {
    return request<unknown, CapacityItem[]>({
      url: `${BASE_URL}/capacity`,
      method: "get",
      params,
    });
  },

  /** 线路竞价-分页查询（lineId/carrierId/priceUnit/status 过滤） */
  bidPage(params: CarrierBidQuery) {
    return request<unknown, IPageResult<CarrierBidRecord>>({
      url: `${BASE_URL}/bid/page`,
      method: "get",
      params,
    });
  },

  /** 线路竞价-新增/修改报价（id 空=新增） */
  saveBid(data: Partial<CarrierBidRecord>) {
    return request<unknown, unknown>({ url: `${BASE_URL}/bid`, method: "post", data });
  },

  /** 线路竞价-启用/停用 */
  changeBidStatus(id: string, status: BidStatus) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/bid/${id}/status`,
      method: "post",
      params: { status },
    });
  },

  /** 线路竞价-择优比价（按线路 + 计价单位；maxHours 可选：时效上限） */
  compareBids(params: { lineId: string; priceUnit?: number; maxHours?: number }) {
    return request<unknown, CarrierBidCompareResult>({
      url: `${BASE_URL}/bid/compare`,
      method: "get",
      params,
    });
  },

  /** 线路竞价-中标（同线路同计价单位唯一，原中标自动取消） */
  awardBid(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/bid/${id}/award`, method: "post" });
  },

  /** 合同台账-某承运商合同列表 */
  contractList(carrierId: string) {
    return request<unknown, CarrierContractRecord[]>({
      url: `${BASE_URL}/contract/list`,
      method: "get",
      params: { carrierId },
    });
  },

  /** 合同台账-新增/修改合同（id 空=新增） */
  saveContract(data: Partial<CarrierContractRecord>) {
    return request<unknown, unknown>({ url: `${BASE_URL}/contract`, method: "post", data });
  },

  /** 合同台账-终止合同（原因必填，不可逆） */
  terminateContract(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/contract/${id}/terminate`,
      method: "post",
      params: { reason },
    });
  },
};

export default CarrierAPI;
