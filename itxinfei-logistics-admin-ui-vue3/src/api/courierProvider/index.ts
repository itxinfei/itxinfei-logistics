import request from "@/utils/request";

/** 多快递渠道配置（111 §SPEC-2.2） */
export interface CourierProviderRecord {
  /** 雪花 ID，后端已按字符串下发 */
  id: string;
  code: string;
  name: string;
  /** 适配器实现类全限定名（只读，诊断用） */
  adapterClass?: string;
  apiEndpoint?: string;
  /** 凭据引用键名（只读，密钥本体不落库） */
  credentialRef?: string;
  /** 1 启用 / 0 停用（配额用满会被扫描任务自动置 0） */
  enabled: number;
  priority?: number;
  /** 每月调用限额，0 = 不限 */
  monthlyQuota?: number;
  usedQuota?: number;
  /** 预警百分比，如 80 表示用到 80% 告警 */
  alertThreshold?: number;
  /** 适配器是否已在服务端注册（诊断标记，非表字段） */
  implemented?: boolean;
}

/** 可维护字段：code / adapterClass / usedQuota 后端不接受入参 */
export interface CourierProviderUpdateParams {
  id: string;
  name?: string;
  enabled?: number;
  priority?: number;
  monthlyQuota?: number;
  alertThreshold?: number;
}

export type QuotaSeverity = "OK" | "WARN" | "CRITICAL";

export interface QuotaAlert {
  code: string;
  name: string;
  used: number;
  quota: number;
  percent: number;
  severity: QuotaSeverity;
  message: string;
}

export interface QuotaScanResult {
  scanned: number;
  disabled: number;
  alerts: QuotaAlert[];
}

const COURIER_PROVIDER_BASE_URL = "/api/manager/courier-provider-manager";

function list(): Promise<CourierProviderRecord[]> {
  return request<unknown, CourierProviderRecord[]>({
    url: `${COURIER_PROVIDER_BASE_URL}/list`,
    method: "get",
  });
}

function update(data: CourierProviderUpdateParams): Promise<CourierProviderRecord> {
  return request<unknown, CourierProviderRecord>({
    url: `${COURIER_PROVIDER_BASE_URL}/update`,
    method: "post",
    data,
  });
}

function quotaScan(): Promise<QuotaScanResult> {
  return request<unknown, QuotaScanResult>({
    url: `${COURIER_PROVIDER_BASE_URL}/quota-scan`,
    method: "post",
  });
}

const CourierProviderAPI = { list, update, quotaScan };

export default CourierProviderAPI;
