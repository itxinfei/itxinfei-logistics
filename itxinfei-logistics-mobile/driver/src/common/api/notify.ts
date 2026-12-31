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

/** 全部已读，返回影响条数（消息中心顶部按钮用） */
export function notifyReadAll() {
  return put<number>(`${NOTIFY_BASE_URL}/read-all`)
}

/**
 * 改道待推箱（M3《113》§SPEC-3.2.1）：后端 dispatch 在路线生效时写入 Redis（TTL 7 天），
 * 这里只读最近一次，用于断线重连/再次进 App 时补发「路线已自动优化」弹窗。
 * 无待推内容时后端返回 null，按「无需补发」处理。
 */
export interface DriverRouteChangeNotice {
  routePlanId: string | number
  planNo?: string
  routeVersion?: string | number
  oldLineId?: string | number
  newLineId?: string | number
  /** 节省里程(km)，正数表示更短，可空 */
  distanceReductionKm?: number | string | null
  /** 节省时间(分钟)，正数表示更快，可空 */
  timeReductionMinutes?: number | string | null
  reason?: string
  effectiveTime?: string
}

export function notifyLastRouteUpdate() {
  return get<DriverRouteChangeNotice | null>(`${NOTIFY_BASE_URL}/last-route-update`)
}
