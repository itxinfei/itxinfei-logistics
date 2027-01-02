import { describe, expect, it } from 'vitest'
import {
  DEFAULT_LOCATION_REPORT_INTERVAL_MS,
  MAX_LOCATION_REPORT_INTERVAL_MS,
  MIN_LOCATION_REPORT_INTERVAL_MS,
  normalizeWgs84Position,
  parseLocationIntervalMs,
} from './locationUtils'

describe('DRV-02 定位间隔外部化', () => {
  it('缺省与非法值回落默认间隔', () => {
    expect(parseLocationIntervalMs(undefined)).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs('')).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs('abc')).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs(0)).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs(-1)).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
  })

  it('允许区间内取整，越界回落默认', () => {
    expect(parseLocationIntervalMs('5000')).toBe(5000)
    expect(parseLocationIntervalMs(12000.9)).toBe(12000)
    expect(parseLocationIntervalMs(MIN_LOCATION_REPORT_INTERVAL_MS)).toBe(MIN_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs(MAX_LOCATION_REPORT_INTERVAL_MS)).toBe(MAX_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs(MIN_LOCATION_REPORT_INTERVAL_MS - 1)).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
    expect(parseLocationIntervalMs(MAX_LOCATION_REPORT_INTERVAL_MS + 1)).toBe(DEFAULT_LOCATION_REPORT_INTERVAL_MS)
  })
})

describe('DRV-02 WGS84 坐标归一', () => {
  it('系统定位 wgs84 坐标归一为上报采样', () => {
    const sample = normalizeWgs84Position({
      coordsType: 'wgs84',
      coords: { longitude: 116.397, latitude: 39.909, accuracy: 12 },
      timestamp: 1767000000000,
    })
    expect(sample).toEqual({
      lng: 116.397,
      lat: 39.909,
      coordSystem: 'WGS84',
      source: 'MOBILE',
      accuracy: 12,
      timestamp: 1767000000000,
    })
  })

  it('非 wgs84 坐标系直接拒绝，避免落点偏移', () => {
    expect(
      normalizeWgs84Position({
        coordsType: 'gcj02',
        coords: { longitude: 116.397, latitude: 39.909 },
      })
    ).toBeNull()
    expect(
      normalizeWgs84Position({
        coordsType: 'bd09',
        coords: { longitude: 116.397, latitude: 39.909 },
      })
    ).toBeNull()
  })

  it('经纬度非法或缺失时拒绝', () => {
    expect(normalizeWgs84Position(null)).toBeNull()
    expect(normalizeWgs84Position({ coords: { longitude: 200, latitude: 39.9 } })).toBeNull()
    expect(normalizeWgs84Position({ coords: { longitude: 'a', latitude: 39.9 } })).toBeNull()
    expect(normalizeWgs84Position({ coords: {} })).toBeNull()
  })
})
