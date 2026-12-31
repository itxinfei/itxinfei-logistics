// 改道弹窗「已展示」标记（M3《113》§SPEC-3.2.1）
//
// 后端 Redis 待推箱 TTL 7 天，只读不删；若不记本地标记，司机每次 onShow 都会重弹同一条。
// 这里按 排线id:路线版本 去重：点过「查看新路线」或「稍后处理」就不再自动弹，
// 但站内信未读仍在消息中心，可回看。换版本（再次重算生效）会重新提醒一次。
const KEY = 'route_change_shown'
const MAX = 30

function read(): string[] {
  try {
    const raw = uni.getStorageSync(KEY)
    if (!raw) return []
    const arr = JSON.parse(raw)
    return Array.isArray(arr) ? arr.map((v) => String(v)) : []
  } catch {
    return []
  }
}

function write(list: string[]) {
  uni.setStorageSync(KEY, JSON.stringify(list))
}

function sign(routePlanId: string | number | null | undefined, routeVersion: string | number | null | undefined): string {
  return `${routePlanId ?? '-'}:${routeVersion ?? '-'}`
}

/** 该排线的这一版改道是否已经弹过 */
export function hasShownRouteChange(
  routePlanId: string | number | null | undefined,
  routeVersion: string | number | null | undefined,
): boolean {
  return read().includes(sign(routePlanId, routeVersion))
}

/** 记为已展示；超出上限丢最旧，避免长期堆积 */
export function markRouteChangeShown(
  routePlanId: string | number | null | undefined,
  routeVersion: string | number | null | undefined,
): void {
  const list = read()
  const s = sign(routePlanId, routeVersion)
  if (!list.includes(s)) list.push(s)
  while (list.length > MAX) list.shift()
  write(list)
}
