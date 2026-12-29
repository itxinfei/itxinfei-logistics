import request from "@/utils/request";

/**
 * 驾车路线统一 RouteAPI（《88》§3.3.1 / §SPEC-4.2；M1.6 浏览器零直调百度驾车）
 *
 * 经网关 /api/geo 访问 itxinfei-logistics-web-manager 的 GeoController：
 * - GET  /api/geo/route              单条路线（L1 Caffeine → L2 Redis → L3 百度 → 直线降级）
 * - POST /api/geo/driving-route/batch 批量路线（上限 10 对，逐条降级）
 *
 * 与 src/api/route-plan（人工排线业务 API）不是同一能力，勿混用。
 */
const GEO_URL = "/api/geo";

/** 驾车路线出参（兼容《100》distance/duration 与《88》新增字段） */
export interface DrivingRoute {
  distance?: number;
  distanceMeters?: number;
  duration?: number;
  durationSeconds?: number;
  /** 百度 BD09 polyline 字符串 "lng,lat;lng,lat;..." */
  polyline?: string;
  /** 百度 BD09 折线点数组 [[lng,lat], ...] */
  polylinePoints?: number[][];
  /** true=限流/熔断/百度不可达时的直线近似，前端须虚线 + tooltip 提示 */
  isFallback?: boolean;
}

export interface RoutePair {
  origin: string;
  destination: string;
  waypoints?: string;
}

export interface BatchRouteItem {
  origin?: string;
  destination?: string;
  route?: DrivingRoute | null;
  fallback?: boolean;
  error?: string;
}

export interface DrivingRouteParams {
  origin: string;
  destination: string;
  waypoints?: string;
  strategy?: string;
  /** 3=公开 0.001°（默认），4=M7 轨迹段间 0.0001° */
  precision?: number;
}

const GeoAPI = {
  /** 单条驾车路线 */
  drivingRoute(params: DrivingRouteParams) {
    return request<unknown, DrivingRoute>({
      url: `${GEO_URL}/route`,
      method: "get",
      params,
    });
  },

  /** 批量驾车路线（上限 10 对，逐条降级） */
  drivingRouteBatch(pairs: RoutePair[], precision = 3) {
    return request<unknown, BatchRouteItem[]>({
      url: `${GEO_URL}/driving-route/batch`,
      method: "post",
      data: pairs,
      params: { precision },
    });
  },
};

export default GeoAPI;
