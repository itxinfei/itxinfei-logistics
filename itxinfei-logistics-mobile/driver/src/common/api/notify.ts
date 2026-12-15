import { get, put } from '../request'

/**
 * 司机端站内信（《79》卡 C / MSG-01、MSG-03）
 *
 * 司机身份就是 sys_user，与后端 `/api/auth/notify/**` 的登录人域一致。
 * 后端只返回登录人自己的消息，前端不传 userId。
 */
const NOTIFY_BASE_URL = '/api/auth/notify'

export interface NotifyItem {
  id: string
  /** 1 订单节点 / 2 调度指令 / 3 系统 */
  type: number
  businessType: string
  businessId: string
  node: string
  title: string
  content?: string
  readFlag: 0 | 1
  ackRequired: 0 | 1
  ackedFlag: 0 | 1
  ackTime?: string
  createTime: string
}

export interface NotifyPage {
  list: NotifyItem[]
  total: number
}

/** 未读数（首页红点/角标） */
export function notifyUnreadCount() {
  return get<number>(`${NOTIFY_BASE_URL}/unread-count`)
}

/** 我的消息分页；readFlag 0未读/1已读、type 类别均可不传 */
export function notifyPage(params: { pageNum?: number; pageSize?: number; readFlag?: 0 | 1; type?: number }) {
  return get<NotifyPage>(`${NOTIFY_BASE_URL}/page`, params)
}

/** 单条已读 */
export function notifyRead(id: string | number) {
  return put(`${NOTIFY_BASE_URL}/${id}/read`)
}

/** 调度指令「确认收到」（MSG-03 回执），后端写 ackTime，调度工作台即可见 */
export function notifyAck(id: string | number) {
  return put(`${NOTIFY_BASE_URL}/${id}/ack`)
}
