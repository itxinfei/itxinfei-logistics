// 脱敏工具：手机号 / 姓名 / 车牌展示脱敏，符合隐私合规
// 口径与管理端 src/utils/sensitive.ts、客户端 mask.js 对齐（2026-12-19 拍板统一）：
// 空值统一 '-'；非 11 位手机号原样返回；姓名保留首字，其余最多 2 星。
export function maskPhone(phone?: string | null): string {
  if (phone === null || phone === undefined || phone === '') return '-'
  const text = String(phone)
  if (!/^1[3-9]\d{9}$/.test(text)) return text
  return text.slice(0, 3) + '****' + text.slice(-4)
}

export function maskName(name?: string | null): string {
  if (name === null || name === undefined || name === '') return '-'
  const n = String(name)
  if (n.length <= 1) return n
  return n[0] + '*'.repeat(Math.min(n.length - 1, 2))
}

// 车牌脱敏：保留前 2 位与末位，中间打码（粤B****9）
export function maskPlate(plate?: string | null): string {
  if (plate === null || plate === undefined || plate === '') return '-'
  const s = String(plate)
  if (s.length <= 4) return s
  return s.slice(0, 2) + '****' + s.slice(-1)
}
