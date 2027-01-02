import request from "@/utils/request";

/**
 * 车辆轨迹/定位（itxinfei-logistics-netty）
 *
 * 经网关 /api/netty-service 前缀访问；分页壳与 BFF 不同：
 * Result.data = { items, total, pages, page, pageSize }。
 */
const TRACE_BASE_URL = "/api/netty-service/trace";

/** GPS 定位记录（iot_truck_location） */
export interface LocationRecordItem {
  /** 雪花 ID */
  id: string;
  /** 业务 ID：车辆 ID 或快递员 ID */
  businessId: string;
  /** 业务类型：1 车辆 / 2 快递员 */
  businessType: number;
  /** 司机/快递员名称 */
  name?: string;
  /** 司机/快递员电话 */
  phone?: string;
  /** 车牌号 */
  licensePlate?: string;
  /** 经度（出口归一恒 WGS84，批2 2026-10-17；BigDecimal 可能序列化为字符串，消费时 Number() 转换） */
  longitude?: string | number;
  /** 纬度（出口归一恒 WGS84） */
  latitude?: string | number;
  /** 该行数据落库时所用坐标系（1=WGS84/3=BD09，出口已按行归一，仅溯源用） */
  coordSystem?: number;
  /** 数据来源 MOBILE/PDA/JT808/NETTY_TCP/HTTP */
  source?: string;
  /** 所属车队 */
  team?: string;
  /** 关联运输任务 ID */
  transportTaskId?: string;
  /** 设备上报时间 */
  reportTime?: string;
  /** 入库时间 */
  createTime?: string;
  /** BD09 经度（出参按 coordSystem 动态转换，管理端百度地图直接用） */
  bd09Lng?: string | number;
  /** BD09 纬度（出参按 coordSystem 动态转换） */
  bd09Lat?: string | number;
}

/** 轨迹分页查询条件（POST body，空字段不参与过滤） */
export interface TracePageQuery {
  page: number;
  pageSize: number;
  /** 业务 ID（车辆/快递员） */
  businessId?: string;
  /** 业务类型别名：truck / courier */
  type?: "truck" | "courier";
  /** 运输任务 ID */
  transportTaskId?: string;
  /** 车牌号（模糊匹配） */
  licensePlate?: string;
}

/** netty 分页结果（total 非 counts、pageSize 驼峰） */
export interface TracePageResult {
  items: LocationRecordItem[];
  total: number;
  pages: number;
  page: number;
  pageSize: number;
}

/** 多车批量回放查询条件（《79》卡 H-7） */
export interface BatchReplayQuery {
  /** 车辆ID集合（服务端上限 20，超出直接报错） */
  businessIds: string[];
  /** 类型别名，缺省 truck */
  type?: "truck" | "courier";
  /** 上报时间起点（ISO，含） */
  startTime?: string;
  /** 上报时间终点（ISO，含） */
  endTime?: string;
  /** 每车最多点数，缺省 500，上限 2000 */
  pointsPerVehicle?: number;
}

/** 停留类型（《93》§SPEC-3.6 决策树五级 + UNKNOWN） */
export type StayType =
  | "LOADING"
  | "UNLOADING"
  | "REST"
  | "SHORT_REST"
  | "FAULT"
  | "POSSIBLE_LOAD"
  | "UNKNOWN";

/** 停留点（iot_track_stay_point，坐标为 WGS84，时间格式 yyyy-MM-dd HH:mm:ss） */
export interface StayPointItem {
  id: string;
  truckId: string;
  plate?: string;
  startTime?: string;
  endTime?: string;
  durationSeconds?: number;
  /** 停留中心纬度（WGS84） */
  centerLat?: number;
  /** 停留中心经度（WGS84） */
  centerLng?: number;
  stayType?: StayType;
  /** 关联订单号（自动推断命中时带回） */
  relatedOrderId?: string;
  /** 距网点≤500m 自动关联的站点ID */
  relatedStationId?: string;
  /** 命中规则码 R1_LOAD/R2_FAULT/R3_REST/R3_SHORT_REST/R4_POSSIBLE_LOAD/R9_UNKNOWN */
  inferenceRule?: string;
  /** 运营手动标注覆盖自动推断：0否 1是 */
  manualOverride?: number;
}

