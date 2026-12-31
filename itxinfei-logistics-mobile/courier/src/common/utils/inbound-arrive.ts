// 网点入库（入自提点）离线入队：《110》§2.2 Q-V18 缺口补齐（2026-12-31）。
//
// 与在线「入自提点」同口径——后端 StaffOfflineSyncService#handleInboundArrive 会做两步：
//   ① oms：PUT /order/internal/{id}/pickup/arrive（写 pickup_arrive_time，不推进订单状态）
//   ② work：PUT /pickup-dispatch-task/internal/{id}/pickup-arrived（任务置 COMPLETED + 已入自提点）
// 两步都幂等，重试安全；前端不自行判定入库结果，以服务端同步结果为权威。
//
// payload.orderId 用订单主键（明文数字串）：派件任务 DTO 的 orderNumber 就是订单主键，
// 与 PICKUP_VERIFY 同口径，无需额外字段。

import { enqueue } from '@shared/queue/staffOfflineQueue'
import { useStaffOffline } from '../composables/useStaffOffline'

export interface InboundArriveResult {
  queued: boolean
  /** true=当时在线且已触发同步；false=离线暂存待联网自动同步 */
  online: boolean
  message: string
}

export async function submitInboundArrive(input: {
  orderId: string
  orderNo?: string
}): Promise<InboundArriveResult> {
  const orderId = String(input.orderId || '').trim()
  if (!/^\d{1,24}$/.test(orderId)) {
    return { queued: false, online: false, message: '订单编号异常，无法入库' }
  }
  // 幂等键用订单号（无则退回订单ID）：后端把 (op_type, order_no) 当唯一键
  const orderNo = String(input.orderNo || orderId).trim()

  const res = enqueue({
    opType: 'INBOUND_ARRIVE',
    orderNo,
    bizId: orderId,
    payload: { orderId },
    photoPaths: [],
    sizeBytes: 0,
  })
  if (!res.ok) {
    return { queued: false, online: false, message: res.reason || '离线入库队列写入失败' }
  }

  const connected = await new Promise<boolean>((resolve) => {
    uni.getNetworkType({
      success: (r: any) => resolve(r?.networkType !== 'none'),
      fail: () => resolve(false),
    })
  })
  if (!connected) {
    return { queued: true, online: false, message: '已离线暂存，联网后自动同步' }
  }

  try {
    await useStaffOffline().syncNow()
    return { queued: true, online: true, message: '入库已提交同步' }
  } catch {
    return { queued: true, online: false, message: '已离线暂存，联网后自动同步' }
  }
}
