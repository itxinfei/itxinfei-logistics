/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：发票 API（批 2.2 客户对账门户）
 */
/* 心飞物流TMS 客户端 · 电子发票 API（/web-customer/invoice/**，P0-6c + 批 2.2）
 * 归属由服务端解析当前登录会员后注入 customerId，前端不传、也不能改他人发票。 */
import { request } from '../request/index.js';

/** 分页 GET /invoice/page 参数 page/pageSize/status（customerId 由服务端注入） */
export const page = (params) => request({ url: '/web-customer/invoice/page', data: params });

/** 详情 GET /invoice/{id}（含归属校验，越权 403） */
export const detail = (id) => request({ url: `/web-customer/invoice/${id}` });

/** 申请开票 POST /invoice/apply（须先拥有该账单）
 *  后端签名是 @RequestParam（与 oms /invoice/apply 一致）：uni.request 的 POST body 不会被
 *  @RequestParam 读取，故参数必须显式拼到 query；data 仅作离线队列留存，不参与解析。 */
export const apply = (payload) => {
  const p = payload || {};
  const query = ['billId=' + encodeURIComponent(p.billId ?? '')];
  if (p.type != null) query.push('type=' + encodeURIComponent(p.type));
  if (p.taxNo) query.push('taxNo=' + encodeURIComponent(p.taxNo));
  if (p.mailAddress) query.push('mailAddress=' + encodeURIComponent(p.mailAddress));
  return request({ url: `/web-customer/invoice/apply?${query.join('&')}`, method: 'POST', data: p });
};
