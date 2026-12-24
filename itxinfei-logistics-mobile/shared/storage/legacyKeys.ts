// 旧版 xfwl_* 本地存储键一次性迁移（2026-12-24 品牌统一 xf* → itxinfei-*）。
//
// 背景：移动端三端早期用 xf* 旧代号做 storage key（xfwl_token / xfwl_user_info /
// xfwl_offline_queue / xfwl_staff_offline_queue）。改名后老用户本地仍存旧键，
// 不迁移会表现为「升级后登录态丢失、离线队列清空」。
//
// 规则：旧键有值且新键无值 → 搬运并删旧键；新键已有值则保留新值（新数据优先，避免回退覆盖）。
// remember 账号键按端隔离（<新前缀>_remember_account_<端>），旧共用键的兼容读取留在各端登录页。

/** 旧键 → 新键 */
export const LEGACY_STORAGE_KEY_MAP: Record<string, string> = {
  xfwl_token: 'itxinfei_logistics_token',
  xfwl_user_info: 'itxinfei_logistics_user_info',
  xfwl_offline_queue: 'itxinfei_logistics_offline_queue',
  xfwl_staff_offline_queue: 'itxinfei_logistics_staff_offline_queue',
};

/**
 * 执行一次性迁移；在 App onLaunch 首行调用。
 * 幂等：搬完即删旧键，重复调用无副作用。
 */
export function migrateLegacyStorage(): void {
  Object.entries(LEGACY_STORAGE_KEY_MAP).forEach(([legacyKey, nextKey]) => {
    const legacyValue = uni.getStorageSync(legacyKey);
    if (!legacyValue) return; // 旧键无值
    if (uni.getStorageSync(nextKey)) return; // 新键已有值，保留新值
    uni.setStorageSync(nextKey, legacyValue);
    uni.removeStorageSync(legacyKey);
  });
}
