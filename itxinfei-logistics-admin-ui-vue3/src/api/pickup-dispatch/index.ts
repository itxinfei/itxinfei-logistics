import request from "@/utils/request";
import type { PageResponse } from "@/api/common";
import type { OrderRecord } from "@/api/order";
import type { AgencySimple, SysUser } from "@/api/transport-task";

const PICKUP_DISPATCH_BASE_URL = "/api/manager/pickup-dispatch-task-manager";

/**
 * 取派件任务类型
 */
export enum PickupDispatchTaskType {
  /** 取件任务 */
  PICKUP = 1,
  /** 派件任务 */
  DISPATCH = 2,
}

/**
 * 取派件任务状态（2 为保留状态，当前不使用）
 */
export enum PickupDispatchStatus {
  /** 待执行（待上门/须交接） */
  PENDING = 1,
  /** 待确认（待妥投/须交件） */
  TO_CONFIRM = 3,
  /** 已完成 */
  FINISHED = 4,
  /** 已取消 */
  CANCELLED = 5,
}

/** 签收状态 */
export enum SignStatus {
  /** 已签收 */
  SIGNED = 1,
  /** 拒收 */
  REJECTED = 2,
  /** 已入自提点（VLG-03） */
  PICKUP_ARRIVED = 3,
  /** 部分签收（C20） */
  PARTIAL = 4,
}

/** 取派件任务列表项字段（列表 VO 已含全部展示字段） */
export interface PickupDispatchRecord {
  id: string;
  order?: OrderRecord;
  /** 任务类型：1取件 2派件 */
  taskType: number;
  status: number;
  /** 签收状态：1已签收 2拒收 */
  signStatus?: number;
  agency?: AgencySimple;
  courier?: SysUser;
  transportOrder?: { id: string };
  estimatedStartTime?: string;
  actualStartTime?: string;
  estimatedEndTime?: string;
  actualEndTime?: string;
  confirmTime?: string;
  cancelTime?: string;
  assignedStatus?: number;
  mark?: string;
  createTime?: string;
  /** 签收凭证（B2，派件任务）：现场照片 URL（≤3，已烧录时间/GPS 水印） */
  signPictures?: string[];
  /** 手写签名图 URL（仅管理端可见，不对客户端透出） */
  signSignature?: string;
  /** 签收备注 / 拒收原因 */
  signRemark?: string;
  /** 计划件数（C20 部分签收） */
  planQuantity?: number;
  /** 实收件数（C20 部分签收 < 计划） */
  receivedCount?: number;
  /** 部分签收原因（C20） */
  partialReason?: string;
  /** 部分签收时间（C20） */
  partialSignTime?: string;
}

/** 订单维度过滤（后端在 order 子对象内取值） */
export interface PickupDispatchOrderFilter {
  senderName?: string;
  receiverName?: string;
}

/** 取派件分页查询条件（空字段不参与过滤） */
export interface PickupDispatchPageQuery {
  page: number;
  pageSize: number;
  taskType?: number;
  status?: number;
  courier?: { name: string };
  order?: PickupDispatchOrderFilter;
}

/** 待派订单行（VLG-04 按村批量派单） */
export interface VillagePendingOrder {
  id: string;
  receiverName?: string;
  receiverPhone?: string;
  receiverAddress?: string;
  receiverVillageId?: string;
  /** 订单状态：8待派送 9派送中 等紧凑码 */
  status?: number;
  /** 投递方式：1送上门 2自提点自取 */
  deliveryMode?: number;
  pickupArriveTime?: string;
  createTime?: string;
  /** 已有派件任务（不可重复派） */
  hasDispatchTask?: boolean;
}

/** 按村查待派订单入参 */
export interface VillagePendingOrderQuery {
  receiverVillageId: string;
  statusList?: number[];
  page: number;
  pageSize: number;
}

/** 按村批量指派入参（任务承接机构由后端按订单收件村所属自提点推导） */
export interface VillageBatchAssignRequest {
  courierId: string;
  orderIds: string[];
}

/** 按村批量指派结果 */
export interface VillageBatchAssignResult {
  successCount: number;
  failures: string[];
}

/** 自动派兜底结果统计（DIS-01 / D-43） */
export interface AutoDispatchResult {
  /** 本轮扫描到的超时任务数 */
  scanned: number;
  /** 成功指派数 */
  assigned: number;
  /** 转「待人工分配」数 */
  manualRequired: number;
  /** CAS 冲突跳过数（已被并发改派） */
  conflict: number;
  /** 异常失败数 */
  failed: number;
}

const PickupDispatchAPI = {
  /** 取派件任务分页 */
  page(data: PickupDispatchPageQuery) {
    return request<unknown, PageResponse<PickupDispatchRecord>>({
      url: `${PICKUP_DISPATCH_BASE_URL}/page`,
      method: "post",
      data,
    });
  },
  /**
   * 指派/改派快递员（BFF 透传 itxinfei-logistics-work updateById，courier.userId → courierId）
   * 仅 1待执行/3待确认 任务可指派；4已完成/5已取消不可改
   */
  assignCourier(id: string, courierUserId: string) {
    return request<unknown, PickupDispatchRecord | null>({
      url: `${PICKUP_DISPATCH_BASE_URL}/${id}`,
      method: "put",
      data: { courier: { userId: courierUserId } },
    });
  },
  /** 快递员分页（business-hall 侧，按岗位=快递员过滤；name/mobile 可选） */
  courierPage(params: { page: number; pageSize: number; name?: string }) {
    return request<unknown, PageResponse<SysUser>>({
      url: "/api/manager/business-hall/courier/page",
      method: "get",
      params,
    });
  },
  /** 按村查询待派订单（VLG-04） */
  villagePendingOrders(data: VillagePendingOrderQuery) {
    return request<unknown, PageResponse<VillagePendingOrder>>({
      url: `${PICKUP_DISPATCH_BASE_URL}/pending-by-village`,
      method: "post",
      data,
    });
  },
  /** 按村批量指派（VLG-04），逐单收集失败明细不回滚 */
  villageBatchAssign(data: VillageBatchAssignRequest) {
    return request<unknown, VillageBatchAssignResult>({
      url: `${PICKUP_DISPATCH_BASE_URL}/batch-assign`,
      method: "post",
      data,
    });
  },
  /**
   * 自动派兜底（DIS-01 / D-43）：扫描超时未分配任务，同网点按负载选人指派；
   * 无候选人转「待人工分配」，不硬派。limit 不传由服务端按默认值处理
   */
  autoAssign(limit?: number) {
    return request<unknown, AutoDispatchResult>({
      url: `${PICKUP_DISPATCH_BASE_URL}/auto-assign`,
      method: "post",
      params: limit ? { limit } : {},
    });
  },
};

export default PickupDispatchAPI;