/**
 * 沿道路轨迹的一段（《93》§SPEC-3.5）
 *
 * points 为 BD09，可直接上图；fallback=true 表示该段路径规划降级成直线，
 * 前端必须画虚线并禁止按该段里程计费。
 */
export interface TrackSegment {
  points: number[][];
  fallback: boolean;
}

/** 轨迹纠偏出参（《93》§SPEC-4.2） */
export interface TrackRouteVO {
  /** 沿道路分段（顺序即行驶顺序，BD09） */
  routePolyline: TrackSegment[];
  /** 该时间范围的停留点（升序，WGS84） */
  stayPoints: StayPointItem[];
  /** 原始 GPS 点（升序，含 bd09Lng/bd09Lat） */
  rawPoints: LocationRecordItem[];
}

/** 轨迹纠偏回放查询条件 */
export interface TrackRouteQuery {
  truckId: string;
  /** 起始时间（yyyy-MM-dd HH:mm:ss，可空=不限） */
  startTime?: string;
  /** 结束时间（同上，可空=不限） */
  endTime?: string;
  /** 抽稀档位 HIGH/MEDIUM/LOW（可空=按 smartSimplify 缺省档） */
  simplifyLevel?: "HIGH" | "MEDIUM" | "LOW";
}

const TraceAPI = {
  /** 轨迹分页查询（按入库时间倒序） */ page(data: TracePageQuery) {
    return request<unknown, TracePageResult>({
      url: `${TRACE_BASE_URL}/page`,
      method: "post",
      data,
    });
  },
  /** 批量最新位置（每个业务对象最新一条，供在途监控轮询；出参含 bd09Lng/bd09Lat） */
  latestAll(params?: { type?: "truck" | "courier"; licensePlate?: string }) {
    return request<unknown, LocationRecordItem[]>({
      url: `${TRACE_BASE_URL}/latestAll`,
      method: "get",
      params,
    });
  },
  /** 轨迹回放（按上报时间升序全量轨迹，出参含 bd09Lng/bd09Lat） */
  replay(params: { businessId: string; type?: "truck" | "courier" }) {
    return request<unknown, LocationRecordItem[]>({
      url: `${TRACE_BASE_URL}/replay`,
      method: "get",
      params,
    });
  },

  /**
   * 多车批量轨迹回放（《79》卡 H-7 / MON-01）
   *
   * 按"时间段 + 车辆集合"一次取多车轨迹，返回 businessId → 轨迹点列表。
   * 服务端强制封顶（最多 20 车、每车最多 2000 点），超限直接报错，需缩小范围。
   */
  batchReplay(data: BatchReplayQuery) {
    return request<unknown, Record<string, LocationRecordItem[]>>({
      url: `${TRACE_BASE_URL}/batchReplay`,
      method: "post",
      data,
    });
  },

  /**
   * 轨迹纠偏回放（《93》§SPEC-4.2，M7）：沿道路折线 + 停留点 + 原始点
   *
   * 与 batchReplay 的分工：batchReplay 一次拉多车原始点（快，用于批量回放动画）；
   * 本接口逐车给「沿道路」结果，段内已带 Redis/段缓存，重复查很快。
   */
  trackRoute(params: TrackRouteQuery) {
    return request<unknown, TrackRouteVO>({
      url: `${TRACE_BASE_URL}/route`,
      method: "get",
      params,
      // 失败静默：批量回放按车并发调用，降级提示由页面汇总弹一次
      silent: true,
    });
  },

  /** 停留点列表（按停留开始时间升序） */
  stays(params: { truckId: string; startTime?: string; endTime?: string }) {
    return request<unknown, StayPointItem[]>({
      url: `${TRACE_BASE_URL}/stays`,
      method: "get",
      params,
    });
  },

  /** 停留点详情（含 stay_type/inference_rule/manual_override）；失败静默，由调用页提示 */
  stayDetail(id: string) {
    return request<unknown, StayPointItem>({
      url: `${TRACE_BASE_URL}/stay/${id}`,
      method: "get",
      silent: true,
    });
  },
};

export default TraceAPI;
