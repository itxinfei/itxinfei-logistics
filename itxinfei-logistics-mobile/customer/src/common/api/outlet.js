/* 心飞物流TMS 客户端 · 自提到件 API（/web-customer/outlet/**，《108》§4.2 A-6） */
import { request } from '../request/index.js';

/**
 * 我的到件分页 GET /outlet/arrivals
 *
 * 服务端按登录会员过滤（2026-12-31 订正：不再按网点返回全网点到件），
 * 前端不传会员号、不传网点 id。
 * @param {Object} params { statusList?: '8,9' | '10', page?, pagesize? }
 *   待取件 = 8/9（自提点入库后订单状态不推进，见 oms markPickupArrive），已取件 = 10。
 */
export const arrivals = (params) => request({ url: '/web-customer/outlet/arrivals', data: params });

/**
 * 附近自提点 GET /outlet/nearby（《55》§6.20 VLG-02）
 *
 * web-customer BFF 透传 auth /outlet/nearby；半径 km 缺省 5，最多 20 条，按距离升序。
 * @param {Object} params { latitude, longitude, radiusKm? }
 */
export const nearby = (params) =>
  request({ url: '/web-customer/outlet/nearby', data: params });
