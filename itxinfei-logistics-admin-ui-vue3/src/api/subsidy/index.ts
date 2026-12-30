import request from "@/utils/request";
import type { IPageResult } from "@/api/order-exception";

const RULE_BASE_URL = "/api/manager/subsidy/rules";
const SETTLEMENT_BASE_URL = "/api/manager/settlement/subsidy";

/**
 * 村级按件补贴（111《111》§SPEC-3.3）
 *
 * 规则经网关 /api/manager/subsidy/rules 访问 web-manager（薄转发 itxinfei-logistics-work）：
 * - POST   /page            规则分页（name/stationLevel/orgType/enabled 过滤）
 * - GET    /all             全部规则（下拉用，量小）
 * - GET    /{id}            规则详情
 * - POST   （空路径）        保存（id 空=新增、非空=更新）
 * - DELETE /{id}            删除
 *
 * 月结经网关 /api/manager/settlement/subsidy：
 * - POST /calculate         月结计算/重算（month 缺省=上一自然月，yyyy-MM）
 * - POST /page              结算单分页（settleNo/orgId/ruleId/status/statMonth 过滤）
 * - GET  /{id}              结算单详情（头+派件明细）
 * - POST /{id}/approve      审核（0→1，备注选填）
 *
 * 权限码（具体码禁通配，与后端 @SaCheckPermission 逐字一致）：
 * finance:subsidy:rule:page|list|detail|save|remove
 * finance:subsidy:settlement:calculate|page|detail|approve
 */

/** 补贴类型（《07》§11.13；本期只启用按件） */
export const SUBSIDY_TYPE_LABELS: Record<number, string> = {
  1: "按件",
  2: "按重",
  3: "按里程",
  4: "包干",
};

/** 本期可选的补贴类型（其余为远期预留枚举，后端不参与计算） */
export const SUBSIDY_TYPE_ENABLED_VALUES = [1];

/** 适用层级（对齐 sys_org.level） */
export const STATION_LEVEL_LABELS: Record<number, string> = {
  0: "全部层级",
  1: "县级",
  2: "镇级",
  3: "村级",
};

/** 适用经营性质（对齐 sys_org.biz_mode） */
export const SUBSIDY_ORG_TYPE_LABELS: Record<number, string> = {
  0: "全部性质",
  1: "自营网点",
  2: "加盟网点",
  3: "合作自提点",
  4: "自提柜",
  5: "快递代收点",
};

/** 月结单状态（subsidy_settlement.status） */
export enum SubsidySettlementStatus {
  /** 待审 */
  PENDING = 0,
  /** 已审 */
  AUDITED = 1,
}

export const SUBSIDY_SETTLEMENT_STATUS_LABELS: Record<number, string> = {
  [SubsidySettlementStatus.PENDING]: "待审",
  [SubsidySettlementStatus.AUDITED]: "已审",
};

/** 补贴规则 */
export interface SubsidyRuleRecord {
  id: string;
  name: string;
  /** 1按件 2按重 3按里程 4包干；本期只启用 1 */
  subsidyType: number;
  amount: number;
  currency?: string;
  /** 月度最低妥投件数门槛，低于不出结算单；空=不限 */
  minCount?: number | null;
  /** 0全部 1县 2镇 3村 */
  stationLevel?: number;
  /** 0全部 1~5 对齐 sys_org.biz_mode */
  orgType?: number;
  effectiveFrom: string;
  effectiveTo?: string | null;
  enabled?: number;
  remark?: string;
  createTime?: string;
}

export interface SubsidyRuleQuery {
  page: number;
  pageSize: number;
  name?: string;
  stationLevel?: number;
  orgType?: number;
  enabled?: number;
}

/** 规则保存入参（id 空=新增） */
export interface SubsidyRuleSavePayload {
  id?: string;
  name: string;
  subsidyType: number;
  amount: number;
  currency?: string;
  minCount?: number | null;
  stationLevel?: number;
  orgType?: number;
  effectiveFrom: string;
  effectiveTo?: string | null;
  enabled?: number;
  remark?: string;
}

