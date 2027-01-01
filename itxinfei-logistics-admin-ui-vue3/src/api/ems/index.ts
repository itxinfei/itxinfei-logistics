import request from "@/utils/request";

const EMS_BASE_URL = "/api/manager/ems";

/** 收件状态：0 待分拣 1 已分拣 */
export enum IntakeSortStatus {
  /** 待分拣 */
  PENDING = 0,
  /** 已分拣 */
  SORTED = 1,
}

export const INTAKE_SORT_STATUS_LABELS: Record<number, string> = {
  [IntakeSortStatus.PENDING]: "待分拣",
  [IntakeSortStatus.SORTED]: "已分拣",
};

/** 路由规则状态：1 启用 0 停用 */
export enum RuleStatus {
  /** 停用 */
  DISABLED = 0,
  /** 启用 */
  ENABLED = 1,
}

export const RULE_STATUS_LABELS: Record<number, string> = {
  [RuleStatus.DISABLED]: "停用",
  [RuleStatus.ENABLED]: "启用",
};

/** 时效档：1 标准 2 加急 */
export enum TimeLevel {
  /** 标准 */
  STANDARD = 1,
  /** 加急 */
  EXPRESS = 2,
}

export const TIME_LEVEL_LABELS: Record<number, string> = {
  [TimeLevel.STANDARD]: "标准",
  [TimeLevel.EXPRESS]: "加急",
};

/** 收件登记行（ems_intake_record） */
export interface IntakeRecord {
  id: string;
  waybillNo: string;
  orderId: string;
  stationId?: number;
  courierId?: number;
  grossWeight?: number | null;
  pieceCount: number;
  receiverName?: string;
  receiverPhone?: string;
  destinationText?: string;
  sortStatus: number;
  handoverStatus: number;
  createTime?: string;
}

/** 路由规则行（ems_sort_rule） */
export interface SortRule {
  id: string;
  ruleName: string;
  destinationPrefix: string;
  lineId: number;
  timeLevel: number;
  priority: number;
  status: number;
  remark?: string;
  updateTime?: string;
}

/** 装车清单行（ems_sort_result） */
export interface SortResult {
  id: string;
  waybillNo: string;
  orderId: string;
  ruleId?: number;
  lineId: number;
  loadNo: number;
  sortTime?: string;
}

/** 发运交接留痕行（ems_handover_record） */
export interface HandoverRecord {
  id: string;
  handoverNo: string;
  lineId: number;
  waybillCount: number;
  totalWeight?: number | null;
  fromStationId?: number;
  toStationId?: number;
  handoverBy?: number;
  handoverTime?: string;
  remark?: string;
  /** 本次交接生成的派件任务数（非表字段，交接接口回传） */
  dispatchTaskCreated?: number;
}

/** 发运交接返回：交接单 + 生成的派件任务数 */
export type HandoverResult = HandoverRecord & { dispatchTaskCreated?: number };

/** 对账单状态：0 待对账 1 已对账 2 已确认 3 已结算 4 已作废 */
export enum ReconcileBillStatus {
  PENDING = 0,
  RECONCILED = 1,
  CONFIRMED = 2,
  SETTLED = 3,
  VOID = 4,
}

export const RECONCILE_STATUS_LABELS: Record<number, string> = {
  [ReconcileBillStatus.PENDING]: "待对账",
  [ReconcileBillStatus.RECONCILED]: "已对账",
  [ReconcileBillStatus.CONFIRMED]: "已确认",
  [ReconcileBillStatus.SETTLED]: "已结算",
  [ReconcileBillStatus.VOID]: "已作废",
};

/** 对账单状态标签色（el-tag type） */
export const RECONCILE_STATUS_TYPES: Record<number, "primary" | "success" | "warning" | "danger" | "info"> = {
  [ReconcileBillStatus.PENDING]: "info",
  [ReconcileBillStatus.RECONCILED]: "warning",
  [ReconcileBillStatus.CONFIRMED]: "primary",
  [ReconcileBillStatus.SETTLED]: "success",
  [ReconcileBillStatus.VOID]: "danger",
};

/** 差异类型：0 一致 1 仅账单 2 仅系统 3 重量差异 */
export enum ReconcileDiffType {
  MATCH = 0,
  BILL_ONLY = 1,
  SYSTEM_ONLY = 2,
  WEIGHT = 3,
}

