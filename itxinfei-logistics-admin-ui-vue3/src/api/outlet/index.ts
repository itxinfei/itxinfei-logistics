import request from "@/utils/request";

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
};

export default OutletAPI;
