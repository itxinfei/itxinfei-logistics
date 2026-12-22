/* 心飞物流TMS 客户端 · 客服工单 API（/web-customer/complaint/**）
 * 只有「发起」和「我的工单」两个动作：受理、定责、关闭、取消是客服与运营的事，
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

/** 状态文案（与后端 ComplaintStatus 对齐：1待受理 2处理中 3已解决 4已关闭 5已取消） */
export const COMPLAINT_STATUS_LABELS = {
  1: '待受理',
  2: '处理中',
  3: '已解决',
  4: '已关闭',
  5: '已取消',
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

export function complaintTypeLabel(v) {
  const hit = COMPLAINT_TYPES.find((t) => t.value === v)
  return hit ? hit.label : v || ''
}

export function complaintStatusText(s) {
  return COMPLAINT_STATUS_LABELS[s] || '处理中'
}

export function complaintStatusTagType(s) {
  if (s === 3) return 'success'
  if (s === 2) return 'primary'
  if (s === 4 || s === 5) return 'info'
  return 'warning'
}