/** 补贴月结单头 */
export interface SubsidySettlementRecord {
  id: string;
  /** 结算单号 BT+yyyyMM+序号 */
  settleNo: string;
  orgId: string;
  /** 网点名（web-manager 装配，兜底"网点#id"） */
  orgName?: string;
  ruleId: string;
  /** 规则名（web-manager 装配，兜底"规则#id"） */
  ruleName?: string;
  /** 账期 yyyy-MM */
  statMonth: string;
  /** 当月妥投件数 */
  pieceCount: number;
  /** 单件金额快照 */
  unitAmount: number;
  /** 补贴金额 */
  amount: number;
  status: SubsidySettlementStatus;
  auditRemark?: string;
  remark?: string;
  createTime?: string;
}

/** 月结派件明细 */
export interface SubsidySettlementDetailRecord {
  id: string;
  settlementId: string;
  pickupDispatchTaskId: string;
  orderId: string;
  signTime?: string;
}

export interface SubsidySettlementQuery {
  page: number;
  pageSize: number;
  settleNo?: string;
  orgId?: string;
  ruleId?: string;
  status?: number;
  statMonth?: string;
}

/** 月结计算返回摘要 */
export interface SubsidyCalculateSummary {
  month: string;
  /** 候选网点数 */
  orgTotal: number;
  /** 出结算单数 */
  settledCount: number;
  /** 未达门槛跳过数 */
  belowThresholdCount: number;
  /** 无命中规则跳过数 */
  noRuleCount: number;
  /** 已审跳过数 */
  skippedAuditedCount: number;
  totalAmount: number;
}

const SubsidyRuleAPI = {
  /** 规则分页 */
  page(params: SubsidyRuleQuery) {
    return request<unknown, IPageResult<SubsidyRuleRecord>>({
      url: `${RULE_BASE_URL}/page`,
      method: "post",
      params,
    });
  },

  /** 全部规则（下拉） */
  all() {
    return request<unknown, SubsidyRuleRecord[]>({
      url: `${RULE_BASE_URL}/all`,
      method: "get",
    });
  },

  /** 规则详情 */
  detail(id: string) {
    return request<unknown, SubsidyRuleRecord>({
      url: `${RULE_BASE_URL}/${id}`,
      method: "get",
    });
  },

  /** 保存（id 空=新增、非空=更新；互斥校验在 work 服务层） */
  save(data: SubsidyRuleSavePayload) {
    return request<unknown, SubsidyRuleRecord>({
      url: RULE_BASE_URL,
      method: "post",
      data,
    });
  },

  /** 删除规则 */
  remove(id: string) {
    return request<unknown, unknown>({
      url: `${RULE_BASE_URL}/${id}`,
      method: "delete",
    });
  },
};

const SubsidySettlementAPI = {
  /** 月结计算/重算（month 缺省=上一自然月） */
  calculate(month?: string) {
    return request<unknown, SubsidyCalculateSummary>({
      url: `${SETTLEMENT_BASE_URL}/calculate`,
      method: "post",
      params: { month: month || undefined },
    });
  },

  /** 结算单分页 */
  page(params: SubsidySettlementQuery) {
    return request<unknown, IPageResult<SubsidySettlementRecord>>({
      url: `${SETTLEMENT_BASE_URL}/page`,
      method: "post",
      params,
    });
  },

  /** 结算单详情（头+派件明细） */
  detail(id: string) {
    return request<unknown, { settlement: SubsidySettlementRecord; details: SubsidySettlementDetailRecord[] }>({
      url: `${SETTLEMENT_BASE_URL}/${id}`,
      method: "get",
    });
  },

  /** 审核（0→1） */
  approve(id: string, auditRemark?: string) {
    return request<unknown, unknown>({
      url: `${SETTLEMENT_BASE_URL}/${id}/approve`,
      method: "post",
      params: { auditRemark: auditRemark?.trim() || undefined },
    });
  },
};

export { SubsidyRuleAPI, SubsidySettlementAPI };
export default SubsidyRuleAPI;
