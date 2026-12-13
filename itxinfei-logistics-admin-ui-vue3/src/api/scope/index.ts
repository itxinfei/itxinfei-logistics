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
};

export default ScopeAPI;
