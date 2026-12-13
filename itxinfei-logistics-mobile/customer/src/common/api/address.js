/* 心飞物流TMS 客户端 · 地址簿 API（/web-customer/address/**）
   注意：本模块分页参数是 pageSize（驼峰大写S），其余接口是 pagesize（全小写） */
import { request } from '../request/index.js';
import { enqueueOffline } from '../utils/offline'
import { trimQueue } from '../utils/flushQueue'

// 离线兜底（DRV-04）：仅网络层失败入队；业务错误（带 code）不入队
function withOfflineQueue(promise, item) {
  return promise.catch((e) => {
    if (!(e && typeof e.code !== 'undefined')) {
      enqueueOffline(item);
      trimQueue();
    }
    throw e;
  });
}

/** 分页 GET /address/page?page=&pageSize=&keyword= */
export const page = (params) => request({ url: '/web-customer/address/page', data: params });

/** 新增 POST /address（断网入离线队列） */
export const save = (data) => withOfflineQueue(
  request({ url: '/web-customer/address', method: 'POST', data }),
  {
    id: 'address_save_' + ((data && data.id) || Date.now()),
    url: '/web-customer/address',
    method: 'POST',
    data,
  }
);

/** 更新 PUT /address/{id}（断网入离线队列） */
export const update = (id, data) => withOfflineQueue(
  request({ url: `/web-customer/address/${id}`, method: 'PUT', data }),
  {
    id: 'address_update_' + id,
    url: `/web-customer/address/${id}`,
    method: 'PUT',
    data,
  }
);

/** 删除 DELETE /address/{id} */
export const remove = (id) => request({ url: `/web-customer/address/${id}`, method: 'DELETE' });

/** 详情 GET /address/detail/{id} */
export const detail = (id) => request({ url: `/web-customer/address/detail/${id}` });
