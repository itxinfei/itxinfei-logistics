/* 心飞物流TMS 客户端 · 电子面单 API（/web-customer/waybill/**，A-5 /《104》）
 * 客户端只有「查看本人订单面单」一个动作：打印与补打是快递员 / 管理端的事，
 * 货主端出现打印入口等于让收件人自己改派签收记录。
 */
import { request } from '../request/index.js'

/** 打印状态（与后端 WaybillRecord.STATUS_* 一致） */
export const WAYBILL_STATUS_LABELS = {
  0: '未打印',
  1: '已打印',
}

/**
 * 查看本人订单的电子面单 GET /web-customer/waybill/{orderId}
 * 归属校验在后端 OrderAccess.requireOwned：非本人订单直接 403。
 * 返回记录只含脱敏值（PI-01），无面单时为 null。
 */
export const waybillDetail = (orderId) =>
  request({ url: `/web-customer/waybill/${orderId}`, method: 'GET' })

export function waybillStatusText(s) {
  // 未知/缺失状态不能兜底成「已打印」，否则异常空壳数据会伪装成完成态
  return WAYBILL_STATUS_LABELS[s] || '—'
}

export function waybillStatusTagType(s) {
  if (s === 1) return 'success'
  if (s === 0) return 'warning'
  return 'info'
}
