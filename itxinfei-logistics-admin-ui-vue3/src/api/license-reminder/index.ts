import request from "@/utils/request";

const BASE_URL = "/api/manager/license-reminder";

/**
 * 证照到期提醒（CMP-01，见《81-CMP 合规实施任务卡》T4）
 *
 * 经网关 /api/manager 前缀访问 itxinfei-logistics-web-manager（薄转发 itxinfei-logistics-base）：
 * - GET  /license-reminder/page        分页（sourceType/licenseType/level/status/ownerId 过滤）
 * - PUT  /license-reminder/{id}/deal   处理（body 可带 newDueDate 登记新到期日自动消警）
 */

/** 来源：1 车辆 / 2 司机 / 3 维保 / 4 保险 / 5 承运商 */
export enum ReminderSource {
  /** 车辆 */
  VEHICLE = 1,
  /** 司机 */
  DRIVER = 2,
  /** 车辆维保 */
  MAINTENANCE = 3,
  /** 车辆保险 */
  INSURANCE = 4,
  /** 承运商道路运输许可证（CAP-01） */
  CARRIER = 5,
}

export const REMINDER_SOURCE_LABELS: Record<number, string> = {
  [ReminderSource.VEHICLE]: "车辆",
  [ReminderSource.DRIVER]: "司机",
  [ReminderSource.MAINTENANCE]: "维保",
  [ReminderSource.INSURANCE]: "保险",
  [ReminderSource.CARRIER]: "承运商",
};

/** 预警档位：0 已过期 / 7 / 15 / 30 */
export enum ReminderLevel {
  /** 已过期 */
  EXPIRED = 0,
  /** 7 天内 */
  D7 = 7,
  /** 15 天内 */
  D15 = 15,
  /** 30 天内 */
  D30 = 30,
}

export const REMINDER_LEVEL_LABELS: Record<number, string> = {
  [ReminderLevel.EXPIRED]: "已过期",
  [ReminderLevel.D7]: "7 天内",
  [ReminderLevel.D15]: "15 天内",
  [ReminderLevel.D30]: "30 天内",
};

/** 状态：0 待处理 / 1 已提醒 / 2 已处理 */
export enum ReminderStatus {
  /** 待处理 */
  PENDING = 0,
  /** 已提醒 */
  REMINDED = 1,
  /** 已处理 */
  HANDLED = 2,
}

export const REMINDER_STATUS_LABELS: Record<number, string> = {
  [ReminderStatus.PENDING]: "待处理",
  [ReminderStatus.REMINDED]: "已提醒",
  [ReminderStatus.HANDLED]: "已处理",
};

/** 证照类型（后端扫描写入的字面量，禁随意扩展；后三项来自维保/保险/承运商登记） */
export const LICENSE_TYPES = [
  "行驶证",
  "检验有效期",
  "强制报废",
  "道路运输证",
  "驾驶证",
  "从业资格证",
  "维保到期",
  "保险到期",
  "道路运输许可证",
] as const;

/** 证照到期提醒记录（base XfLicenseReminder 直出，ID 为 String） */
export interface LicenseReminderRecord {
  id: string;
  sourceType: number;
  licenseType: string;
  licenseId: string;
  ownerId: string;
  ownerName?: string | null;
  dueDate: string;
  level: number;
  status: number;
  /** 剩余天数，负数=已过期，服务端实时计算 */
  remainingDays: number;
  remindTime?: string | null;
  handleBy?: string | null;
  handleTime?: string | null;
  handleRemark?: string | null;
}

/** 分页查询条件 */
export interface LicenseReminderQuery {
  page: number;
  pageSize: number;
  sourceType?: number;
  licenseType?: string;
  level?: number;
  status?: number;
  ownerId?: string;
}

export interface LicenseReminderPageResult {
  items: LicenseReminderRecord[];
  counts: number;
  page: number;
  pagesize: number;
  pages: number;
}

/** 处理请求体 */
export interface LicenseReminderDealBody {
  /** 备注 */
  remark?: string;
  /** 新到期日（换证后登记，yyyy-MM-dd）；为空则仅标记已处理 */
  newDueDate?: string;
}

const LicenseReminderAPI = {
  /** 分页查询 */
  page(params: LicenseReminderQuery) {
    return request<unknown, LicenseReminderPageResult>({
      url: `${BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 处理提醒（登记新到期日自动消警） */
  deal(id: string, data: LicenseReminderDealBody) {
    return request<unknown, unknown>({
      url: `${BASE_URL}/${id}/deal`,
      method: "put",
      data,
    });
  },
};

export default LicenseReminderAPI;
