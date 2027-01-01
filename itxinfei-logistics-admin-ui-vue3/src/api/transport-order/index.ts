import request from "@/utils/request";
import type { PageResponse } from "@/api/common";
import type { OrderRecord } from "@/api/order";
import type { AgencySimple, SysUser, TaskTransportRecord } from "@/api/transport-task";

const ORDER_BASE_URL = "/api/manager/transport-order-manager";

/**
 * 运单状态（口径见 TransportOrderVo 注释）
 */
export enum TransportOrderStatus {
  /** 新建 */
  CREATED = 1,
  /** 已装车，发往转运中心 */
  LOADED = 2,
  /** 到达 */
  ARRIVED = 3,
  /** 到达终端网点 */
  AT_TERMINAL = 4,
  /** 已签收 */
  RECEIVED = 5,
  /** 拒收 */
  REJECTED = 6,
}

/** 调度状态 */
export enum SchedulingStatus {
  /** 待调度 */
  PENDING = 1,
  /** 未匹配到线路 */
  NO_LINE = 2,
  /** 已调度 */
  SCHEDULED = 3,
}

/** 取派件任务信息（运单详情） */
export interface TaskPickupDispatch {
  id: string;
  /** 任务类型：1取件 2派件 */
  taskType: number;
  status: number;
  /** 签收状态：1已签收 2拒收 */
  signStatus?: number;
  agency?: AgencySimple;
  courier?: SysUser;
  estimatedStartTime?: string;
  actualStartTime?: string;
  estimatedEndTime?: string;
  actualEndTime?: string;
  confirmTime?: string;
  cancelTime?: string;
  assignedStatus?: number;
  mark?: string;
}

/** 运单列表项字段 */
export interface TransportOrderRecord {
  id: string;
  order?: OrderRecord;
  status: number;
  schedulingStatus?: number;
  /** 父运单ID（合单组子单指向主单 / 拆件子单指向父单，ORD-05） */
  parentId?: string;
  /** 合并状态（ORD-05）：normal 普通 / merged 主单 / split_child 子单 */
  mergeStatus?: string;
  /** 拆件原因（ORD-05） */
  splitReason?: string;
  /** 拆件子单件数（ORD-05） */
  splitQuantity?: number;
  /** 拆件子单重量（ORD-05） */
  splitWeight?: number;
  /** 父单聚合展示态（ORD-05）：1 进行中 / 5 已签收 / 6 拒收 / 7 部分拒收 */
  aggregateStatus?: number;
  createTime?: string;
}

/** 运单拆件入参（ORD-05，《82》§PRD-4.2） */
export interface SplitOrderPayload {
  /** 拆件原因（默认必填，后台可配 waybill.split.reason.required） */
  reason?: string;
  /** 子单明细（至少 2 张） */
  children: { quantity: number; weight: number }[];
}

/** 拆合留痕记录（ORD-05 GET /waybill-split-merge/log） */
export interface SplitMergeLogRecord {
  id: string;
  /** 操作类型：1 合单 / 2 拆单（含拆件） */
  opType: number;
  /** 主运单ID（合单组主单 / 拆件父运单） */
  mainOrderId: string;
  /** 涉及运单ID */
  memberOrderId: string;
  /** 操作前父运单ID（拆单留痕） */
  oldParentId?: string;
  /** 原因 / 备注 */
  remark?: string;
  operatorName?: string;
  createTime?: string;
}

/** 运单详情：含取派件任务与运输信息 */
export interface TransportOrderDetail extends TransportOrderRecord {
  taskPickup?: TaskPickupDispatch;
  taskDispatch?: TaskPickupDispatch;
  taskTransports?: TaskTransportRecord[];
}

/** 运单订单维度的过滤条件（后端在 order 子对象内取值） */
export interface TransportOrderOrderFilter {
  senderName?: string;
  senderPhone?: string;
  receiverName?: string;
  receiverPhone?: string;
  senderProvince?: { id: string };
  senderCity?: { id: string };
  senderCounty?: { id: string };
  receiverProvince?: { id: string };
  receiverCity?: { id: string };
  receiverCounty?: { id: string };
}

/** 运单分页查询条件（空字段不参与过滤） */
export interface TransportOrderPageQuery {
  page: number;
  pageSize: number;
  id?: string;
  status?: number;
  /** 调度状态过滤（看板调度阶段下钻用） */
  schedulingStatus?: number;
  /** 运单状态列表 IN 过滤（看板到达阶段下钻用，与 status 二选一） */
  statusList?: number[];
  order?: TransportOrderOrderFilter;
}

const TransportOrderAPI = {
  /** 运单分页 */
  page(data: TransportOrderPageQuery) {
    return request<unknown, PageResponse<TransportOrderRecord>>({
      url: `${ORDER_BASE_URL}/page`,
      method: "post",
      data,
    });
  },
  /** 运单详情 */
  getDetail(id: string) {
    return request<unknown, TransportOrderDetail>({
      url: `${ORDER_BASE_URL}/${id}`,
      method: "get",
    });
  },
  /** 合单：多个待调度运单归入主单（ORD-05） */
  merge(mainId: string, childIds: string[]) {
    return request<unknown, unknown>({
      url: "/api/manager/waybill-split-merge/merge",
      method: "post",
      data: { mainId, childIds },
    });
  },
  /** 拆单：解除合并组（ORD-05） */
  split(mainId: string) {
    return request<unknown, unknown>({
      url: `/api/manager/waybill-split-merge/${mainId}/split`,
      method: "post",
    });
  },
  /** 拆件：一单多运单，一张待调度运单拆成 N 张子运单（ORD-05） */
  splitOrder(id: string, data: SplitOrderPayload) {
    return request<unknown, unknown>({
      url: `/api/manager/transport-order/${id}/split`,
      method: "post",
      data,
    });
  },
  /** 拆合留痕分页（ORD-05，含操作人与原因） */
  splitMergeLog(params: { page: number; pageSize: number }) {
    return request<unknown, PageResponse<SplitMergeLogRecord>>({
      url: "/api/manager/waybill-split-merge/log",
      method: "get",
      params,
    });
  },
};

export default TransportOrderAPI;
