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
};

export default CarrierAPI;
