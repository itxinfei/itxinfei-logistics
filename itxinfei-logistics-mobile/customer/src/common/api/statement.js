/**
 * 作者：心飞为你飞
 * 主页：https://gitee.com/itxinfei
 * 仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
 * 描述：对账单 API（FEAT-014）
 */
/* 心飞物流TMS 客户端 · 对账单 API（/web-customer/statement/**，FEAT-014）
 * 归属由服务端解析当前登录会员后注入 customerId，前端不传、也不能改他人账单。 */
import { request } from '../request/index.js';

/** 分页 GET /statement/page 参数 page/pageSize/status/billType/counterparty（customerId 由服务端注入） */
export const page = (params) => request({ url: '/web-customer/statement/page', data: params });

/** 详情 GET /statement/{id} → { bill, settlements, 分项, diff... }（含归属校验） */
export const detail = (id) => request({ url: `/web-customer/statement/${id}` });

/** 在线确认 POST /statement/{id}/confirm（0待确认 → 1已确认） */
export const confirm = (id) => request({ url: `/web-customer/statement/${id}/confirm`, method: 'POST' });

/** 提出异议 POST /statement/{id}/objection?reason=（→ 4争议中，原因必填） */
export const objection = (id, reason) =>
  request({ url: `/web-customer/statement/${id}/objection`, method: 'POST', data: { reason: reason || '' } });

/** 导出 GET /statement/{id}/export → 行数组（首行账单头 + 每结算单明细，差异行带原因标记） */
export const exportRows = (id) => request({ url: `/web-customer/statement/${id}/export` });
