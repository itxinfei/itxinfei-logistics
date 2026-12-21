// 《110》§2.4 网点离线队列同步层：弱网恢复后批量提交到 /api/staff/outlet/offline-sync。
//
// 与旧补传（courier/src/common/utils/flushQueue.ts，DRV-04）的区别：
//   旧：逐条直发原始请求，成功即删；本层：按 op_type 分组批量提交，服务端按业务幂等处理，
//       回写 synced=0/1/2 并驱动退避重试。两套并存互不干扰。
//
// 接口契约见 auth 模块 StaffOfflineSyncDTO/VO（本文件不引端内 config，baseUrl/token 由调用方注入）。

import {
  takeSyncable,
  markSucceeded,
  markFailed,
  type StaffOfflineItem,
} from './staffOfflineQueue'

export interface SyncOptions {
  /** 形如 '/prod-api/staff'（H5）或 'http://host:port/api/staff' */
  baseUrl: string
  /** 登录令牌（调用方从端 config 取） */
  token: string
}

export interface SyncResult {
  /** 本次实际提交条数 */
  submitted: number
  /** 成功 + 幂等跳过 */
  ok: number
  /** 服务端判失败 */
  failed: number
  /** 失败中仍可自动重试（未到第 4 次） */
  retried: number
  /** 失败中达到重试上限，需人工上报 */
  manualCount: number
  /** 本地已无可同步条目 */
  empty: boolean
  /** 网络异常 / 非 2xx / 业务码非 0：整批保留本地待下次 */
  networkError: boolean
  /** 401：调用方需引导重新登录 */
  unauthorized: boolean
}

function postSync(baseUrl: string, token: string, items: any[]): Promise<{ status: number; data?: any }> {
  return new Promise((resolve) => {
    uni.request({
      url: baseUrl.replace(/\/$/, '') + '/offline-sync',
      method: 'POST',
      timeout: 30000,
      header: { 'content-type': 'application/json', token },
      data: { items },
      success: (res: any) => resolve({ status: res?.statusCode ?? 0, data: res?.data }),
      fail: () => resolve({ status: 0 }),
    })
  })
}

/**
 * 同步一轮：取可同步条目（每类 ≤100，synced ∈ {0,2} 且到重试时间）批量提交并回写状态。
 *
 * 回写口径（对齐后端 VO）：
 * - succeeded/skipped → synced=1（幂等跳过等同成功，避免重复提交）
 * - failures 明细 → synced=2 + retryCount+1 + nextRetryAt；到第 4 次停止自动重试转人工
 * - pending > 0（该批含后端未实现的 opType）→ 整批不标成功，保留本地等后端补齐后再同步
 */
export async function syncStaffOffline(opts: SyncOptions): Promise<SyncResult> {
  const batch = takeSyncable(100)
  if (!batch.length) {
    return {
      submitted: 0, ok: 0, failed: 0, retried: 0, manualCount: 0,
      empty: true, networkError: false, unauthorized: false,
    }
  }

  const { status, data } = await postSync(
    opts.baseUrl,
    opts.token,
    batch.map((i: StaffOfflineItem) => ({
      orderNo: i.orderNo,
      opType: i.opType,
      payload: i.payload,
      photoPaths: i.photoPaths,
    })),
  )

  const base: SyncResult = {
    submitted: batch.length, ok: 0, failed: 0, retried: 0, manualCount: 0,
    empty: false, networkError: false, unauthorized: false,
  }

  if (status === 401) {
    base.unauthorized = true
    return base
  }
  if (status < 200 || status >= 300) {
    base.networkError = true
    return base
  }
  const vo = data && typeof data === 'object' ? (data.data ?? data) : null
  if (!vo || vo.code !== 0) {
    // 业务错误：同样保留本地，不误标
    base.networkError = true
    return base
  }

  // pending > 0：该批含后端尚未落地的 opType，保守起见整批不标成功（后端幂等，重提安全）
  if (vo.pending > 0) {
    base.ok = Number(vo.succeeded ?? 0) + Number(vo.skipped ?? 0)
    base.failed = Number(vo.failed ?? 0)
    return base
  }

  const failures: Array<{ opType: string; orderNo: string; reason: string }> =
    Array.isArray(vo.failures) ? vo.failures : []

  if (!failures.length) {
    markSucceeded(batch.map((i) => ({ opType: i.opType, orderNo: i.orderNo })))
    return { ...base, ok: batch.length }
  }

  const failedKeys = new Set(failures.map((f) => `${f.opType}::${f.orderNo}`))
  const okItems = batch.filter((i) => !failedKeys.has(`${i.opType}::${i.orderNo}`))
  if (okItems.length) {
    markSucceeded(okItems.map((i) => ({ opType: i.opType, orderNo: i.orderNo })))
  }
  const { retried, manual } = markFailed(failures)
  return { ...base, ok: okItems.length, failed: failures.length, retried, manualCount: manual.length }
}
