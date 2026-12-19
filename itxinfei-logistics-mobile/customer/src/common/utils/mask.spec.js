import { describe, expect, it } from 'vitest'
import { maskAddress, maskName, maskPhone } from './mask.js'

// 口径真源：R6-4；2026-12-19 拍板统一（空值 `-`、非 11 位手机号原样、姓名首字 + 最多 2 星）
describe('maskPhone', () => {
  it('11 位手机号保留前 3 后 4', () => {
    expect(maskPhone('13800001234')).toBe('138****1234')
  })

  it('空值统一返回 -', () => {
    expect(maskPhone(undefined)).toBe('-')
    expect(maskPhone(null)).toBe('-')
    expect(maskPhone('')).toBe('-')
  })

  it('非 11 位手机号原样返回（不猜测性打码）', () => {
    expect(maskPhone('021-12345678')).toBe('021-12345678')
  })
})

describe('maskName', () => {
  it('单字不打码，两字保留首字', () => {
    expect(maskName('张')).toBe('张')
    expect(maskName('张三')).toBe('张*')
  })

  it('三字及以上最多 2 星（不保留尾字）', () => {
    expect(maskName('张三丰')).toBe('张**')
  })

  it('空值统一返回 -', () => {
    expect(maskName(undefined)).toBe('-')
    expect(maskName(null)).toBe('-')
  })
})

describe('maskAddress', () => {
  const DOTS = '********'

  it('详细地址保留前 6 字，其余遮掩', () => {
    expect(maskAddress('上海市浦东新区张江高科技园区博云路 2 号 3 幢 501 室')).toBe(`上海市浦东新…${DOTS}`)
  })

  it('过短地址（≤8 字）整段打码', () => {
    expect(maskAddress('博云路 2 号')).toBe(DOTS)
  })

  it('空值统一返回 -', () => {
    expect(maskAddress(undefined)).toBe('-')
    expect(maskAddress(null)).toBe('-')
    expect(maskAddress('')).toBe('-')
  })
})
