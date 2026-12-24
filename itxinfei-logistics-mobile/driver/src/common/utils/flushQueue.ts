// 离线队列补传：联网后按序补发，逐条移除成功项；失败保留可重试，不静默丢弃（DRV-04）
// 与 courier/customer 端同口径：补传走 uni.request 直发（带 token 头），仅在 HTTP 2xx 时判成功。
import { TOKEN_KEY, TOKEN_HEADER, GATEWAY } from '../config'
import { getOfflineQueue, removeOfflineItem, type OfflineItem } from './offline'
import { handle401 } from '../request'

/** 队列长度上限：超出丢最旧，防无限膨胀 */
export const OFFLINE_QUEUE_MAX = 200

/** 归一化补传地址：入队时可能存相对路径（/xxx）或已带网关前缀，统一到网关前缀且不重复拼接 */
function absoluteUrl(url: string): string {
  if (/^https?:\/\//i.test(url)) return url
  const base = GATEWAY.replace(/\/$/, '')
  // 入队 url 已含 GATEWAY（如 /prod-api/web-driver/netty-service/...）时原样保留，
  // 否则 H5 构建会拼成 /prod-api/prod-api/... 双前缀导致补传必失败
  if (base && url.startsWith(base + '/')) return url
  if (url.startsWith('/')) return base + url
  return base + '/' + url
}

/**
 * 发送单条队列项。
 * @returns 'ok'=HTTP 2xx；'unauthorized'=401（token 失效，重试无意义）；'fail'=网络异常/非 2xx
 */
function sendItem(item: OfflineItem): Promise<'ok' | 'fail' | 'unauthorized'> {
  return new Promise((resolve) => {
    uni.request({
      url: absoluteUrl(item.url),
      method: item.method as any,
      data: item.data,
      timeout: 15000,
      header: {
        'content-type': 'application/json',
        [TOKEN_HEADER]: uni.getStorageSync(TOKEN_KEY) || '',
      },
      success: (res: any) => {
        const code = res?.statusCode
        resolve(code === 401 ? 'unauthorized' : code >= 200 && code < 300 ? 'ok' : 'fail')
      },
      fail: () => resolve('fail'),
    })
  })
}

/**
 * 补传离线队列。
 * - 同一 id 只发一次（幂等去重，防重复提交）
 * - 成功即移除；失败保留；遇 401 立即停止并上报 unauthorized（token 失效，继续重试无意义）
 * @returns {ok, fail, unauthorized, remaining}
 */
export async function flushQueue(): Promise<{
  ok: number
  fail: number
  unauthorized: number
  remaining: number
}> {
  const list = getOfflineQueue()
  if (!list.length) return { ok: 0, fail: 0, unauthorized: 0, remaining: 0 }

  // 幂等：同 id 多条只保留最后一条（后入队的参数更新）
  const byId = new Map<string, OfflineItem>()
  for (const item of list) byId.set(item.id, item)

  let ok = 0
  let fail = 0
  let unauthorized = 0
  for (const item of byId.values()) {
    const result = await sendItem(item)
    if (result === 'ok') {
      removeOfflineItem(item.id)
      ok += 1
    } else {
      // 断网/服务不可用时逐条重试无意义，保留队列等下次触发；401 清登录态跳登录（队列待重登后补传）
      if (result === 'unauthorized') {
        unauthorized += 1
        handle401()
      } else {
        fail += 1
      }
      break
    }
  }
  return { ok, fail, unauthorized, remaining: getOfflineQueue().length }
}

/** 裁剪队列到上限内（丢最旧），在入队侧调用 */
export function trimQueue(): void {
  const list = getOfflineQueue()
  if (list.length <= OFFLINE_QUEUE_MAX) return
  const kept = list.slice(list.length - OFFLINE_QUEUE_MAX)
  uni.setStorageSync('itxinfei_logistics_offline_queue', kept)
}
