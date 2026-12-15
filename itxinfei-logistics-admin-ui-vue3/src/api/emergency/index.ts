import request from "@/utils/request";

/**
 * 应急处置（《79》卡 H-7 / MON-01，FR-91/95）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 EmergencyDisposalController
 * （薄转发至 itxinfei-logistics-oms /emergency/disposal）：
 * - POST /emergency-disposal/create      登记（服务端按运单现取货物清单做快照）
 * - POST /emergency-disposal/page        分页列表
 * - GET  /emergency-disposal/{id}        详情（追溯）
 * - POST /emergency-disposal/{id}/close  闭环（必须写处置说明）
 */
const BASE_URL = "/api/manager/emergency-disposal";

/** 异常类型（与后端 ALLOWED_TYPES 一一对应，改一处必须改两处） */
export const EMERGENCY_TYPES = [
  { value: "BREAKDOWN", label: "车辆故障" },
  { value: "ACCIDENT", label: "交通事故" },
  { value: "CARGO_DAMAGE", label: "货物破损" },
  { value: "CARGO_LOST", label: "货物丢失" },
  { value: "OTHER", label: "其他" },
] as const;

/** 处置状态 */
export const EMERGENCY_STATUS = {
  PENDING: 0,
  HANDLING: 1,
  CLOSED: 2,
  CANCELLED: 3,
} as const;

export function emergencyTypeText(type?: string): string {
  const hit = EMERGENCY_TYPES.find((item) => item.value === type);
  return hit ? hit.label : type || "-";
}

export function emergencyStatusText(status?: number): string {
  switch (status) {
    case EMERGENCY_STATUS.PENDING:
      return "待处置";
    case EMERGENCY_STATUS.HANDLING:
      return "处置中";
    case EMERGENCY_STATUS.CLOSED:
      return "已闭环";
    case EMERGENCY_STATUS.CANCELLED:
      return "已取消";
    default:
      return "-";
  }
}

/** 应急处置单（oms_emergency_disposal 的对外视图） */
export interface EmergencyDisposal {
  id: string;
  disposalNo?: string;
  transportTaskId?: string | null;
  /** 关联运单ID集合（逗号分隔快照） */
  transportOrderIds?: string | null;
  truckId?: string | null;
  truckPlate?: string | null;
  driverId?: string | null;
  driverName?: string | null;
  longitude?: string | number | null;
  latitude?: string | number | null;
  locationDesc?: string | null;
  emergencyType?: string;
  description?: string;
  /** 装载货物清单快照（品名×件数×重量） */
  cargoSummary?: string | null;
  status?: number;
  handleRemark?: string | null;
  handlerId?: string | null;
  handlerName?: string | null;
  handleTime?: string | null;
  createTime?: string | null;
}

/** 登记入参：货物清单不由前端传（服务端按运单现取快照） */
export interface EmergencyDisposalCreateParams {
  transportTaskId?: string | null;
  transportOrderIds?: string[];
  truckId?: string | null;
  truckPlate?: string | null;
  driverId?: string | null;
  driverName?: string | null;
  longitude?: number | string | null;
  latitude?: number | string | null;
  locationDesc?: string | null;
  emergencyType: string;
  description: string;
}

export interface EmergencyDisposalQuery {
  page: number;
  pageSize: number;
  status?: number;
  truckPlate?: string;
  emergencyType?: string;
}

/** oms 返回的是 MyBatis IPage：records + total */
export interface EmergencyDisposalPage {
  records: EmergencyDisposal[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

const EmergencyAPI = {
  create(data: EmergencyDisposalCreateParams) {
    return request<unknown, EmergencyDisposal>({
      url: `${BASE_URL}/create`,
      method: "post",
      data,
    });
  },

  page(data: EmergencyDisposalQuery) {
    return request<unknown, EmergencyDisposalPage>({
      url: `${BASE_URL}/page`,
      method: "post",
      data,
    });
  },

  detail(id: string) {
    return request<unknown, EmergencyDisposal>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  close(id: string, handleRemark: string) {
    return request<unknown, void>({
      url: `${BASE_URL}/${id}/close`,
      method: "post",
      params: { handleRemark },
    });
  },
};

export default EmergencyAPI;
