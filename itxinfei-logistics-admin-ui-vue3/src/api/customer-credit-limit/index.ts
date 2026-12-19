import request from "@/utils/request";

const BASE_URL = "/api/manager/customer-credit-limit";

/**
 * 客户授信额度（PAY-004「超授信进 HOLD」配套主数据）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-oms）：
 * - GET  /page                分页（clientId 过滤，含每条已用额度）
 * - GET  /summary             单客户汇总（编辑回显 / 新增时预览）
 * - POST /save                新增
 * - POST /update              修改（不含状态）
 * - POST /status?id&status    启用/冻结（1正常 0冻结）
 * - POST /delete?id           删除（逻辑删除）
 *
 * 口径：已用额度由后端按「未核销未作废的应收账单」实时汇总，前端不自行累加；
 * 未配置额度的客户视为不限额（creditAmount=null）。
 */

/** 额度状态：1正常 0冻结 */
export enum CreditLimitStatus {
  FROZEN = 0,
  NORMAL = 1,
}

/** 额度配置记录（oms CustomerCreditLimit + 实时已用额度） */
export interface CustomerCreditLimitRecord {
  id: string;
  clientId: string;
  /** 授信额度（元）；null 表示未配置 */
  creditAmount: number | null;
  /** 账期（天） */
  termDays?: number | null;
  status: CreditLimitStatus;
  remark?: string | null;
  /** 已用额度（元），后端实时汇总 */
  usedAmount?: number | null;
  createTime?: string | null;
  updateTime?: string | null;
}

/** 额度分页结果（oms Result.data） */
export interface CustomerCreditLimitPageResult {
  items: CustomerCreditLimitRecord[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
}

/** 单客户额度汇总 */
export interface CustomerCreditLimitSummary {
  clientId: string;
  creditAmount: number | null;
  usedAmount: number;
  /** false=未配置额度，视为不限额 */
  configured: boolean;
}

export interface CustomerCreditLimitQuery {
  page: number;
  pageSize: number;
  clientId?: string;
  /** 1正常 0冻结，不传=全部 */
  status?: CreditLimitStatus;
}

const CustomerCreditLimitAPI = {
  /** 分页查询 */
  page(params: CustomerCreditLimitQuery) {
    return request<unknown, CustomerCreditLimitPageResult>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 单客户汇总 */
  summary(clientId: string) {
    return request<unknown, CustomerCreditLimitSummary>({
      url: `${BASE_URL}/summary`,
      method: "get",
      params: { clientId },
    });
  },

  /** 新增（clientId 必填，同租户同客户唯一） */
  save(data: Partial<CustomerCreditLimitRecord>) {
    return request<unknown, unknown>({ url: `${BASE_URL}/save`, method: "post", data });
  },

  /** 修改（id 必填；不含状态） */
  update(data: Partial<CustomerCreditLimitRecord>) {
    return request<unknown, unknown>({ url: `${BASE_URL}/update`, method: "post", data });
  },

  /** 启用/冻结 */
  changeStatus(id: string, status: CreditLimitStatus) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/status`,
      method: "post",
      params: { id, status },
    });
  },

  /** 删除 */
  remove(id: string) {
    return request<unknown, unknown>({ url: `${BASE_URL}/delete`, method: "post", params: { id } });
  },
};

export default CustomerCreditLimitAPI;
