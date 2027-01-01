import request from "@/utils/request";
import type { PageResponse } from "@/api/common";

const OUTLET_BASE_URL = "/api/auth/outlet";
// summary 经聚合层收口在 web-manager（网关 /api/manager 前缀 → 薄转发 aggregation OutletAggregator），
// auth 本身无 /outlet/summary，勿用 OUTLET_BASE_URL 拼（原误指 /api/auth/outlet/summary 会 404）
const MANAGER_OUTLET_BASE_URL = "/api/manager/outlet";

/** 三级网点库存汇总节点（K1《107》§SPEC-4.1，内部端点 /internal/outlet/summary 经聚合层透出） */
export interface OutletSummaryNode {
  id: number;
  name: string;
  /** 行政层级 1县 2镇 3村；服务端按「最近网点祖先」权威派生（OrgService#resolveLevelByParent），自提点恒 3、非网点为 null */
  level?: number;
  orgType?: number;
  countyId?: number;
  capacity?: number;
  currentStock?: number;
  /** 使用率百分比（向下取整） */
  usagePercent?: number;
  /** 是否爆仓（usagePercent >= alertThreshold） */
  alerted?: boolean;
  children?: OutletSummaryNode[];
}

/** 网点容量与预警状态（《107》§SPEC-4.2 GET /{id}/capacity） */
export interface OutletCapacity {
  id: number;
  name: string;
  capacity?: number;
  currentStock?: number;
  alertThreshold?: number;
  usagePercent?: number;
  alerted?: boolean;
}

/** 爆仓预警条目（GET /alert） */
export interface OutletAlertItem {
  id: number;
  name: string;
  capacity?: number;
  currentStock?: number;
  alertThreshold?: number;
  usagePercent?: number;
}

/** 搬家请求体：目标上级机构ID；null/0 表示挂到根 */
export interface OutletRelocateForm {
  parentId?: number | null;
}

/** 自提核销统计（A-6 /《108》§3.4，GET /api/manager/outlet/{orgId}/stats） */
export interface OutletStats {
  orgId?: string;
  startTime?: string;
  endTime?: string;
  /** 到件数 */
  arrivedCount?: number;
  /** 已核销数 */
  verifiedCount?: number;
  /** 核销率（0~1，分母为 0 时为 0） */
  verifyRate?: number;
  /** 网点代取核销数（pickup_verify_method='PROXY'） */
  proxyVerifiedCount?: number;
  /** 代取占比（0~1） */
  proxyRatio?: number;
  /** 平均取件时长（分钟，到件→核销） */
  avgPickupMinutes?: number;
  /** 超 7 天未取件数 */
  overdue7dCount?: number;
  /** 超期占比（0~1） */
  overdue7dRatio?: number;
}

/** 自提到货明细行（A-6 /《108》§3.4，oms 内部端点透出） */
export interface OutletArrivalRow {
  orderId: string;
  orderNo?: string;
  status?: number;
  receiverName?: string;
  receiverPhone?: string;
  pickupCode?: string;
  pickupOrgId?: string;
  pickupArriveTime?: string;
  pickupNoticeStatus?: number;
  outletException?: number;
  pickupVerifyTime?: string;
  pickupVerifyMethod?: string;
}

/** 自取核销失败锁定状态（《108》Q-V25 人工解封入口，oms `PickupVerifyAttemptGuard` 口径） */
export interface PickupLockState {
  orderId?: string;
  orderNo?: string;
  /** 是否锁定中 */
  locked?: boolean;
  /** 当前失败计数（订单与会员两维度取最大） */
  failCount?: number;
  /** 剩余可试次数（已锁定为 0） */
  remainingAttempts?: number;
  /** 锁定剩余分钟 */
  remainMinutes?: number;
  /** 本次操作前是否已锁定（解锁接口返回，用于提示「本来就没锁」） */
  lockedBefore?: boolean;
  /** 锁定保护是否启用（服务端阈值 <=0 时关闭） */
  protectionEnabled?: boolean;
  /** Redis 不可用按降级口径放行，状态不可信 */
  degraded?: boolean;
}

const OutletAPI = {
  /** 三级网点库存汇总树（大屏/看板用，权限 sys:outlet:list；节点取该机构自身登记容量/库存，父不累加子孙） */
  summary() {
    return request<unknown, OutletSummaryNode[]>({ url: `${MANAGER_OUTLET_BASE_URL}/summary`, method: "get" });
  },
  /** 某网点直属下级 */
  children(id: number) {
    return request<unknown, unknown[]>({ url: `${OUTLET_BASE_URL}/${id}/children`, method: "get" });
  },
  /** 网点容量与预警状态 */
  capacity(id: number) {
    return request<unknown, OutletCapacity>({ url: `${OUTLET_BASE_URL}/${id}/capacity`, method: "get" });
  },
  /** 某县完整网点树（countyId = dict_area.id） */
  countyTree(countyId: number) {
    return request<unknown, unknown[]>({ url: `${OUTLET_BASE_URL}/county/${countyId}/tree`, method: "get" });
  },
  /** 爆仓预警列表 */
  alert() {
    return request<unknown, OutletAlertItem[]>({ url: `${OUTLET_BASE_URL}/alert`, method: "get" });
  },
  /** 附近网点（半径 km，缺省 5，最多 20 条；无经纬度不参与） */
  nearby(params: { latitude: number; longitude: number; radiusKm?: number }) {
    return request<unknown, unknown[]>({ url: `${OUTLET_BASE_URL}/nearby`, method: "get", params });
  },
  /** 调整上级组织（搬家，《107》§SPEC-4.2，需 sys:outlet:relocate 权限） */
  relocate(id: number, data: OutletRelocateForm) {
    return request<unknown, void>({ url: `${OUTLET_BASE_URL}/${id}/relocate`, method: "post", data });
  },
  /** 自提核销统计（A-6 /《108》§3.4；start/end 为 yyyy-MM-dd，缺省按当天） */
  stats(orgId: number | string, params?: { start?: string; end?: string }) {
    return request<unknown, OutletStats>({
      url: `${MANAGER_OUTLET_BASE_URL}/${orgId}/stats`,
      method: "get",
      params,
    });
  },
  /** 自提到货明细分页（A-6 /《108》§3.4，只读；statusList 不传=全部状态） */
  arrivals(orgId: number | string, params?: { statusList?: number[]; page?: number; pageSize?: number }) {
    return request<unknown, PageResponse<OutletArrivalRow>>({
      url: `${MANAGER_OUTLET_BASE_URL}/${orgId}/arrivals`,
      method: "get",
      params,
    });
  },
  /** 查询某自提件当前取件码失败锁定状态（Q-V25，只读；oms 校验订单归属该网点） */
  pickupLock(orgId: number | string, orderId: string) {
    return request<unknown, PickupLockState>({
      url: `${MANAGER_OUTLET_BASE_URL}/${orgId}/arrivals/${orderId}/pickup-lock`,
      method: "get",
    });
  },
  /** 人工解除取件锁定（Q-V25，清订单 + 会员两个维度计数；需 sys:outlet:unlock-pickup） */
  unlockPickup(orgId: number | string, orderId: string) {
    return request<unknown, PickupLockState>({
      url: `${MANAGER_OUTLET_BASE_URL}/${orgId}/arrivals/${orderId}/pickup-unlock`,
      method: "post",
    });
  },
};

export default OutletAPI;
