// 《110》§2.4 网点离线队列（前端本地暂存 → 恢复后批量提交 /api/staff/outlet/offline-sync）
//
// 载体口径（用户 2026-12-21 拍板）：沿用 uni.storage（StorageSync）而非规格原稿的 SQLite。
// 原因：移动三端主交付 H5，plus.sqlite/uni-sqlite 仅 App 端可用；既有 DRV-04 队列就是
// StorageSync 实现（courier/driver 在用）。规格 §2.3 的 SQLite 口径已同步修订。
//
// 与旧队列（courier/src/common/utils/offline.ts + flushQueue.ts，DRV-04）的区别：
//   旧队列：通用 HTTP 补传（url/method/data 逐条直发），无业务分类；
//   本队列：按 op_type 四类独立计数、容量上限、指数退避、第 4 次转人工（站内信+弹窗）。
// 两者用途不同（定位/异常补传 vs 网点业务离线操作），故并存不合并，避免互相破坏。

/** 队列存储键 */
export const STAFF_OFFLINE_QUEUE_KEY = 'itxinfei_logistics_staff_offline_queue'

/** 五类离线操作（与后端 /api/staff/outlet/offline-sync 的 opType 契约一致）
 *
 *  INBOUND_ARRIVE（《110》§2.2 Q-V18 补齐，2026-12-31）：网点入库/入自提点。
 *  后端两步都做——oms 写入库时间 + work 把派件任务置完成，与在线入库同口径。 */
export type StaffOfflineOpType =
  | 'PICKUP_VERIFY'
  | 'INBOUND_ARRIVE'
  | 'DISPATCH_DRAG'
  | 'PHOTO_UPLOAD'
  | 'GPS_REPORT'

export const STAFF_OP_TYPES: StaffOfflineOpType[] = [
  'PICKUP_VERIFY',
  'INBOUND_ARRIVE',
  'DISPATCH_DRAG',
  'PHOTO_UPLOAD',
  'GPS_REPORT',
]

/** 队列项（synced：0=待同步 1=成功 2=失败；nextRetryAt：ms 时间戳） */
export interface StaffOfflineItem {
  id: string
  opType: StaffOfflineOpType
  /** 业务单号（核销/入库类幂等键；GPS_REPORT 为空串） */
  orderNo: string
  /** 业务主键 */
  bizId: string
  /** 业务载荷（如 PICKUP_VERIFY 的 {orderId, pickupCode}） */
  payload: Record<string, any>
  /** 证据照片本地路径（逗号分隔字符串数组） */
  photoPaths: string[]
  synced: 0 | 1 | 2
  retryCount: number
  nextRetryAt: number
  createdAt: number
  /** 占用字节估算（照片等），用于 50MB 磁盘预警 */
  sizeBytes: number
}

/** 各类型独立容量上限（《110》§2.4.1；GPS_REPORT 被动上报不设限） */
export const CAPACITY_LIMITS: Record<StaffOfflineOpType, number> = {
  PICKUP_VERIFY: 5000,
  INBOUND_ARRIVE: 2000,
  DISPATCH_DRAG: 2000,
  PHOTO_UPLOAD: 2000,
  GPS_REPORT: Number.POSITIVE_INFINITY,
}

/** 指数退避间隔（《110》§2.4.2：1min → 5min → 30min） */
export const RETRY_DELAYS_MS = [1 * 60 * 1000, 5 * 60 * 1000, 30 * 60 * 1000]

/** 自动重试次数上限：失败 3 次后（第 4 次失败）停止自动重试，转人工上报 */
export const MAX_AUTO_RETRIES = 3

/** 成功记录保留期：7 天（§2.4.1） */
export const SUCCESS_RETENTION_MS = 7 * 24 * 60 * 60 * 1000
/** GPS 记录保留期：24 小时（§2.4.1） */
export const GPS_RETENTION_MS = 24 * 60 * 60 * 1000
/** 磁盘预警阈值：50MB（§2.4.1） */
export const DISK_WARN_BYTES = 50 * 1024 * 1024

