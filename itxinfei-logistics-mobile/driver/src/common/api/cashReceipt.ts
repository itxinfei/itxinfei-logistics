// 司机端「线下现金收款」接口封装（C18 / 《117》卡 A-1）
// driverId 由 web-driver BFF 从登录态取并强制覆盖，前端不传也不认
import { BASE_URL } from '../config'
import { get, post } from '../request'

export interface CashReceiptItem {
  id: number | string
  orderId: number | string
  driverId?: number | string
  amount: number | string
  /** 收款凭证照片 URL（必传） */
  photoUrl: string
  /** 0 待核对 / 1 已确认 / 2 有争议 */
  status: number
  confirmTime?: string | null
  /** 核对备注 / 争议原因 */
  remark?: string | null
  createTime?: string | null
}

export interface CashReceiptPage {
  records: CashReceiptItem[]
  total: number
  current?: number
  size?: number
}

/** 上报现金收款 POST /business/cash-receipt/submit（凭证必传，同一订单重复上报幂等返回） */
export function submitCashReceipt(data: {
  orderId: number | string
  amount: number | string
  photoUrl: string
  remark?: string
}): Promise<CashReceiptItem> {
  return post(BASE_URL + '/business/cash-receipt/submit', data)
}

/** 我的收款上报记录分页 GET /business/cash-receipt/my/page（BFF 强制 driverId=本人） */
export function myCashReceipts(params: {
  page?: number
  pageSize?: number
  status?: number
  orderId?: number | string
}): Promise<CashReceiptPage> {
  return get(BASE_URL + '/business/cash-receipt/my/page', params)
}
