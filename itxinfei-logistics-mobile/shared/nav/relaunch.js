/**
 * 登录页跳转统一入口（唯一真源）
 *
 * uni-app H5 的 uni.reLaunch 返回 Promise；首屏路由初始化与页面守卫并发跳转时，
 * 后一次的导航会被取消并 reject（errMsg: Navigation cancelled ...）。
 * 这类竞态不需要补偿动作（已有另一条导航在跑），捕获后静默即可，避免污染控制台。
 */
export function safeReLaunch(url) {
  const p = uni.reLaunch({ url })
  if (p && typeof p.catch === 'function') p.catch(() => {})
  return p
}
