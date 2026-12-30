import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const BASE_URL = "/api/manager/freight-bill";

/**
 * 运费账单（对账）—— P0-6b 应收对账闭环
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - GET  /freight-bill/page           分页（billNo/customerId/status 过滤）
 * - POST /freight-bill/generate       生成账单（归集应收结算单）
 * - GET  /freight-bill/{id}           对账视图（账单头+结算单列表+差异标记）
 * - POST /freight-bill/{id}/confirm   确认（0→1，结算单联动）
 * - POST /freight-bill/{id}/write-off 核销（1→2，结算单联动）
 * - POST /freight-bill/{id}/void      作废（→3，需财务主管权限，原因必填，释放其下结算单）
 * - POST /freight-bill/{id}/dispute   转争议（→4，原因必填，不进核销统计）
 * - POST /freight-bill/{id}/resolve-dispute 解除争议（4→1）
 *
 * 权限码：finance:freight-bill:page|detail|generate|confirm|write-off|void|dispute|lock
 *
 * 月结锁定与反锁（《139》D-71② A 钱路闭环）：
 * - POST /freight-bill/{id}/lock   锁定（仅已确认，独立标志位，可反复锁/解）
 * - POST /freight-bill/{id}/unlock 反锁（原因必填，留痕操作人/时间）
 * 权限码：finance:freight-bill:lock；锁定后核销/作废/争议/差异标记后端一律拒绝。
 */

/** 账单状态（后端 FreightBill 常量口径，禁硬编码扩展） */
export enum FreightBillStatus {
  /** 待确认 */
  PENDING = 0,
  /** 已确认 */
  CONFIRMED = 1,
  /** 已核销 */
  WRITTEN_OFF = 2,
  /** 已作废（终态，不进应收统计） */
  VOIDED = 3,
  /** 争议中（暂停流转，不进核销统计） */
  DISPUTED = 4,
}

export const FREIGHT_BILL_STATUS_LABELS: Record<number, string> = {
  [FreightBillStatus.PENDING]: "待确认",
  [FreightBillStatus.CONFIRMED]: "已确认",
  [FreightBillStatus.WRITTEN_OFF]: "已核销",
  [FreightBillStatus.VOIDED]: "已作废",
  [FreightBillStatus.DISPUTED]: "争议中",
};

/** 结算单状态（后端 SettlementOrder 常量口径） */
export const SETTLEMENT_STATUS_LABELS: Record<number, string> = {
  0: "待对账",
  1: "已对账",
  2: "已结算",
};

/** 运费账单记录（oms FreightBill 实体直出） */
export interface FreightBillRecord {
  id: string;
  billNo: string;
  /** 账单类型：RECEIVABLE 应收（本期唯一值，预留应付/调整单） */
  billType?: string;
  /** 对手方名称快照（客户名；生成时由管理端带入，缺省=customerId） */
  counterparty?: string;
  /** 客户id（对齐结算单 settle_object_id，散客=GUEST） */
  customerId: string;
  periodStart: string;
  periodEnd: string;
  /** 付款到期日（= 账期结束 + finance.bill.due-days，默认 30 天） */
  dueDate?: string;
  /** 归集结算单条数 */
  orderCount: number;
  /**
   * 应收总额（FEAT-014 拍板 A：= 基础运费 + 取件费 + 派送费 + 增值/其他；
   * 出账时按账单快照固化，不随后续附加费变动而变）
   */
  totalAmount: number;
  /** 基础运费分项（Σ归集结算单 receivable_amount） */
  freightAmount?: number;
  /** 取件费分项（Σ oms_order_fee fee_code=PICKUP） */
  pickupAmount?: number;
  /** 派送费分项（Σ oms_order_fee fee_code=DELIVERY） */
  deliveryAmount?: number;
  /** 增值/其他分项（Σ oms_order_fee 其余 fee_code） */
  valueAddedAmount?: number;
  status: FreightBillStatus;
  remark?: string;
  /** 差异原因枚举（FreightBillDiffReason，人工标记） */
  diffReason?: string;
  /** 差异补充说明（人工填写，最多 200 字） */
  diffNote?: string;
  /** 作废操作人id / 时间 / 原因（status=3 时必填项） */
  voidBy?: string;
  voidTime?: string;
  voidReason?: string;
  /** 争议原因（status=4 时必填项） */
  disputeReason?: string;
  /**
   * 月结锁定标志（《139》D-71② A 钱路闭环，m1=独立标志位）：与 status 正交，可反复锁/解。
   * 锁定后核销/作废/争议/解除争议/差异标记一律拒绝（后端 400「账单已锁定，请先反锁」）。
   */
  lockStatus?: number;
  /** 锁操作人id / 时间 */
  lockBy?: string;
  lockTime?: string;
  /** 反锁操作人id / 时间 / 原因（反锁必填原因） */
  unlockBy?: string;
  unlockTime?: string;
  unlockReason?: string;
  createTime?: string;
}

