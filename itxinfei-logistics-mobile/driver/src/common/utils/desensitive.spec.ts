import { describe, expect, it } from 'vitest'
import { maskName, maskPhone, maskPlate } from './desensitive'

// 口径真源：R6-4；2026-12-19 拍板统一（空值 `-`、非 11 位手机号原样、姓名首字 + 最多 2 星）
describe('maskPhone', () => {
  it('11 位手机号保留前 3 后 4', () => {
    expect(maskPhone('13800001234')).toBe('138****1234')
    expect(maskPhone('19912345678')).toBe('199****5678')
  })

  it('空值统一返回 -', () => {
    expect(maskPhone(undefined)).toBe('-')
    expect(maskPhone(null)).toBe('-')
    expect(maskPhone('')).toBe('-')
  })

  it('非 11 位手机号原样返回（不猜测性打码）', () => {
    expect(maskPhone('021-12345678')).toBe('021-12345678')
    expect(maskPhone('12345')).toBe('12345')
    expect(maskPhone('123456789012')).toBe('123456789012')
  })
})

describe('maskName', () => {
  it('空值统一返回 -', () => {
    expect(maskName(undefined)).toBe('-')
    expect(maskName(null)).toBe('-')
    expect(maskName('')).toBe('-')
  })

  it('单字不打码，两字保留首字', () => {
    expect(maskName('张')).toBe('张')
    expect(maskName('张三')).toBe('张*')
  })

  it('三字及以上最多 2 星（不保留尾字）', () => {
    expect(maskName('张三丰')).toBe('张**')
    expect(maskName('欧阳小明')).toBe('欧**')
  })
})

describe('maskPlate', () => {
  it('保留前 2 位与末位，中间打码', () => {
    expect(maskPlate('粤B12345')).toBe('粤B****5')
  })

  it('过短车牌（≤4 位）原样返回，空值返回 -', () => {
    expect(maskPlate('粤B12')).toBe('粤B12')
    expect(maskPlate(undefined)).toBe('-')
    expect(maskPlate('')).toBe('-')
  })
})
