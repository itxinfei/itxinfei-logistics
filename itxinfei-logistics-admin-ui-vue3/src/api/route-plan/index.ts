import request from "@/utils/request";

/**
 * 人工排线 / 波次（FEAT-006）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 RoutePlanController
 * （薄转发至 dispatch 的 /routePlan）：
 * - POST /route-plan/generate  生成排线（顺序 + 预计里程）
 * - GET  /route-plan/page     排线分页（status / lineId 过滤）
 * - GET  /route-plan/{id}     排线详情（含按 seq 升序的执行顺序）
 * - PUT  /route-plan/{id}/cancel  取消排线（仅草稿态）
 */
const BASE_URL = "/api/manager/route-plan";

/** 排线状态：1=草稿 2=已指派 3=已取消 */
export type RoutePlanStatus = 1 | 2 | 3;

/** 排线主单（disp_route_plan） */
export interface RoutePlanRow {
  id: string;
  planNo?: string;
  lineId?: string;
  startOrgId?: string;
  endOrgId?: string;
  status?: RoutePlanStatus;
  orderCount?: number;
  /** 预计里程 km（取线路距离，可能为 null） */
  totalDistance?: number;
  assignTruckId?: string;
  assignTime?: string;
  remark?: string;
  createTime?: string;
  updateTime?: string;
}

/** 排线明细（disp_route_plan_order），seq 即执行顺序 */
export interface RoutePlanOrderRow {
  id: string;
  planId?: string;
  seq?: number;
  orderId?: string;
  orderNo?: string;
  receiverName?: string;
  receiverAddress?: string;
}

/** 排线详情 */
export interface RoutePlanDetail {
  plan?: RoutePlanRow;
  orders?: RoutePlanOrderRow[];
}

/** 生排线入参 */
export interface RoutePlanGenerateParams {
  /** 待调度订单 id 列表 */
  orderIds: string[];
  /** 指定线路 id（可选；不传按首单当前机构自动匹配启用线路） */
  lineId?: string;
  remark?: string;
}

/** 分页结果（MyBatis-Plus Page） */
export interface RoutePlanPage {
  records: RoutePlanRow[];
  total: number;
  current?: number;
  size?: number;
  pages?: number;
}

const RoutePlanAPI = {
  /** 生成排线 */
  generate(data: RoutePlanGenerateParams) {
    return request<unknown, RoutePlanDetail>({
      url: `${BASE_URL}/generate`,
      method: "post",
      data,
    });
  },

  /** 排线分页 */
  page(params: { page: number; pageSize: number; status?: number; lineId?: string }) {
    return request<unknown, RoutePlanPage>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 排线详情 */
  detail(id: string) {
    return request<unknown, RoutePlanDetail>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  /** 取消排线（仅草稿态） */
  cancel(id: string, reason?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/cancel`,
      method: "put",
      params: { reason },
    });
  },
};

export default RoutePlanAPI;
