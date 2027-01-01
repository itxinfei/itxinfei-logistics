import request from "@/utils/request";
import type { PageResponse } from "@/api/common";

/**
 * 业务范围（BASE-04）：机构/快递员的服务围栏（区域 + 多边形点串）。
 * 后端契约（web-manager）：
 * - 机构：GET /agency/{id}/scope、POST /agency/scope（全量覆盖，保存前清空旧数据）
 * - 快递员：GET /business-hall/courier/scope/{id}、POST /business-hall/courier/scope
 */

/** 围栏区域行：mutiPoints 为多边形环集合，每环是一组 {lng,lat} */
export interface ScopeArea {
  id: string;
  name?: string;
  lng?: string;
  lat?: string;
  mutiPoints?: Array<Array<Record<string, unknown>>>;
}

export interface AgencyScope {
  agency: { id: string; name?: string };
  areas: ScopeArea[];
}

export interface CourierScope {
  courier: { userId: string; name?: string };
  areas: ScopeArea[];
}

/** 快递员分页项（选择快递员用） */
export interface CourierUserRow {
  userId: string;
  name?: string;
  mobile?: string;
  agencyName?: string;
}

/**
 * 视野内围栏查询入参（bbox 粗筛）。
 * 四个参数全不传＝查全部（后端口径），用于首屏全量渲染。
 */
export interface ScopeBoundsParams {
  minLng?: number;
  minLat?: number;
  maxLng?: number;
  maxLat?: number;
}

/**
 * 视野内围栏行（bounds 接口直出，字段与后端 AgencyScopeDto/CourierScopeDto 对齐）。
 * 注意：后端当前不回传围栏名称，name 由前端按 areaId 查行政区划补齐。
 */
export interface ScopeFenceRow {
  id: string;
  /** 机构 id（机构围栏） */
  agencyId?: string;
  /** 快递员 id（快递员围栏） */
  userId?: string;
  /** 行政区域 id（关联 dict_area，可解析出围栏名） */
  areaId?: string;
  /** 多边形环集合，每环是一组 {lng,lat}（坐标口径 WGS84，与档案一致） */
  mutiPoints?: Array<Array<Record<string, unknown>>>;
}

const AGENCY_SCOPE_BASE_URL = "/api/manager/agency";
const COURIER_SCOPE_BASE_URL = "/api/manager/business-hall/courier";

const ScopeAPI = {
  /** 机构业务范围查询 */
  getAgencyScope(id: string) {
    return request<unknown, AgencyScope>({
      url: `${AGENCY_SCOPE_BASE_URL}/${id}/scope`,
      method: "get",
    });
  },
  /** 机构业务范围保存（全量覆盖；areas 为空即清空该机构全部范围） */
  saveAgencyScope(data: AgencyScope) {
    return request<unknown, unknown>({
      url: `${AGENCY_SCOPE_BASE_URL}/scope`,
      method: "post",
      data,
    });
  },
  /** 快递员业务范围查询 */
  getCourierScope(id: string) {
    return request<unknown, CourierScope>({
      url: `${COURIER_SCOPE_BASE_URL}/scope/${id}`,
      method: "get",
    });
  },
  /** 快递员业务范围保存（全量覆盖） */
  saveCourierScope(data: CourierScope) {
    return request<unknown, unknown>({
      url: `${COURIER_SCOPE_BASE_URL}/scope`,
      method: "post",
      data,
    });
  },
  /** 快递员分页（按姓名/手机号搜索） */
  courierPage(params: { page: number; pageSize: number; name?: string; mobile?: string }) {
    return request<unknown, PageResponse<CourierUserRow>>({
      url: `${COURIER_SCOPE_BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /**
   * 视野内机构围栏（电子围栏可视化）。
   * 后端权限沿用 sys:org:update（BFF 收敛，未新增独立权限码）；bbox 全空＝全部。
   */
  agencyScopeBounds(params: ScopeBoundsParams = {}) {
    return request<unknown, ScopeFenceRow[]>({
      url: `${AGENCY_SCOPE_BASE_URL}/scope/bounds`,
      method: "get",
      params,
    });
  },
  /**
   * 视野内快递员围栏（口径同上）。
   * 后端权限沿用 courier:update；bbox 全空＝全部。
   */
  courierScopeBounds(params: ScopeBoundsParams = {}) {
    return request<unknown, ScopeFenceRow[]>({
      url: `${COURIER_SCOPE_BASE_URL}/scope/bounds`,
      method: "get",
      params,
    });
  },
};

export default ScopeAPI;
