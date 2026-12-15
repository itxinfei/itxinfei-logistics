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

const PayableAPI = {
  /** 应付分页 */
  page(params: PayablePageQuery) {
    return request<unknown, { items: CarrierPayableRecord[]; counts: number }>({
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
};

export default PayableAPI;
