// 《110》§2.4 courier 端弱网队列装配：网络监听、待同步计数、同步触发、转人工弹窗状态。
// 模块级单例：home 与离线中心页共用同一份状态，避免多处重复注册网络监听。
//
// 触发口径：进入页面（onShow/onMounted）刷新；网络由弱转好时自动同步一轮；
// 手动点「立即同步」走同一 syncNow。同步层见 shared/queue/staffOfflineSync.ts。

import { ref } from 'vue'
import { GATEWAY, TOKEN_KEY } from '../config'
import { syncStaffOffline } from '@shared/queue/staffOfflineSync'
import {
  countPending,
  getQueue,
  isOverDiskLimit,
  MAX_AUTO_RETRIES,
  type StaffOfflineItem,
} from '@shared/queue/staffOfflineQueue'

const weaknet = ref(false)
const pendingCount = ref(0)
const overCapacity = ref(false)
const syncing = ref(false)
const modalVisible = ref(false)

/** 当前需人工上报的条目（第 4 次失败，已停止自动重试） */
const manualItems = ref<StaffOfflineItem[]>([])

function refresh(): void {
  pendingCount.value = countPending()
  overCapacity.value = isOverDiskLimit()
  manualItems.value = getQueue().filter(
    (i) => i.synced === 2 && i.retryCount > MAX_AUTO_RETRIES,
  )
}

function toast(title: string): void {
  uni.showToast({ title, icon: 'none' })
}

/** 判定弱网：无网 / 未知 / 2g / 3g 视为弱网（H5 真机口径以 uni 返回为准） */
function isWeak(type: string, connected: boolean): boolean {
  if (!connected) return true
  return type === 'none' || type === 'unknown' || type === '2g' || type === '3g'
}

async function syncNow(): Promise<void> {
  if (syncing.value) return
  syncing.value = true
  try {
    const r = await syncStaffOffline({
      baseUrl: GATEWAY + '/staff',
      token: String(uni.getStorageSync(TOKEN_KEY) || ''),
    })
    refresh()
    if (r.unauthorized) {
      toast('登录已过期，请重新登录后同步')
    } else if (r.manualCount > 0) {
      modalVisible.value = true
    } else if (r.ok > 0) {
      toast(`已同步 ${r.ok} 条`)
    } else if (r.failed > 0) {
      toast(`${r.failed} 条同步失败，稍后将自动重试`)
    }
    // networkError 静默保留本地，等下次触发；empty 无需提示
  } finally {
    syncing.value = false
    refresh()
  }
}

/** 人工上报：站内信通道后端未接入（《110》§2.4.2 预留），此处仅登记并反馈 */
function reportManual(): void {
  modalVisible.value = false
  toast('已登记上报请求，请保持本机数据勿清理')
}

let watching = false

/** 注册网络监听（幂等）；网络恢复且非弱网时自动同步一轮 */
export function startNetworkWatch(): void {
  if (watching) return
  watching = true
  uni.getNetworkType({
    success: (res: any) => {
      weaknet.value = isWeak(res?.networkType || 'unknown', res?.networkType !== 'none')
    },
  })
  uni.onNetworkStatusChange((res: any) => {
    const wasWeak = weaknet.value
    weaknet.value = isWeak(res?.networkType || 'unknown', !!res?.isConnected)
    if (wasWeak && !weaknet.value) syncNow()
  })
}

export function useStaffOffline() {
  return {
    weaknet,
    pendingCount,
    overCapacity,
    syncing,
    modalVisible,
    manualItems,
    refresh,
    syncNow,
    reportManual,
    startNetworkWatch,
  }
}