/** 月结锁定状态（后端 FreightBill.LOCK_STATUS_* 口径） */
export enum FreightBillLockStatus {
  /** 未锁定 */
  UNLOCKED = 0,
  /** 已锁定（已关账） */
  LOCKED = 1,
}

export const FREIGHT_BILL_LOCK_LABELS: Record<number, string> = {
  [FreightBillLockStatus.UNLOCKED]: "未锁",
  [FreightBillLockStatus.LOCKED]: "已锁",
};

/** 归集的应收结算单（oms SettlementOrder 实体直出，节选对账所需字段） */
export interface SettlementOrderRecord {
  id: string;
  settlementNo: string;
  orderId: number;
  settleObjectType: number;
  settleObjectId: string;
  receivableAmount: number;
  status: number;
  createTime?: string;
}

/**
 * 订单计价依据快照（FEAT-003，oms_order 直出，按结算单归集）
 *
 * priceBasis：AGREEMENT=客户价格协议价 / RULE=默认规则引擎 / null=历史单据未知
 */
export interface PriceSourceRecord {
  orderId: number;
  orderNo?: string;
  amount?: number;
  priceBasis?: string | null;
  hitAgreementId?: number | null;
  ruleVersion?: string | null;
  fallbackReason?: string | null;
}

/** 计价依据标签（与后端 Order.PRICE_BASIS_* 同口径） */
export const PRICE_BASIS_LABELS: Record<string, string> = {
  AGREEMENT: "协议价",
  RULE: "标准规则",
};

/** 协议回落原因标签（与后端 Order.FALLBACK_* 同口径；null/空=未回落） */
export const FALLBACK_REASON_LABELS: Record<string, string> = {
  AGREEMENT_NOT_MATCHED: "客户协议未生效或已过期",
  AGREEMENT_ERROR: "协议匹配异常",
};

/** 对账视图（itxinfei-logistics-oms reconcile 返回结构） */
export interface ReconcileView {  bill: FreightBillRecord;
  settlements: SettlementOrderRecord[];
  /** Σ结算单应收 */
  sumReceivable: number;
  /** 四个分项快照（与 bill 同值，单独下发便于前端不必重算） */
  freightAmount?: number;
  pickupAmount?: number;
  deliveryAmount?: number;
  valueAddedAmount?: number;
  /** 附加费快照合计（pickup+delivery+valueAdded） */
  surchargeSnapshot?: number;
  /** 附加费当前实时合计（出账后补录/调整会与之不符） */
  surchargeCurrent?: number;
  /** 附加费快照与当前不一致 → 账单金额可能需人工核对 */
  surchargeChanged?: boolean;
  /** 差异 = 账单总额 - Σ应收 - 当前附加费（0 为平；非 0 只展示，需人工标记原因） */
  diff: number;
  /**
   * 赔付抵扣（《79》卡 B ⑤，只读展示）：按订单ID归集的已赔付金额，键是订单ID字符串。
   * 不参与结算金额与 diff 计算，仅在对账明细里提示"这笔客户还有赔付在走"。
   */
  claimDeductByOrder?: Record<string, number>;
  /** 本账单赔付抵扣合计（与 claimDeductByOrder 同源） */
  claimDeductTotal?: number;
  /**
   * 各订单计价依据快照（FEAT-003，按结算单归集，顺序与 settlements 对应）：
   * 用于对账时回答"这单按协议价还是标准规则算的、命中哪版规则"
   */
  priceSources?: PriceSourceRecord[];
}

/** 对账单导出行（oms exportRows：首行账单头 + 每张结算单一行；键即列白名单，值为字符串） */
export type StatementRow = Record<string, string>;

/** 对账单导出列白名单（与后端 STATEMENT_EXPORT_COLUMNS 一致，顺序即导出顺序） */
export const STATEMENT_EXPORT_COLUMNS = [
  "行类型",
  "账单号",
  "结算单号",
  "订单id",
  "账期起",
  "账期止",
  "基础运费(元)",
  "取件费(元)",
  "派送费(元)",
  "增值/其他(元)",
  "应收合计(元)",
  "状态",
  "差异(元)",
  "差异原因",
  "差异说明",
] as const;

