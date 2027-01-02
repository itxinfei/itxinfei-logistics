// 司机端后台持续定位与上报守护（DRV-02）
//
// 口径：
// 1. App 端使用 DCloud 原生 plus.geolocation.watchPosition，provider='system'（系统 GPS/北斗），
//    coordsType='wgs84'，enableHighAccuracy=true，geocode=false；禁用纯网络定位与第三方坐标系。
// 2. 上报间隔来自构建期配置 VITE_LOCATION_REPORT_INTERVAL_MS，禁止硬编码。
// 3. 坐标系与来源随每条位置上报（WGS84 / MOBILE），非法坐标系直接丢弃，避免落点错位。
// 4. 上报失败由 locationPush 入离线队列（DRV-04），不在此处重复入队。
// 5. 与页面生命周期解耦：登录态 + 用户开关驱动，切后台持续回调，登出即停止。
import {
  LOCATION_POSITION_TIMEOUT_MS,
  LOCATION_REPORT_ENABLED_KEY,
  LOCATION_REPORT_INTERVAL_MS,
  TOKEN_KEY,
  USER_INFO_KEY,
} from '../config'
import { locationPush } from '../api/driver'
import { isDemo } from '../../demo/mock.js'
import { normalizeWgs84Position, type LocationSample } from './locationUtils'

export { normalizeWgs84Position, type LocationSample }

export interface LocationStatus {
  state: 'idle' | 'ok' | 'delay' | 'offline'
  lastPushAt: number | null
  message: string
}

const PLUS_OPTIONS = {
  provider: 'system',
  coordsType: 'wgs84',
  enableHighAccuracy: true,
  geocode: false,
  maximumAge: LOCATION_REPORT_INTERVAL_MS,
  timeout: LOCATION_POSITION_TIMEOUT_MS,
}

let watchId: number | null = null
let fallbackTimer: ReturnType<typeof setInterval> | null = null
let reporterStarted = false
let plusReadyBound = false
let status: LocationStatus = { state: 'idle', lastPushAt: null, message: '' }
const listeners = new Set<(next: LocationStatus) => void>()

function emitStatus(patch: Partial<LocationStatus>) {
  status = { ...status, ...patch }
  listeners.forEach((fn) => fn(status))
}

export function subscribeLocationStatus(fn: (next: LocationStatus) => void): () => void {
  listeners.add(fn)
  fn(status)
  return () => listeners.delete(fn)
}

export function getLocationStatus(): LocationStatus {
  return status
}

export function isLocationReporterEnabled(): boolean {
  return uni.getStorageSync(LOCATION_REPORT_ENABLED_KEY) === true
}

function plusApi(): any {
  return (globalThis as any).plus
}

function reportSample(sample: LocationSample): Promise<unknown> {
  const info = uni.getStorageSync(USER_INFO_KEY) || {}
  return locationPush({
    businessId: info.id || '',
    name: info.name || '',
    phone: info.phone || '',
    licensePlate: info.licensePlate || '',
    type: 'truck',
    lng: sample.lng,
    lat: sample.lat,
    currentTime: new Date(sample.timestamp).toISOString(),
    team: info.team || '',
    transportTaskId: '',
    coordSystem: sample.coordSystem,
    source: sample.source,
  })
}

function onLocationError(code: string, message: string) {
  emitStatus({ state: 'delay', message })
}

async function handlePosition(raw: any) {
  const sample = normalizeWgs84Position(raw)
  if (!sample) {
    onLocationError('BAD_COORD', '定位坐标系非 WGS84，已忽略本次位置')
    return
  }
  try {
    await reportSample(sample)
    emitStatus({ state: 'ok', lastPushAt: sample.timestamp, message: '' })
  } catch {
    // locationPush 失败已入离线队列，不重复入队
    emitStatus({ state: 'offline', message: '上报失败，已加入离线队列，待网络恢复补传' })
  }
}

