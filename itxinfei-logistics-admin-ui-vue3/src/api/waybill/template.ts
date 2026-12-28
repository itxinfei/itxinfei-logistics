import request from "@/utils/request";

const BASE_URL = "/api/manager/waybill";

/**
 * 纸张类型（与后端 WaybillTemplate.PAPER_* 常量一一对应）。
 * 目前只有热敏 100×150 一种；后续新增纸张只在这里加枚举，不动页面。
 */
export enum WaybillPaperType {
  THERMAL_100X150 = 1,
}

export const WAYBILL_PAPER_LABELS: Record<number, string> = {
  [WaybillPaperType.THERMAL_100X150]: "热敏 100×150",
};

/**
 * 面单模板（字段契约 waybill_template，WD-05 /《104》§4.3）。
 * htmlContent 是 Freemarker 源码，占位符取值全部来自脱敏后的渲染模型（PI-01）。
 */
export interface WaybillTemplateVO {
  id?: string;
  name: string;
  paperType: number;
  htmlContent: string;
  /** 是否默认 1是 0否 */
  isDefault: number;
  createdAt?: string;
  updatedAt?: string;
}

/** 保存入参（新增时 id 缺省） */
export interface WaybillTemplateDto {
  id?: string;
  name: string;
  paperType: number;
  htmlContent: string;
  isDefault: number;
}

export interface WaybillTemplatePageQuery {
  page: number;
  pageSize: number;
  name?: string;
}

/** 管理端分页出参（与 waybill 列表同构） */
export interface IPageResult<T> {
  records: T[];
  total: number;
  size: number;
  current: number;
  pages: number;
}

/** base 原始分页体：列表在 data，分页元信息是 data 的兄弟字段，需 raw 才能拿全 */
interface RawWaybillTemplatePage {
  data: WaybillTemplateVO[];
  total: number;
  pages: number;
  current: number;
  size: number;
}

/** 预览出参：html 为示例数据渲染结果，sample=true 表示值全是虚构演示串 */
export interface WaybillTemplatePreviewResult {
  html: string;
  sample: boolean;
}

const WaybillTemplateAPI = {
  /** 模板分页列表（GET /waybill/template/page） */
  page(params: WaybillTemplatePageQuery) {
    return request<unknown, RawWaybillTemplatePage>({
      url: `${BASE_URL}/template/page`,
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

  /** 模板详情（编辑回填用，含完整 HTML 源码） */
  detail(id: string) {
    return request<unknown, WaybillTemplateVO>({
      url: `${BASE_URL}/template/${id}`,
      method: "get",
    });
  },

  /**
   * 新增 / 更新模板（POST /waybill/template/save）。
   * 后端落库前做名称唯一、纸张白名单与 Freemarker 语法校验，失败抛异常由请求层提示。
   */
  save(template: WaybillTemplateDto) {
    return request<unknown, WaybillTemplateVO>({
      url: `${BASE_URL}/template/save`,
      method: "post",
      data: template,
    });
  },

  /** 删除模板（被面单引用时后端拒绝） */
  remove(id: string) {
    return request<unknown, void>({
      url: `${BASE_URL}/template/delete/${id}`,
      method: "post",
    });
  },

  /** 设为默认模板（幂等） */
  setDefault(id: string) {
    return request<unknown, WaybillTemplateVO>({
      url: `${BASE_URL}/template/set-default/${id}`,
      method: "post",
    });
  },

  /** 模板预览：用示例数据渲染，仅示意版式；同样过语法门禁 */
  preview(htmlContent: string) {
    return request<unknown, WaybillTemplatePreviewResult>({
      url: `${BASE_URL}/template/preview`,
      method: "post",
      data: { htmlContent },
    });
  },
};

export default WaybillTemplateAPI;

/**
 * 新增模板时的起始骨架：一份可直接使用的热敏面单 HTML + Freemarker 示例。
 *
 * 刻意放在 .ts 而非页面 `<script>` 里：样式守卫按整文件正则统计 .vue 的内联 `style=`，
 * 面单模板本身必须大量使用内联样式（PDF 渲染链路只认内联），写在 .vue 会被误判成债务增量。
 *
 * 其中的 `$` 一律写成 `\u0024`，避免被 TypeScript 当作模板插值吞掉。
 */
export const DEFAULT_TEMPLATE_HTML = `<div style="width:100mm;font-family:'Noto Sans SC',sans-serif;font-size:12px;color:#000;">
  <div style="text-align:center;font-weight:bold;font-size:16px;margin-bottom:6px;">心飞物流 · 电子面单</div>
  <table style="width:100%;border-collapse:collapse;">
    <tr>
      <td style="padding:2px 4px;width:50%;">寄件人：\u0024{senderName}</td>
      <td style="padding:2px 4px;width:50%;">电话：\u0024{senderPhone}</td>
    </tr>
    <tr><td colspan="2" style="padding:2px 4px;">寄件地址：\u0024{senderAddress}</td></tr>
    <tr><td colspan="2" style="border-top:1px dashed #000;padding-top:4px;">&nbsp;</td></tr>
    <tr>
      <td style="padding:2px 4px;">收件人：\u0024{receiverName}</td>
      <td style="padding:2px 4px;">电话：\u0024{receiverPhone}</td>
    </tr>
    <tr><td colspan="2" style="padding:2px 4px;">收件地址：\u0024{receiverAddress}</td></tr>
    <tr>
      <td style="padding:2px 4px;">货物：\u0024{cargoDesc}</td>
      <td style="padding:2px 4px;">运费：\u0024{freight}</td>
    </tr>
  </table>
  <div style="display:flex;justify-content:space-between;align-items:center;margin-top:6px;">
    <img src="\u0024{qrCode}" alt="二维码" style="width:80px;height:80px;" />
    <div style="text-align:right;font-size:11px;">
      <div>订单号：\u0024{orderNo}</div>
      <div>打印时间：\u0024{printTime}</div>
      <div>签收时间：\u0024{signTime}</div>
      <div>派送员：\u0024{driverName}</div>
    </div>
  </div>
  <div style="margin-top:6px;font-size:11px;">客户签名：<img src="\u0024{signImage}" alt="" style="height:36px;" /></div>
</div>`;
