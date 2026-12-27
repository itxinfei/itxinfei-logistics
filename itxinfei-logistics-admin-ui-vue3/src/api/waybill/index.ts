import request from "@/utils/request";

const BASE_URL = "/api/manager/waybill";

/**
 * 电子面单打印状态（《104》§4.3，与后端 WaybillRecord.STATUS_* 常量一一对应）。
 * 0 未打印 → 打印动作后置 1 已打印，并把 printCount + 1。
 */
export enum WaybillStatus {
  UNPRINTED = 0,
  PRINTED = 1,
}

export const WAYBILL_STATUS_LABELS: Record<number, string> = {
  [WaybillStatus.UNPRINTED]: "未打印",
  [WaybillStatus.PRINTED]: "已打印",
};

export const WAYBILL_STATUS_OPTIONS: { value: WaybillStatus; label: string }[] = [
  { value: WaybillStatus.UNPRINTED, label: "未打印" },
  { value: WaybillStatus.PRINTED, label: "已打印" },
];

/**
 * 面单记录（字段契约 waybill_record，A-5 /《104》§4.3）。
 * htmlContent 为渲染后的 HTML，**只含脱敏值**（PI-01：姓名隐≥1字、电话隐≥6位、地址隐户室号），
 * 明文只在 oms_order 等源表；列表接口不回传该字段，仅详情返回。
 */
export interface WaybillRecordVO {
  id: string;
  tenantId?: number;
  orderId: number;
  orderNo: string;
  transportOrderNo?: string;
  dispatchTaskId?: number;
  templateId?: number;
  status: WaybillStatus;
  /** MinIO 对象 URL（PDF）；异步生成，可能为空 */
  pdfUrl?: string;
  htmlContent?: string;
  printCount?: number;
  lastPrintAt?: string;
  lastPrintBy?: number;
  /** 签收派送员 userId（非表字段，仅司机端越权校验用） */
  courierId?: number;
  createdAt?: string;
  updatedAt?: string;
}

export interface WaybillPageQuery {
  page: number;
  pageSize: number;
  orderNo?: string;
  status?: WaybillStatus;
}

/** 管理端分页出参（与 complaint 等页面同构，total/pages/current/size 平级） */
export interface IPageResult<T> {
  records: T[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

/** base 原始分页体：列表在 data，分页元信息是 data 的兄弟字段，需 raw 才能拿全 */
interface RawWaybillPage {
  data: WaybillRecordVO[];
  total: number;
  pages: number;
  current: number;
  size: number;
}

const WaybillAPI = {
  /** 面单分页列表（GET /waybill/list） */
  page(params: WaybillPageQuery) {
    return request<unknown, RawWaybillPage>({
      url: `${BASE_URL}/list`,
      method: "get",
      params,
      raw: true,
    }).then((res) => ({
      records: Array.isArray(res?.data) ? res.data : [],
      total: Number(res?.total ?? 0),
      pages: Number(res?.pages ?? 0),
      current: Number(res?.current ?? params.page),
      size: Number(res?.size ?? params.pageSize),
    }));
  },

  /** 面单详情（含脱敏 HTML） */
  detail(id: string) {
    return request<unknown, WaybillRecordVO>({
      url: `${BASE_URL}/${id}`,
      method: "get",
    });
  },

  /**
   * 下载面单 PDF（GET /waybill/{id}/pdf）。
   * 后端把「降级 / 渲染失败」统一成 503 + JSON，空内容不会当成功 PDF 回来；
   * 二进制响应由拦截器整体透传，这里只负责落盘文件名与触发下载。
   */
  async downloadPdf(id: string): Promise<void> {
    // 二进制响应在拦截器里整体透传，res.data 即 Blob
    const res = await request({
      url: `${BASE_URL}/${id}/pdf`,
      method: "get",
      responseType: "blob",
    });
    const blob = new Blob([res.data], { type: "application/pdf" });
    const link = document.createElement("a");
    const objectUrl = window.URL.createObjectURL(blob);
    link.href = objectUrl;
    link.download = `waybill-${id}.pdf`;
    link.click();
    window.URL.revokeObjectURL(objectUrl);
  },

  /** 打印面单（状态置已打印，次数 +1） */
  print(id: string) {
    return request<unknown, WaybillRecordVO>({
      url: `${BASE_URL}/${id}/print`,
      method: "post",
    });
  },

  /** 补打历史面单：按订单主动重生成，幂等（已存在则返回原记录） */
  regenerate(orderId: number | string) {
    return request<unknown, WaybillRecordVO>({
      url: `${BASE_URL}/${orderId}/regenerate`,
      method: "post",
    });
  },
};

export default WaybillAPI;