export const DIFF_TYPE_LABELS: Record<number, string> = {
  [ReconcileDiffType.MATCH]: "一致",
  [ReconcileDiffType.BILL_ONLY]: "仅账单",
  [ReconcileDiffType.SYSTEM_ONLY]: "仅系统",
  [ReconcileDiffType.WEIGHT]: "重量差异",
};

export const DIFF_TYPE_TYPES: Record<number, "primary" | "success" | "warning" | "danger" | "info"> = {
  [ReconcileDiffType.MATCH]: "success",
  [ReconcileDiffType.BILL_ONLY]: "danger",
  [ReconcileDiffType.SYSTEM_ONLY]: "warning",
  [ReconcileDiffType.WEIGHT]: "warning",
};

/** 差异处理状态：0 待处理 1 已处理 2 已忽略 */
export enum ReconcileHandleStatus {
  PENDING = 0,
  DONE = 1,
  IGNORED = 2,
}

export const HANDLE_STATUS_LABELS: Record<number, string> = {
  [ReconcileHandleStatus.PENDING]: "待处理",
  [ReconcileHandleStatus.DONE]: "已处理",
  [ReconcileHandleStatus.IGNORED]: "已忽略",
};

/** 对账单头（ems_reconcile_bill） */
export interface ReconcileBill {
  id: string;
  billNo: string;
  providerCode: string;
  providerName?: string;
  stationId?: number;
  billMonth: string;
  totalCount: number;
  totalAmount: number;
  systemCount: number;
  matchCount: number;
  diffCount: number;
  status: number;
  reconcileTime?: string;
  confirmBy?: number;
  confirmTime?: string;
  settleBy?: number;
  settleTime?: string;
  voidBy?: number;
  voidTime?: string;
  voidReason?: string;
  remark?: string;
  createTime?: string;
}

/** 对账明细（ems_reconcile_item） */
export interface ReconcileItem {
  id: string;
  billId: string;
  waybillNo: string;
  billWeight?: number | null;
  billAmount?: number | null;
  systemWeight?: number | null;
  systemPieceCount?: number | null;
  systemFound: number;
  diffType: number;
  handleStatus: number;
  handleRemark?: string;
  handleBy?: number;
  handleTime?: string;
}

/** 对账单详情：账单头 + 逐票明细 + 待处理差异数 */
export interface ReconcileBillDetail {
  bill: ReconcileBill;
  items: ReconcileItem[];
  pendingDiff: number;
  voided: boolean;
}

/** 导入账单行（前端粘贴解析结果） */
export interface ReconcileImportItem {
  waybillNo?: string;
  weight?: number | null;
  amount?: number | null;
}

/** 导入账单入参 */
export interface ReconcileImportPayload {
  providerCode: string;
  providerName?: string;
  stationId?: number;
  billMonth: string;
  remark?: string;
  items: ReconcileImportItem[];
}

/** EMS 分页结果（itxinfei-logistics-oms 聚合返回 items/total，与 BFF PageResponse 的 counts/pagesize 命名不同） */
export interface EmsPageResult<T> {
  items: T[];
  total: number;
  pages: number;
  page: number;
  pageSize: number;
}

/** 批量收件登记入参 */
export interface BatchIntakePayload {
  stationId?: number;
  courierId?: number;
  orderType?: number;
  pickupType?: number;
  items: BatchIntakeItem[];
}

export interface BatchIntakeItem {
  pieceCount?: number;
  grossWeight?: number | null;
  senderName?: string;
  senderPhone?: string;
  senderAddress: string;
  receiverName: string;
  receiverPhone: string;
  receiverAddress: string;
  destinationText?: string;
  cargoName?: string;
  remark?: string;
}