export interface FreightBillQuery {
  page: number;
  pageSize: number;
  billNo?: string;
  customerId?: string;
  status?: number;
  /** 账单类型：RECEIVABLE（本期唯一值） */
  billType?: string;
  /** 对手方名称（模糊） */
  counterparty?: string;
}

/** 差异原因枚举（后端 FreightBillDiffReason，白名单，禁自由文本） */
export const DIFF_REASON_LABELS: Record<string, string> = {
  PAYABLE_MISSING: "应付未归集",
  PAYABLE_UNCONFIRMED: "应付未确认",
  CLAIM_OPEN: "理赔未结案",
  PRICE_DIFF: "单价口径差异",
  OTHER: "其他",
};

/**
 * 账期毛利口径对账（《79》卡 D ②，2026-12-15 拍板口径）
 *
 * 注意 payable / compensation 是**账期全租户口径**（应付只挂承运商与运输任务，没有客户字段），
 * grossProfit 是账期经营指标，不是"客户账单 vs 结算单"的对账差异（那是 ReconcileView.diff）。
 */
export interface FreightBillDiffView {
  bill: FreightBillRecord;
  receivable: number;
  payable: number;
  /** 应付中尚未确认的部分（暂估成本） */
  payableUnconfirmed: number;
  payableCount: number;
  compensation: number;
  compensationCount: number;
  grossProfit: number;
  /** 差额率 = grossProfit / receivable（小数，0.02 = 2%） */
  ratio: number;
  threshold: number;
  overThreshold: boolean;
  diffReason?: string;
  diffNote?: string;
  /** 后端下发的口径声明，前端原样展示，避免被读成对账差异 */
  scopeNote: string;
}

const FreightBillAPI = {
  /** 分页查询 */
  page(params: FreightBillQuery) {
    return request<unknown, IPageResult<FreightBillRecord>>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /**
   * 生成账单（归集该客户该账期应收结算单）
   *
   * counterparty 可选：账单「对手方」名称快照。不传时由 oms 回落 customerId；
   * 管理端拿到会员名后一并带上，客户端账单与导出更好读（FEAT-014）。
   */
  generate(customerId: string, periodStart: string, periodEnd: string, counterparty?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/generate`,
      method: "post",
      params: { customerId, periodStart, periodEnd, counterparty },
    });
  },

  /** 对账单导出行（GET /statement/{id}/export，列白名单 + 差异行原因标记） */
  statementExport(id: string) {
    return request<unknown, StatementRow[]>({
      url: `/api/manager/statement/${id}/export`,
      method: "get",
    });
  },

  /** 对账视图 */
  reconcile(id: string) {
    return request<unknown, ReconcileView>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  /** 确认账单（0→1） */
  confirm(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/confirm`,
      method: "post",
    });
  },

  /** 核销账单（1→2） */
  writeOff(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/write-off`,
      method: "post",
    });
  },

  /** 作废账单（→3，原因必填；需财务主管权限） */
  voidBill(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/void`,
      method: "post",
      params: { reason },
    });
  },

  /** 转争议（→4，原因必填） */
  dispute(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/dispute`,
      method: "post",
      params: { reason },
    });
  },

  /** 解除争议（4→1） */
  resolveDispute(id: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/resolve-dispute`,
      method: "post",
    });
  },

  /** 账期毛利口径对账（应收−应付−赔付） */
  diff(id: string) {
    return request<unknown, FreightBillDiffView>({
      url: `${BASE_URL}/${id}/diff`,
      method: "get",
    });
  },

  /** 标记差异原因（枚举白名单 + 说明） */
  markDiffReason(id: string, reason: string, note?: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/diff-reason`,
      method: "post",
      params: { reason, note },
    });
  },

  /**
   * 月结锁定（仅已确认账单可锁；CAS 防并发，重复锁返回 409「账单状态已变更，请刷新重试」）。
   * 锁定不产生任何资金动作，只是内部关账闸口。
   */
  lock(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/${id}/lock`, method: "post" });
  },

  /** 反锁（必填原因，后端留痕操作人/时间；未锁定时返回 400「账单未锁定，无需反锁」） */
  unlock(id: string, reason: string) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/unlock`,
      method: "post",
      params: { reason },
    });
  },
};

export default FreightBillAPI;
