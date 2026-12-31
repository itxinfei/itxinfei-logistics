/* 心飞物流TMS 客户端 · 寄件/运单 API（/web-customer/mailing/**） */
import { request } from '../request/index.js';
import { enqueueOffline } from '../utils/offline'
import { trimQueue } from '../utils/flushQueue'

// 离线兜底（DRV-04）：仅网络层失败入队；业务错误（带 code）不入队，避免恢复后重复提交垃圾
function withOfflineQueue(promise, item) {
  return promise.catch((e) => {
    if (!(e && typeof e.code !== 'undefined')) {
      enqueueOffline(item);
      trimQueue();
    }
    throw e;
  });
}

/** 运费试算 POST /mailing/totalPrice → { amount, priceBasis?, fallbackReason?, priceDetail? }（FEAT-003 回落原因；ORD-03 priceDetail 首重/续重/计价依据明细） */
export const totalPrice = (data) => request({ url: '/web-customer/mailing/totalPrice', method: 'POST', data });

/** 创建寄件 POST /mailing（断网入离线队列，恢复后补传；后端防重保证不重复建单） */
export const createOrder = (data) => withOfflineQueue(
  request({ url: '/web-customer/mailing', method: 'POST', data }),
  {
    id: 'mailing_' + ((data && (data.id || data.orderId)) || Date.now()),
    url: '/web-customer/mailing',
    method: 'POST',
    data,
  }
);

/** 改单 PUT /mailing/{id} */
export const updateOrder = (id, data) => request({ url: `/web-customer/mailing/${id}`, method: 'PUT', data });

/** 支付 PUT /mailing/pay/{id} */
export const pay = (id) => request({ url: `/web-customer/mailing/pay/${id}`, method: 'PUT' });

/** 取消 PUT /mailing/cancel/{id} */
export const cancel = (id) => request({ url: `/web-customer/mailing/cancel/${id}`, method: 'PUT' });

/**
 * 确认已取件（VLG-03） PUT /mailing/{id}/pickup/verify
 * 《108》§3.2.1：客户自取是「取件码 + 收件人手机号后 4 位」双因子，后端缺尾号直接 400，
 * 所以 phoneSuffix 必须一起传，不能只传取件码。
 */
export const pickupVerify = (id, code, phoneSuffix) => request({
  url: `/web-customer/mailing/${id}/pickup/verify`,
  method: 'PUT',
  data: { pickupCode: code || '', phoneSuffix: phoneSuffix || '' },
});

/** 分页 GET /mailing/page 参数 page/pagesize/keyword/mailType(0我寄的1我收的) */
export const page = (params) => request({ url: '/web-customer/mailing/page', data: params });

/** 详情 GET /mailing/detail?id= */
export const detail = (id) => request({ url: '/web-customer/mailing/detail', data: { id } });

/** 时间轴 GET /mailing/route?id= */
export const route = (id) => request({ url: '/web-customer/mailing/route', data: { id } });

/** 计数 GET /mailing/count */
export const count = () => request({ url: '/web-customer/mailing/count' });

/** 状态筛选档位 GET /mailing/status-filters → [{key,label,statusList}] */
export const statusFilters = () => request({ url: '/web-customer/mailing/status-filters' });
