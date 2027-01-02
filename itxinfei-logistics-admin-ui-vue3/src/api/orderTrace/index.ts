import request from "@/utils/request";

/**
 * 管理端订单全链路轨迹（《112》§3.2 第 2/3 行；后端 web-manager ManagerOrderTraceController）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager；聚合逻辑在
 * service-oms-api TrackAssembler（与客户侧 /orderTrace/full 同口径）：
 * nodes 按时间升序合并三类来源——订单业务节点（下单/到自提点/核销签收/取消）、
 * 停留点（≥30min 才入链，标签如「停留·装货 1小时」）、GPS 定位点。
 * 坐标恒 WGS84 原样透传（管理端为百度地图时需自行转 BD09；本端当前只渲染时间线，不上图）。
 */
const BASE_URL = "/api/manager/orderTrace";

/** 轨迹节点类型（与后端 TrackNodeType 枚举一一对应） */
export type TrackNodeType =
  | "ORDER_CREATED"
  | "OUTLET_ARRIVED"
  | "DELIVERED"
  | "CANCELLED"
  | "GPS_POINT"
  | "STAY";

/** 单个轨迹节点（时间为后端格式化字符串 yyyy-MM-dd HH:mm:ss，可空——缺时间的点不落时间线） */
export interface TrackNodeVO {
  type: TrackNodeType;
  time?: string;
  /** 经度（WGS84；业务节点为 null） */
  lng?: number;
  /** 纬度（WGS84；业务节点为 null） */
  lat?: number;
  /** 展示文案；GPS 点为 null，消费方必须按 type 兜底 */
  label?: string;
  /** 副标题（如关联订单号）；v1 不放姓名/电话/车牌 */
  subLabel?: string;
}

/** 全链路轨迹出参（后端 TrackFullVO，与客户侧同一结构） */
export interface TrackFullVO {
  orderId: string;
  orderNo?: string;
  /** 订单状态码（1~12） */
  orderStatus?: number;
  /** 订单状态中文名（取 OrderStatus.labelOf，前端不硬编码） */
  orderStatusLabel?: string;
  /** 时间升序完整链路 */
  nodes: TrackNodeVO[];
  /** 当前最新节点下标；nodes 为空时 -1 */
  currentNodeIndex: number;
}

const OrderTraceAPI = {
  /**
   * 单订单全链路轨迹
   *
   * 权限沿用基线播种的 order:detail（无独立权限码，避免 *.sql 不入库导致他人拉取后 403）。
   */
  full(orderId: string) {
    return request<unknown, TrackFullVO>({
      url: `${BASE_URL}/full/${orderId}`,
      method: "get",
    });
  },

  /**
   * 批量全链路轨迹（调度大屏用）
   *
   * orderIds 逗号分隔、服务端去重保序，单次上限 100（超出 400）。
   * 返回与入参顺序一一对应；缺失或下游失败的位返回空 nodes + currentNodeIndex=-1，
   * 保证大屏「能画多少画多少」，不做整批失败。
   */
  batch(orderIds: string[]) {
    return request<unknown, TrackFullVO[]>({
      url: `${BASE_URL}/batch`,
      method: "get",
      params: { orderIds: orderIds.join(",") },
    });
  },
};

export default OrderTraceAPI;
