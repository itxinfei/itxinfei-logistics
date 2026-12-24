// 取件码扫码核销：复用《110》已落地的 PICKUP_VERIFY 离线队列，零新增后端接口。
// 后端 StaffOfflineSyncService#handlePickupVerify 要求 payload 同时含 orderId 与 pickupCode，
// 且核销人取登录态；前端不自行判定取件完成，以服务端同步结果为权威。

import { enqueue } from '@shared/queue/staffOfflineQueue'
import { useStaffOffline } from '../composables/useStaffOffline'

export interface PickupVerifyResult {
  queued: boolean
  /** true=当时在线且已触发同步；false=离线暂存待联网自动同步 */
  online: boolean
  message: string
}

export async function submitPickupVerify(input: {
  orderId: string
  pickupCode: string
}): Promise<PickupVerifyResult> {
  const orderId = String(input.orderId || '').trim()
  const pickupCode = String(input.pickupCode || '').trim()
  if (!/^\d{6,24}$/.test(orderId) || !/^\d{4,8}$/.test(pickupCode)) {
    return { queued: false, online: false, message: '请扫客户取件二维码' }
  }

  const res = enqueue({
    opType: 'PICKUP_VERIFY',
    orderNo: orderId,
    bizId: orderId,
    payload: { orderId, pickupCode },
    photoPaths: [],
    sizeBytes: 0,
  })
  if (!res.ok) {
    return { queued: false, online: false, message: res.reason || '离线核销队列写入失败' }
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
    return { queued: true, online: true, message: '核销已提交同步' }
  } catch {
    return { queued: true, online: false, message: '已离线暂存，联网后自动同步' }
  }
}