// ---------------------------------------------------------------------------
// 读写
// ---------------------------------------------------------------------------

function readQueue(): StaffOfflineItem[] {
  try {
    return (uni.getStorageSync(STAFF_OFFLINE_QUEUE_KEY) || []) as StaffOfflineItem[]
  } catch (e) {
    return []
  }
}

function writeQueue(list: StaffOfflineItem[]): void {
  try {
    uni.setStorageSync(STAFF_OFFLINE_QUEUE_KEY, list)
  } catch (e) {
    // 存储写失败（超限/不可用）：不抛出打断业务流程，容量预警会接管提示
  }
}

/** 读队列并顺带清理过期记录（H5 无后台定时，用「读取即清理」近似规格的凌晨 3 点口径） */
export function getQueue(): StaffOfflineItem[] {
  const list = readQueue()
  return cleanupExpired(list).kept
}

// ---------------------------------------------------------------------------
// 容量
// ---------------------------------------------------------------------------

/** 某类型的待同步数量（synced ∈ {0,2}）；不传类型则统计全部 */
export function countPending(opType?: StaffOfflineOpType): number {
  return getQueue().filter(
    (i) => (opType == null || i.opType === opType) && (i.synced === 0 || i.synced === 2),
  ).length
}

/**
 * 容量检查（§2.4.1）：GPS_REPORT 恒过；其余按类型独立计数，超上限即拒绝入队。
 */
export function checkCapacity(opType: StaffOfflineOpType): boolean {
  if (opType === 'GPS_REPORT') return true
  const limit = CAPACITY_LIMITS[opType] ?? Number.POSITIVE_INFINITY
  return countPending(opType) < limit
}

// ---------------------------------------------------------------------------
// 入队 / 更新
// ---------------------------------------------------------------------------

export interface EnqueueResult {
  ok: boolean
  /** 容量满时的提示文案 */
  reason?: string
}

/**
 * 入队一条离线操作。容量满直接拒绝（调用方 Toast 提示），不静默丢弃已录入数据。
 */
export function enqueue(item: Omit<StaffOfflineItem, 'id' | 'synced' | 'retryCount' | 'nextRetryAt' | 'createdAt'>): EnqueueResult {
  if (!checkCapacity(item.opType)) {
    const limit = CAPACITY_LIMITS[item.opType]
    return {
      ok: false,
      reason:
        item.opType === 'PICKUP_VERIFY'
          ? `离线核销队列已满（${limit} 条），请连接网络同步`
          : `离线${opTypeLabel(item.opType)}队列已满（${limit} 条），请连接网络同步`,
    }
  }
  const list = readQueue()
  const now = Date.now()
  list.push({
    ...item,
    id: `${now}-${Math.random().toString(36).slice(2, 8)}`,
    synced: 0,
    retryCount: 0,
    nextRetryAt: now,
    createdAt: now,
  })
  writeQueue(list)
  return { ok: true }
}

/** 按 id 局部更新 */
export function patchItem(id: string, patch: Partial<StaffOfflineItem>): void {
  const list = readQueue().map((i) => (i.id === id ? { ...i, ...patch } : i))
  writeQueue(list)
}

/** 移除若干 id（成功后清本地） */
export function removeItems(ids: string[]): void {
  if (!ids.length) return
  const drop = new Set(ids)
  writeQueue(readQueue().filter((i) => !drop.has(i.id)))
}

// ---------------------------------------------------------------------------
// 同步回写
// ---------------------------------------------------------------------------

/** 同步成功（含后端幂等跳过）：标记 synced=1 */
export function markSucceeded(keys: Array<{ opType: string; orderNo: string }>): void {
  const list = readQueue()
  const hit = new Set(keys.map((k) => `${k.opType}::${k.orderNo}`))
  const next = list.map((i) =>
    hit.has(`${i.opType}::${i.orderNo}`) ? { ...i, synced: 1 as const, retryCount: 0 } : i,
  )
  writeQueue(next)
}

