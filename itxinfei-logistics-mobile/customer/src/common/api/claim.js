/* 心飞物流TMS 客户端 · 异常理赔 API（/web-customer/claim/**）
 * 只有「发起」和「查本单进度」两个动作：定责、赔付、撤销是客服与财务的事，
 * 货主端出现这些入口等于让当事人自己判自己赢。
 */
import { request } from '../request/index.js'

/** 异常类型（与后端 ExceptionClaimType 枚举名一一对应，不能传中文或小写） */
export const CLAIM_TYPES = [
  { value: 'GOODS_DAMAGED', label: '货物破损' },
  { value: 'CARGO_LOSS', label: '货物丢失' },
  { value: 'REJECTED', label: '收货方拒收' },
  { value: 'ADDRESS_ERROR', label: '地址错误' },
  { value: 'DELAY', label: '运输延误' },
  { value: 'VEHICLE_BREAKDOWN', label: '车辆故障' },
  { value: 'OTHER', label: '其他问题' },
]

/** 发起理赔 POST /claim → 后端做订单归属校验，非本人订单直接 403 */
export const registerClaim = (data) =>
  request({ url: '/web-customer/claim', method: 'POST', data })

/** 查本单理赔进度 GET /claim/by-order → 同样先校验订单归属 */
export const claimByOrder = (orderId, page = 1, pageSize = 10) =>
  request({
    url: '/web-customer/claim/by-order',
    method: 'GET',
    data: { orderId, page, pageSize },
  })
