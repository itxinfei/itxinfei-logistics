// 定位上报纯函数：间隔解析与 WGS84 坐标归一（不依赖 uni / plus 运行时，便于单测）
export const DEFAULT_LOCATION_REPORT_INTERVAL_MS = 10000
export const MIN_LOCATION_REPORT_INTERVAL_MS = 3000
export const MAX_LOCATION_REPORT_INTERVAL_MS = 300000

export interface LocationSample {
  lng: number
  lat: number
  coordSystem: 'WGS84'
  source: 'MOBILE'
  accuracy: number | null
  timestamp: number
}

export function parseLocationIntervalMs(raw: string | number | null | undefined): number {
  const value = Number(raw)
  if (
    !Number.isFinite(value) ||
    value < MIN_LOCATION_REPORT_INTERVAL_MS ||
    value > MAX_LOCATION_REPORT_INTERVAL_MS
  ) {
    return DEFAULT_LOCATION_REPORT_INTERVAL_MS
  }
  return Math.floor(value)
}

/** 将原生定位回调归一为后端可接收的 WGS84 采样；坐标系非 WGS84 或经纬度非法时返回 null */
export function normalizeWgs84Position(raw: any): LocationSample | null {
  if (!raw || !raw.coords) return null
  // provider='system' 请求 wgs84；个别 ROM 不带 coordsType，按已请求的 wgs84 放行
  if (raw.coordsType && String(raw.coordsType).toLowerCase() !== 'wgs84') return null
  const lng = Number(raw.coords.longitude)
  const lat = Number(raw.coords.latitude)
  if (!Number.isFinite(lng) || !Number.isFinite(lat)) return null
  if (lng < -180 || lng > 180 || lat < -90 || lat > 90) return null
  const accuracy = raw.coords.accuracy == null ? null : Number(raw.coords.accuracy)
  return {
    lng,
    lat,
    coordSystem: 'WGS84',
    source: 'MOBILE',
    accuracy: accuracy != null && Number.isFinite(accuracy) ? accuracy : null,
    timestamp: raw.timestamp && Number.isFinite(Number(raw.timestamp)) ? Number(raw.timestamp) : Date.now(),
  }
}
