// 三端 App 统一扫码解析与反馈（M5.1）
// 仅做解析、归一化与反馈，不耦合具体业务接口；H5 演示站保留手输兜底。

export type ScanKind = 'WAYBILL' | 'PICKUP_QR' | 'INVALID'

export interface ParsedScan {
  kind: ScanKind
  /** 去空白与不可见字符后的扫码原文 */
  raw: string
  /** 运单号 / 订单号（取件二维码时为 orderId） */
  orderNo: string
  /** 取件码（仅 PICKUP_QR 有值） */
  pickupCode: string
}

const INVISIBLE_CHARS = /[\u0000-\u001F\u007F-\u009F\u00A0\u200B-\u200F\u202A-\u202E\u2060-\u206F\uFEFF]/g

/** 去首尾空白与零宽/不可见字符 */
export function normalizeScan(raw: string): string {
  return String(raw || '').replace(INVISIBLE_CHARS, '').trim()
}

/**
 * 解析扫码内容：
 *  - 客户取件二维码：orderId:pickupCode（纯数字，取件码 4~8 位）
 *  - 面单主运单号：8~32 位字母数字（含 - _）
 *  - 其它码（商品码、货位码等）明确判为非法
 */
export function parseScanResult(raw: string): ParsedScan {
  const text = normalizeScan(raw)
  if (!text) return { kind: 'INVALID', raw: '', orderNo: '', pickupCode: '' }

  const pickup = text.match(/^(\d{6,24}):(\d{4,8})$/)
  if (pickup) {
    return { kind: 'PICKUP_QR', raw: text, orderNo: pickup[1], pickupCode: pickup[2] }
  }

  if (/^[A-Za-z0-9_-]{8,32}$/.test(text)) {
    return { kind: 'WAYBILL', raw: text, orderNo: text, pickupCode: '' }
  }

  return { kind: 'INVALID', raw: text, orderNo: '', pickupCode: '' }
}

/** 三色反馈：成功 / 重复 / 不匹配或非法；异常态在 App 端长震动 */
export function feedbackScan(state: 'success' | 'duplicate' | 'error', title: string): void {
  if (state === 'error') {
    // #ifdef APP-PLUS
    if (typeof uni !== 'undefined' && typeof uni.vibrateLong === 'function') {
      uni.vibrateLong()
    }
    // #endif
  }
  uni.showToast({ title, icon: 'none', duration: 1500 })
}

/** 连续扫进度文案 */
export function formatScanProgress(scanned: number, expected: number): string {
  return `本次已扫 ${scanned} 件 / 应扫 ${expected} 件`
}

/**
 * 唤起原生扫码并只接受主运单号；取消/非法码统一给三色反馈后 resolve(null)。
 * App 端走 uni.scanCode；H5 演示站降级为手动输入兜底，不牺牲 App 体验。
 */
export function scanWaybill(hint = '请扫面单主运单条码'): Promise<ParsedScan | null> {
  return new Promise((resolve) => {
    // #ifdef H5
    uni.showModal({
      title: '输入运单号',
      editable: true,
      placeholderText: 'H5 演示站手输兜底，App 端请使用原生扫码',
      success: (res) => {
        if (!res.confirm) {
          uni.showToast({ title: '已取消扫码', icon: 'none' })
          resolve(null)
          return
        }
        const parsed = parseScanResult(res.content || '')
        if (parsed.kind !== 'WAYBILL') {
          feedbackScan('error', hint)
          resolve(null)
          return
        }
        resolve(parsed)
      },
      fail: () => resolve(null),
    })
    return
    // #endif
    // #ifndef H5
    uni.scanCode({
      success: (res) => {
        const parsed = parseScanResult(res.result || '')
        if (parsed.kind !== 'WAYBILL') {
          feedbackScan('error', hint)
          resolve(null)
          return
        }
        resolve(parsed)
      },
      fail: () => {
        uni.showToast({ title: '已取消扫码', icon: 'none' })
        resolve(null)
      },
    })
    // #endif
  })
}
