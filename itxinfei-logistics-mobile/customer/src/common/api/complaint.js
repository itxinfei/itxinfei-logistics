/* 心飞物流TMS 客户端 · 客服工单 API（/web-customer/complaint/**）
 * 只有「发起」「我的工单」「工单详情」三个动作：受理、定责、赔付、驳回、关闭是客服与运营的事，
 * 货主端出现这些入口等于让当事人自己处理自己的投诉。
 */
import { request } from '../request/index.js'

/** 工单类型（与后端 ComplaintType 枚举名一一对应，不能传中文或小写） */
export const COMPLAINT_TYPES = [
  { value: 'ATTITUDE', label: '服务态度' },
  { value: 'DELAY', label: '时效延误' },
  { value: 'INFO_MISMATCH', label: '信息不符' },
  { value: 'OVERCHARGE', label: '乱收费' },
  { value: 'LOSS', label: '丢件' },
  { value: 'DAMAGE', label: '货物破损' },
  { value: 'OTHER', label: '其他' },
]

export const COMPLAINT_PRIORITIES = [
  { value: 1, label: '紧急' },
  { value: 2, label: '普通' },
  { value: 3, label: '低' },
]

/** 状态文案（《86》§7.3 6 态：1已提交 2已受理 3已定责 4已赔付 5已关闭 6已驳回） */
export const COMPLAINT_STATUS_LABELS = {
  1: '已提交',
  2: '已受理',
  3: '已定责',
  4: '已赔付',
  5: '已关闭',
  6: '已驳回',
}

/** 发起工单 POST /complaint → 有单则后端校验归属，无单投诉 orderId 传空 */
export const createComplaint = (data) =>
  request({ url: '/web-customer/complaint', method: 'POST', data })

/** 我的工单 GET /complaint/my → 按登录用户过滤 */
export const myComplaints = (page = 1, pageSize = 10) =>
  request({
    url: '/web-customer/complaint/my',
    method: 'GET',
    data: { page, pageSize },
  })

/** 工单详情 GET /complaint/{id} → 后端校验仅本人可看 */
export const complaintDetail = (id) =>
  request({ url: `/web-customer/complaint/${id}`, method: 'GET' })

export function complaintTypeLabel(v) {
  const hit = COMPLAINT_TYPES.find((t) => t.value === v)
  return hit ? hit.label : v || ''
}

export function complaintStatusText(s) {
  // 未知/缺失状态不能兜底成「处理中」，否则异常空壳数据会伪装成进行中的工单
  return COMPLAINT_STATUS_LABELS[s] || '—'
}

export function complaintStatusTagType(s) {
  if (s === 3 || s === 4) return 'success'
  if (s === 2) return 'primary'
  if (s === 5 || s === 6) return 'info'
  return 'warning'
}
