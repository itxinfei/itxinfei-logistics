// 司机端运输任务 DTO 的网点 / 运单字段展示兜底。
// 后端 CargoTranTaskDTO 的网点名称放在 agency.transport（无 name 字段），
// 待提货 / 在途阶段 tranOrderNum 可能为 0 或 null（尚未关联运单），
// 不能在模板里直接 `xxx.name || '—'`、`tranOrderNum || '—'`，否则会恒显「—」。

export interface AgencyLike {
  name?: string
  /** 后端实际返回的网点名称字段（如「上海转运中心」） */
  transport?: string
  [key: string]: any
}

/** 网点显示名：优先 name，其次后端实际字段 transport；都没有时返回 fallback。 */
export function agencyName(a: AgencyLike | null | undefined, fallback = '—'): string {
  return (a && (a.name || a.transport)) || fallback
}

/** 运单号展示：0 / null / undefined 视为尚未生成，避免显示成 0 或被 `||` 吞成「—」。 */
export function waybillText(n: any, emptyText = '待生成'): string {
  return n && Number(n) > 0 ? String(n) : emptyText
}

/** "2026-10-12 12:00:00" → "10-12 12:00"；无法解析时原样返回，空值返回空串。 */
export function formatJobTime(t?: string | null): string {
  if (!t) return ''
  const m = String(t).match(/\d{4}-(\d{2}-\d{2})[ ](\d{2}:\d{2})/)
  return m ? `${m[1]} ${m[2]}` : String(t)
}