function startNativeWatch(): boolean {
  const plus = plusApi()
  if (!plus || !plus.geolocation) return false
  if (watchId !== null) plus.geolocation.clearWatch(watchId)
  watchId = plus.geolocation.watchPosition(
    (position: any) => handlePosition(position),
    (error: any) => onLocationError(String(error?.code || 'LOCATION_ERROR'), '定位获取失败，请检查定位权限与 GPS 信号'),
    PLUS_OPTIONS
  )
  return true
}

function stopNativeWatch() {
  const plus = plusApi()
  if (plus && plus.geolocation && watchId !== null) {
    plus.geolocation.clearWatch(watchId)
  }
  watchId = null
}

function startFallbackPolling() {
  if (fallbackTimer) return
  const sampleOnce = () => {
    uni.getLocation({
      type: 'wgs84',
      success: (res: any) => handlePosition(res),
      fail: () => onLocationError('LOCATION_ERROR', '定位获取失败，请检查定位权限与 GPS 信号'),
    })
  }
  sampleOnce()
  fallbackTimer = setInterval(sampleOnce, LOCATION_REPORT_INTERVAL_MS)
}

function stopFallbackPolling() {
  if (fallbackTimer) clearInterval(fallbackTimer)
  fallbackTimer = null
}

/** 启动后台定位守护（App 原生 watchPosition；H5/小程序降级定时定位） */
export function startBackgroundLocation() {
  if (reporterStarted) return
  if (isDemo()) {
    // 演示站不请求设备定位、不真发上报，状态条直接显示正常
    emitStatus({ state: 'ok', lastPushAt: Date.now(), message: '' })
    return
  }
  reporterStarted = true
  // #ifdef APP-PLUS
  if (startNativeWatch()) return
  if (!plusReadyBound) {
    plusReadyBound = true
    document.addEventListener('plusready', () => {
      if (reporterStarted) startNativeWatch()
    })
  }
  // #endif
  // #ifndef APP-PLUS
  startFallbackPolling()
  // #endif
}

/** 停止后台定位守护并清理原生监听 */
export function stopBackgroundLocation() {
  reporterStarted = false
  stopNativeWatch()
  stopFallbackPolling()
  emitStatus({ state: 'idle', message: '' })
}

/** 主动取一次当前位置并上报（用于「立即上报」按钮） */
export function reportNowOnce(): Promise<void> {
  return new Promise((resolve) => {
    // #ifdef APP-PLUS
    const plus = plusApi()
    if (plus && plus.geolocation) {
      plus.geolocation.getCurrentPosition(
        (position: any) => handlePosition(position).finally(resolve),
        () => {
          onLocationError('LOCATION_ERROR', '定位获取失败，请检查定位权限与 GPS 信号')
          resolve()
        },
        PLUS_OPTIONS
      )
      return
    }
    // #endif
    uni.getLocation({
      type: 'wgs84',
      success: (res: any) => handlePosition(res).finally(resolve),
      fail: () => {
        onLocationError('LOCATION_ERROR', '定位获取失败，请检查定位权限与 GPS 信号')
        resolve()
      },
    })
  })
}

/** 按登录态与用户开关同步守护启停；App 启动与登录成功后调用 */
export function syncLocationReporter() {
  if (uni.getStorageSync(TOKEN_KEY) && isLocationReporterEnabled()) {
    startBackgroundLocation()
  } else {
    stopBackgroundLocation()
  }
}

export function setLocationReporterEnabled(enabled: boolean) {
  uni.setStorageSync(LOCATION_REPORT_ENABLED_KEY, enabled)
  if (enabled && uni.getStorageSync(TOKEN_KEY)) {
    startBackgroundLocation()
  } else {
    stopBackgroundLocation()
  }
}

export function stopOnLogout() {
  uni.removeStorageSync(LOCATION_REPORT_ENABLED_KEY)
  stopBackgroundLocation()
}
