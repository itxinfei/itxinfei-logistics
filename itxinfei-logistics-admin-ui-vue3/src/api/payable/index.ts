import request from "@/utils/request";

/**
 * 承运商应付（《79》卡 D ①）
 *
 * 数据来源：干线运输任务交付完成后，车辆挂靠的外协承运商按趟自动生成一条应付；
 * 状态 0待确认 → 1已确认 → 2已核销（枚举真源《07》§11.3）。
 * 后端 /api/manager/payable/**（web-manager 薄转发 oms）。
 */
const PAYABLE_BASE_URL = "/api/manager/payable";

/** 应付状态：0待确认 1已确认 2已核销 */
export const PayableStatus = {
  PENDING: 0,
  CONFIRMED: 1,
  WRITTEN_OFF: 2,
} as const;

export const PAYABLE_STATUS_LABELS: Record<number, string> = {
  0: "待确认",
  1: "已确认",
  2: "已核销",
};

export interface CarrierPayableRecord {
  id: string;
  payableNo: string;
  /** 干线运输任务 id（work_task_transport.id） */
  tranOrderId: string;
  carrierId: string;
  truckId?: string;
  amount: number;
  /** CONFIG_FIXED=配置固定价(过渡) / RATE_CARD=费率卡 */
  priceSource: string;
  status: number;
  billId?: string;
  confirmBy?: string;
  confirmTime?: string;
  writeOffBy?: string;
  writeOffTime?: string;
  remark?: string;
  createTime?: string;
}

export interface PayablePageQuery {
  page?: number;
  pageSize?: number;
  payableNo?: string;
  carrierId?: string;
  status?: number;
}

/** 承运商月结对账单汇总（《79》卡 D ④，后端实时聚合，不落账单头） */
export interface PayableMonthlySummary {
  carrierId: string;
  /** yyyy-MM */
  month: string;
  payableCount: number;
  totalAmount: number;
  pendingCount: number;
  pendingAmount: number;
  confirmedCount: number;
  confirmedAmount: number;
  writtenOffCount: number;
  writtenOffAmount: number;
  /** 未确认金额 = 待确认金额，与承运商谈判的第一块 */
  unconfirmedAmount: number;
  items: CarrierPayableRecord[];
}

const PayableAPI = {
  /**
   * 应付分页
   *
   * 返回体是 MyBatis-Plus 的 IPage（records / total），与财务域其余分页接口
   * （freight-bill、invoice、fee-item、driver-settlement）同口径，不是 PageResponse 的 items / counts。
   */
  page(params: PayablePageQuery) {
    return request<unknown, { records: CarrierPayableRecord[]; total: number }>({
      url: `${PAYABLE_BASE_URL}/page`,
      method: "get",
      params,
    });
  },

  /** 确认（0→1），remark 记差异说明 */
  confirm(id: string, remark?: string) {
    return request({ url: `${PAYABLE_BASE_URL}/${id}/confirm`, method: "post", params: { remark } });
  },

  /** 核销（1→2） */
  writeOff(id: string) {
    return request({ url: `${PAYABLE_BASE_URL}/${id}/write-off`, method: "post" });
  },

  /** 承运商月结对账单汇总（carrierId 必填，month 为 yyyy-MM，空取当月） */
  monthlySummary(carrierId: string, month?: string) {
    return request<unknown, PayableMonthlySummary>({
      url: `${PAYABLE_BASE_URL}/monthly-summary`,
      method: "get",
      params: { carrierId, month },
    });
  },

  /** 月结对账单导出：列由后端白名单决定，后端同步写导出留痕 */
  monthlyExport(carrierId: string, month?: string) {
    return request<unknown, Record<string, string>[]>({
      url: `${PAYABLE_BASE_URL}/monthly-export`,
      method: "get",
      params: { carrierId, month },
    });
  },
};

export default PayableAPI;
