import request from "@/utils/request";

/**
 * 调度执行与人工干预（《79》卡 H-1）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager 的 DispatchOpsController（薄转发至 dispatch）：
 * - GET  /dispatch-ops/page            执行记录分页（按机构）
 * - GET  /dispatch-ops/log/{id}        单次执行详情（订单分组 / 线路 / 车次车辆司机）
 * - GET  /dispatch-ops/exception/page  异常调度单（被排除的订单及原因）
 * - GET  /dispatch-ops/reasons         干预理由白名单
 * - POST /dispatch-ops/rerun           人工干预并重跑（先留痕后重跑）
 * - GET  /dispatch-ops/records         干预留痕
 */
const BASE_URL = "/api/manager/dispatch-ops";

/** 执行记录（disp_schedule_job_log），status 0=失败 1=成功 */
export interface DispatchLogRow {
  id: string;
  jobId?: string;
  beanName?: string;
  params?: string;
  status?: number;
  error?: string;
  times?: number;
  createTime?: string;
}

/** 分页壳（dispatch 的 PageResponse：page/pagesize/pages/counts/items） */
export interface DispatchLogPage {
  page: number;
  pagesize: number;
  pages: number;
  counts: number;
  items: DispatchLogRow[];
}

/** 阶段一/二结果：一次执行里某个「起点→终点」分组的分类与选路结果 */
export interface ClassifyGroupRow {
  id: string;
  startOrgId?: string;
  endOrgId?: string;
  startAgency?: string;
  endAgency?: string;
  classify?: string;
  total?: number;
  /** 途经机构（线路明细串起来的节点） */
  lineSet?: string[];
  /** 采用的运输线路名 */
  transportLineSet?: string[];
  tripsSet?: string[];
  truckSet?: string[];
  driverSet?: string[];
  cacheLineDTO?: { distance?: number; transferCount?: number; estimatedTime?: number };
}

/** 执行详情（scheduleLog/{id}） */
export interface DispatchLogDetail extends DispatchLogRow {
  orderClassifyLogDTOS?: ClassifyGroupRow[];
}

/** 异常调度单（被排除的订单） */
export interface DispatchExceptionRow {
  id: string;
  orderId?: string;
  orgId?: string;
  reason?: string;
  status?: number;
  remark?: string;
  createTime?: string;
  handleTime?: string;
}

export interface DispatchExceptionPage {
  records: DispatchExceptionRow[];
  total: number;
}

/** 干预理由选项 */
export interface InterveneReasonOption {
  code: string;
  label: string;
}

/** 干预留痕 */
export interface InterveneRecord {
  id: string;
  operateTime?: string;
  reasonEnum?: string;
  reasonLabel?: string;
  reasonDetail?: string;
  operator?: string;
}

/** 干预回执 */
export interface InterveneReceipt {
  orgId: string;
  jobId: string;
  scope: string;
  reasonEnum: string;
  reasonLabel: string;
  decisionLogId?: string;
  pendingExceptionBefore?: number;
  pendingExceptionAfter?: number;
  triggerCostMs?: number;
  logId?: string;
  logStatus?: number;
  logTimes?: number;
  logError?: string;
  logCreateTime?: string;
}

/** 干预入参 */
export interface InterveneForm {
  orgId: string;
  /** ALL=整链重跑；EXCEPTION=仅在有待处理异常单时重跑 */
  scope: "ALL" | "EXCEPTION";
  reasonEnum: string;
  note?: string;
}

const DispatchOpsAPI = {
  page(params: { page: number; pageSize: number; orgId?: string; jobId?: string }) {
    return request<unknown, DispatchLogPage>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  logDetail(id: string) {
    return request<unknown, DispatchLogDetail>({
      url: `${BASE_URL}/log/${id}`,
      method: "get",
    });
  },

  exceptionPage(params: { page: number; pageSize: number; orgId?: string; status?: number }) {
    return request<unknown, DispatchExceptionPage>({
      url: `${BASE_URL}/exception/page`,
      method: "get",
      params,
    });
  },

  reasons() {
    return request<unknown, InterveneReasonOption[]>({
      url: `${BASE_URL}/reasons`,
      method: "get",
    });
  },

  rerun(data: InterveneForm) {
    return request<unknown, InterveneReceipt>({
      url: `${BASE_URL}/rerun`,
      method: "post",
      data,
    });
  },

  records(params: { orgId: string; limit?: number }) {
    return request<unknown, InterveneRecord[]>({
      url: `${BASE_URL}/records`,
      method: "get",
      params,
    });
  },
};

export default DispatchOpsAPI;