export interface FailureUpdate {
  /** 本次失败且仍可自动重试（retryCount 未到上限） */
  retried: number
  /** 本次失败且达到重试上限，需转人工（第 4 次） */
  manual: StaffOfflineItem[]
}

/** 同步失败：retryCount+1，按退避表设 nextRetryAt；到上限转人工 */
export function markFailed(failures: Array<{ opType: string; orderNo: string; reason: string }>): FailureUpdate {
  const list = readQueue()
  const keyed = new Map(failures.map((f) => [`${f.opType}::${f.orderNo}`, f.reason]))
  let retried = 0
  const manual: StaffOfflineItem[] = []
  const now = Date.now()

  const next = list.map((i) => {
    const reason = keyed.get(`${i.opType}::${i.orderNo}`)
    if (reason == null) return i
    const retryCount = i.retryCount + 1
    const delay = RETRY_DELAYS_MS[retryCount - 1]
    if (delay == null) {
      // 第 4 次失败：停止自动重试，保留本地记录等待人工上报
      manual.push({ ...i, synced: 2, retryCount })
      return { ...i, synced: 2 as const, retryCount }
    }
    retried += 1
    return { ...i, synced: 2 as const, retryCount, nextRetryAt: now + delay }
  })
  writeQueue(next)
  return { retried, manual }
}

// ---------------------------------------------------------------------------
// 清理与占用
// ---------------------------------------------------------------------------

function cleanupExpired(list: StaffOfflineItem[]): { kept: StaffOfflineItem[]; removed: number } {
  const now = Date.now()
  const kept: StaffOfflineItem[] = []
  let removed = 0
  for (const i of list) {
    if (i.opType === 'GPS_REPORT') {
      if (now - i.createdAt > GPS_RETENTION_MS) {
        removed += 1
        continue
      }
    } else if (i.synced === 1 && now - i.createdAt > SUCCESS_RETENTION_MS) {
      removed += 1
      continue
    }
    kept.push(i)
  }
  if (removed > 0) writeQueue(kept)
  return { kept, removed }
}

/** 队列占用估算（字节） */
export function totalSizeBytes(): number {
  return getQueue().reduce((sum, i) => sum + (i.sizeBytes || 0), 0)
}

/** 是否超过磁盘预警阈值 */
export function isOverDiskLimit(): boolean {
  return totalSizeBytes() > DISK_WARN_BYTES
}

/** 取当前可同步条目（synced ∈ {0,2} 且已到重试时间、未转人工），按类型分组、每类 ≤100 条 */
export function takeSyncable(limitPerType = 100): StaffOfflineItem[] {
  const now = Date.now()
  const byType = new Map<StaffOfflineOpType, StaffOfflineItem[]>()
  for (const i of getQueue()) {
    if (i.synced === 1) continue
    // 已转人工（失败超过自动重试上限）不再自动提交，等人工上报
    if (i.retryCount > MAX_AUTO_RETRIES) continue
    if (i.nextRetryAt > now) continue
    const bucket = byType.get(i.opType) || []
    if (bucket.length < limitPerType) bucket.push(i)
    byType.set(i.opType, bucket)
  }
  const out: StaffOfflineItem[] = []
  for (const bucket of byType.values()) out.push(...bucket)
  return out
}

// ---------------------------------------------------------------------------
// 文案
// ---------------------------------------------------------------------------

const OP_TYPE_LABELS: Record<StaffOfflineOpType, string> = {
  PICKUP_VERIFY: '核销',
  INBOUND_ARRIVE: '入库',
  DISPATCH_DRAG: '派单',
  PHOTO_UPLOAD: '照片',
  GPS_REPORT: '定位',
}

export function opTypeLabel(opType: StaffOfflineOpType): string {
  return OP_TYPE_LABELS[opType] || opType
}