const EmsAPI = {
  /** EMS-01 批量收件登记 */
  batchIntake(data: BatchIntakePayload) {
    return request<unknown, { records: IntakeRecord[]; count: number }>({
      url: `${EMS_BASE_URL}/intake/batch`,
      method: "post",
      data,
    });
  },

  /** EMS-01 收件清单分页 */
  intakePage(params: { page: number; pageSize: number; waybillNo?: string; sortStatus?: number }) {
    return request<unknown, EmsPageResult<IntakeRecord>>({
      url: `${EMS_BASE_URL}/intake/page`,
      method: "get",
      params,
    });
  },

  /** EMS-02 路由规则分页 */
  rulePage(params: { page: number; pageSize: number; ruleName?: string; status?: number }) {
    return request<unknown, EmsPageResult<SortRule>>({
      url: `${EMS_BASE_URL}/rules/page`,
      method: "get",
      params,
    });
  },

  /** EMS-02 保存路由规则（id 空=新增） */
  saveRule(data: Partial<SortRule>) {
    return request<unknown, SortRule>({
      url: `${EMS_BASE_URL}/rules`,
      method: "post",
      data,
    });
  },

  /** EMS-02 启停路由规则 */
  toggleRuleStatus(id: string, status: number) {
    return request<unknown, boolean>({
      url: `${EMS_BASE_URL}/rules/${id}/status`,
      method: "post",
      params: { status },
    });
  },

  /** EMS-02 执行分拣 */
  sortAll() {
    return request<unknown, number>({
      url: `${EMS_BASE_URL}/sort`,
      method: "post",
    });
  },

  /** EMS-02 装车清单分页 */
  sortResultPage(params: { page: number; pageSize: number; lineId?: number }) {
    return request<unknown, EmsPageResult<SortResult>>({
      url: `${EMS_BASE_URL}/sort-results/page`,
      method: "get",
      params,
    });
  },

  /** EMS-03 发运交接 */
  handover(params: {
    lineId: number;
    fromStationId: number;
    toStationId: number;
    handoverBy?: number;
    remark?: string;
  }) {
    return request<unknown, HandoverResult>({
      url: `${EMS_BASE_URL}/handover`,
      method: "post",
      params,
    });
  },

  /** EMS-03 交接记录分页（交接留痕查询） */
  handoverPage(params: { page: number; pageSize: number; lineId?: number }) {
    return request<unknown, EmsPageResult<HandoverRecord>>({
      url: `${EMS_BASE_URL}/handover/page`,
      method: "get",
      params,
    });
  },

  /** EMS-04 导入渠道账单并完成一次匹配 */
  reconcileImport(data: ReconcileImportPayload) {
    return request<unknown, ReconcileBill>({
      url: `${EMS_BASE_URL}/reconcile/import`,
      method: "post",
      data,
    });
  },

  /** EMS-04 对账单分页 */
  reconcileBillPage(params: {
    page: number;
    pageSize: number;
    providerCode?: string;
    billMonth?: string;
    status?: number;
  }) {
    return request<unknown, EmsPageResult<ReconcileBill>>({
      url: `${EMS_BASE_URL}/reconcile/bill/page`,
      method: "get",
      params,
    });
  },

  /** EMS-04 对账单详情（含逐票明细） */
  reconcileBillDetail(billId: string) {
    return request<unknown, ReconcileBillDetail>({
      url: `${EMS_BASE_URL}/reconcile/bill/${billId}`,
      method: "get",
    });
  },

  /** EMS-04 重新匹配 */
  reconcileRerun(billId: string) {
    return request<unknown, ReconcileBill>({
      url: `${EMS_BASE_URL}/reconcile/bill/${billId}/reconcile`,
      method: "post",
    });
  },

  /** EMS-04 处理单条差异（1 已处理 / 2 已忽略） */
  reconcileHandleItem(itemId: string, handleStatus: number, remark?: string) {
    return request<unknown, boolean>({
      url: `${EMS_BASE_URL}/reconcile/item/${itemId}/handle`,
      method: "post",
      params: { handleStatus, remark },
    });
  },

  /** EMS-04 确认对账单（要求差异全部处理完） */
  reconcileConfirm(billId: string) {
    return request<unknown, boolean>({
      url: `${EMS_BASE_URL}/reconcile/bill/${billId}/confirm`,
      method: "post",
    });
  },

  /** EMS-04 结算对账单 */
  reconcileSettle(billId: string) {
    return request<unknown, boolean>({
      url: `${EMS_BASE_URL}/reconcile/bill/${billId}/settle`,
      method: "post",
    });
  },

  /** EMS-04 作废对账单 */
  reconcileVoid(billId: string, reason: string) {
    return request<unknown, boolean>({
      url: `${EMS_BASE_URL}/reconcile/bill/${billId}/void`,
      method: "post",
      params: { reason },
    });
  },
};

export default EmsAPI;
