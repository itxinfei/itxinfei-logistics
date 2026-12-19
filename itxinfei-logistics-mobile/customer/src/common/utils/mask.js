/* ============================================
   心飞物流TMS 移动端 · 个人信息脱敏工具
   合规：R6-4 地址簿/运单/轨迹展示的姓名、电话、地址须脱敏
   ============================================ */

/**
 * 手机号脱敏：138****1234
 * 口径与 driver/courier/admin 统一：非 11 位手机号原样返回，空值 '-'
 */
export function maskPhone(phone) {
  if (!phone) return '-';
  const p = String(phone).trim();
  if (!/^1[3-9]\d{9}$/.test(p)) return p;
  return p.slice(0, 3) + '****' + p.slice(-4);
}

/**
 * 姓名脱敏：保留首字，其余掩码（两个字 -> 张*；三个字及以上 -> 张*）
 */
export function maskName(name) {
  if (!name) return '-';
  const n = String(name).trim();
  if (n.length <= 1) return n;
  return n[0] + '*'.repeat(Math.min(n.length - 1, 2));
}

/**
 * 详细地址脱敏：隐去门牌等收尾信息
 * 口径与管理端 src/utils/sensitive.ts 对齐（2026-12-19）：保留前 6 字便于辨认大致位置，
 * 其余以省略号 + 圆点遮掩；过短地址（≤8 字）整段打码，避免前缀即全文。
 */
export function maskAddress(address) {
  if (!address) return '-';
  const a = String(address).trim();
  const DOTS = '********';
  if (a.length <= 8) return DOTS;
  return `${a.slice(0, 6)}…${DOTS}`;
}
