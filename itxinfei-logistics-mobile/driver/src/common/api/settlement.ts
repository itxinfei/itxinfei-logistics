// 司机端「我的结算」接口封装
// 只查本人：driverId 由 web-driver BFF 从登录态取，前端不传也不认
import { BASE_URL } from '../config'
import { get } from '../request'

export interface SettlementItem {
  id: number | string
  settleNo: string
  driverId?: number | string
  periodStart?: string | null
  periodEnd?: string | null
  tripCount?: number | null
  baseWage?: number | null
  tripFee?: number | null
  allowance?: number | null
  deduction?: number | null
  totalAmount?: number | null
  /** 后端结算状态码：0 待审核 / 1 已审核 / 2 已发放，具体以后端枚举为准 */
  status?: number | null
  auditRemark?: string | null
  paidTime?: string | null
}

export interface SettlementPage {
  records: SettlementItem[]
  total: number
  current?: number
  size?: number
}

/** 我的结算单分页 GET /business/settlement/my */
export function mySettlements(params: {
  page?: number
  pageSize?: number
  status?: number
  periodStart?: string
  periodEnd?: string
}): Promise<SettlementPage> {
  return get(BASE_URL + '/business/settlement/my', params)
}

/** 结算单详情 GET /business/settlement/{id}（BFF 已做归属校验，非本人返回"结算单不存在"） */
export function settlementDetail(id: number | string): Promise<SettlementItem> {
  return get(BASE_URL + '/business/settlement/' + id)
}
