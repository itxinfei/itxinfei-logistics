import request from "@/utils/request";

/**
 * 热力图聚合（《92》§SPEC-4.1，卡 A-4 / M6）
 *
 * 聚合层（itxinfei-logistics-aggregation 的 DensityController）无网关路由，
 * 对外统一经 BFF web-manager 的 ManagerDensityController 收口：
 * - GET /api/manager/density/heatmap   网格热力点（权限码 heatmap:view）
 *
 * 与卡面原写的 /api/density/** 不同段，路径以本文件为准。
 */
const DENSITY_BASE_URL = "/api/manager/density";

/** 支持的维度（与 DensityQueryDTO 常量一一对应） */
export type DensityType = "TRUCK" | "ORDER" | "ALARM" | "STOP" | "TERMINAL";

/** 热力图网格点（BigDecimal 可能序列化为字符串，消费时 Number() 转换） */
export interface HeatPoint {
  /** 经度（网格中心；TERMINAL 为网点登记经度） */
  lng?: number | string;
  /** 纬度（网格中心；TERMINAL 为网点登记纬度） */
  lat?: number | string;
  /** 命中数量（车辆数/订单数/告警数/网点派件量） */
  count?: number;
  /** 爆仓率（仅 TERMINAL） */
  overflowPct?: number | string;
  /** 网点名称（仅 TERMINAL） */
  name?: string;
  /** 时间窗内派件总量（仅 TERMINAL） */
  totalPieces?: number;
  /** 待取件数（仅 TERMINAL） */
  pendingCount?: number;
  /** 已核销件数（仅 TERMINAL） */
  pickedCount?: number;
  /** 网点登记容量（仅 TERMINAL） */
  capacity?: number;
}

export interface DensityQueryParams {
  /** 维度必填：TRUCK/ORDER/ALARM/STOP/TERMINAL */
  type: DensityType;
  /** 开始时间 yyyy-MM-dd HH:mm:ss（缺省近 7 天，TRUCK 不按时间过滤） */
  startTime?: string;
  /** 结束时间 yyyy-MM-dd HH:mm:ss（缺省当前） */
  endTime?: string;
  /** 网格边长（度）：2.0/1.0/0.5，缺省 1.0 */
  gridSize?: number;
  /** bbox 西南角纬度（可空） */
  swLat?: number;
  /** bbox 西南角经度（可空） */
  swLng?: number;
  /** bbox 东北角纬度（可空） */
  neLat?: number;
  /** bbox 东北角经度（可空） */
  neLng?: number;
}

const DensityAPI = {
  /**
   * 网格热力点。
   *
   * STOP 维度在 M7 的 iot_track_stay_point 落地前固定返回空数组（后端禁止假数据），
   * 调用方按空热力处理即可，不要在前端兜造假点。
   */
  heatmap(params: DensityQueryParams) {
    return request<unknown, HeatPoint[]>({
      url: `${DENSITY_BASE_URL}/heatmap`,
      method: "get",
      params,
    });
  },
};

export default DensityAPI;
