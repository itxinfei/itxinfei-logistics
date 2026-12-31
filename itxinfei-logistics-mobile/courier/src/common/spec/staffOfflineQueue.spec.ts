// 《110》§2.4 队列核心行为单测：容量上限、退避转人工、清老数据、可同步窗口
import { beforeEach, describe, expect, it } from 'vitest'
import {
  CAPACITY_LIMITS,
  DISK_WARN_BYTES,
  STAFF_OFFLINE_QUEUE_KEY,
  GPS_RETENTION_MS,
  MAX_AUTO_RETRIES,
  SUCCESS_RETENTION_MS,
  checkCapacity,
  countPending,
  enqueue,
  getQueue,
  isOverDiskLimit,
  markFailed,
  markSucceeded,
  takeSyncable,
  totalSizeBytes,
  type StaffOfflineItem,
} from '@shared/queue/staffOfflineQueue'

const now = Date.now()

function seed(items: Partial<StaffOfflineItem>[]): void {
  const list: StaffOfflineItem[] = items.map((i) => ({
    id: i.id ?? `${Math.random()}`,
    opType: i.opType ?? 'PICKUP_VERIFY',
    orderNo: i.orderNo ?? 'XF0001',
    bizId: i.bizId ?? '1',
    payload: i.payload ?? {},
    photoPaths: i.photoPaths ?? [],
    synced: i.synced ?? 0,
    retryCount: i.retryCount ?? 0,
    nextRetryAt: i.nextRetryAt ?? now,
    createdAt: i.createdAt ?? now,
    sizeBytes: i.sizeBytes ?? 0,
  }))
  ;(globalThis as any).uni.setStorageSync(STAFF_OFFLINE_QUEUE_KEY, list)
}

beforeEach(() => {
  const store: Record<string, unknown> = {}
  ;(globalThis as any).uni = {
    getStorageSync: (key: string) => store[key],
    setStorageSync: (key: string, value: unknown) => {
      store[key] = value
    },
  }
})

describe('容量上限', () => {
  it('PICKUP_VERIFY 达到 5000 上限后拒绝入队并给出原因', () => {
    expect(CAPACITY_LIMITS.PICKUP_VERIFY).toBe(5000)
    seed(Array.from({ length: 5000 }, (_, n) => ({ orderNo: `XF${n}`, synced: 0 })))
    expect(checkCapacity('PICKUP_VERIFY')).toBe(false)
    const r = enqueue({
      opType: 'PICKUP_VERIFY',
      orderNo: 'XF9999',
      bizId: '9999',
      payload: {},
      photoPaths: [],
      sizeBytes: 0,
    })
    expect(r.ok).toBe(false)
    expect(r.reason).toContain('5000')
  })

  it('INBOUND_ARRIVE 独立容量档 2000，满额拒绝入队并提示去同步', () => {
    expect(CAPACITY_LIMITS.INBOUND_ARRIVE).toBe(2000)
    seed(Array.from({ length: 2000 }, (_, n) => ({ orderNo: `IN${n}`, opType: 'INBOUND_ARRIVE' as const, synced: 0 as const })))
    expect(checkCapacity('INBOUND_ARRIVE')).toBe(false)
    const r = enqueue({
      opType: 'INBOUND_ARRIVE',
      orderNo: 'IN9999',
      bizId: '9999',
      payload: { orderId: '9999' },
      photoPaths: [],
      sizeBytes: 0,
    })
    expect(r.ok).toBe(false)
    expect(r.reason).toContain('2000')
    // 两类各自计数：核销档不受入库档占满影响
    expect(checkCapacity('PICKUP_VERIFY')).toBe(true)
  })

  it('GPS_REPORT 不受容量限制', () => {
    expect(checkCapacity('GPS_REPORT')).toBe(true)  })
})

describe('失败重试与转人工', () => {
  const failure = { opType: 'PICKUP_VERIFY', orderNo: 'XF0001', reason: '网络异常' }

  it('前三次失败进入退避重试，第四次转人工不再自动重试', () => {
    seed([{ orderNo: 'XF0001', synced: 0, retryCount: 0, nextRetryAt: now }])
    const t0 = Date.now()
    const r1 = markFailed([failure])
    expect(r1.retried).toBe(1)
    expect(r1.manual).toHaveLength(0)
    expect(getQueue()[0].retryCount).toBe(1)
    // 首次失败进入 1 分钟退避（实现内取调用时刻，允许毫秒级漂移）
    const next = getQueue()[0].nextRetryAt
    expect(next).toBeGreaterThanOrEqual(t0 + 60 * 1000)
    expect(next).toBeLessThanOrEqual(Date.now() + 60 * 1000)

    markFailed([failure])
    markFailed([failure])
    const r4 = markFailed([failure])
    expect(r4.retried).toBe(0)
    expect(r4.manual).toHaveLength(1)
    const item = getQueue()[0]
    expect(item.synced).toBe(2)
    expect(item.retryCount).toBe(4)
    // 已转人工：不再进入可同步窗口
    expect(takeSyncable().length).toBe(0)
  })

  it('自动重试上限为 3 次；retryCount=3 仍等待第 4 次尝试，第 4 次失败后才停', () => {
    expect(MAX_AUTO_RETRIES).toBe(3)
    seed([{ orderNo: 'R1', synced: 2, retryCount: 3, nextRetryAt: now }])
    expect(takeSyncable().map((i) => i.orderNo)).toEqual(['R1'])
    markFailed([{ opType: 'PICKUP_VERIFY', orderNo: 'R1', reason: 'x' }])
    expect(getQueue()[0].retryCount).toBe(4)
    expect(takeSyncable().length).toBe(0)
  })

  it('成功标记含幂等跳过语义，失败明细只影响对应条目', () => {
    seed([
      { orderNo: 'A1', synced: 0 },
      { orderNo: 'A2', synced: 2, retryCount: 3 }, // 已重试 3 次，再失败即第 4 次转人工
    ])
    markSucceeded([{ opType: 'PICKUP_VERIFY', orderNo: 'A1' }])
    const failed = markFailed([{ opType: 'PICKUP_VERIFY', orderNo: 'A2', reason: 'x' }])
    expect(failed.manual).toHaveLength(1)
    // 转人工条目仍保留本地（synced=2），计入待处理，由弹窗/指示器呈现
    expect(countPending()).toBe(1)
  })
})

describe('清老数据', () => {
  it('成功记录超 7 天删除；GPS 超 24 小时删除；待同步旧数据保留', () => {
    seed([
      { id: 's1', orderNo: 'S1', synced: 1, createdAt: now - SUCCESS_RETENTION_MS - 1 },
      { id: 'g1', opType: 'GPS_REPORT', orderNo: '', synced: 1, createdAt: now - GPS_RETENTION_MS - 1 },
      { id: 'p1', orderNo: 'P1', synced: 0, createdAt: now - SUCCESS_RETENTION_MS * 2 },
    ])
    const kept = getQueue()
    expect(kept.map((i) => i.id)).toEqual(['p1'])
  })
})

describe('可同步窗口与占用', () => {
  it('只取 synced∈{0,2} 且已到重试时间的条目，单类最多 100', () => {
    seed([
      ...Array.from({ length: 120 }, (_, n) => ({ id: `b${n}`, orderNo: `B${n}`, synced: 0 })),
      {
        id: 'future',
        orderNo: 'F1',
        opType: 'DISPATCH_DRAG',
        synced: 0,
        nextRetryAt: now + 60 * 1000,
      },
      { id: 'done', orderNo: 'D1', synced: 1 },
    ])
    expect(takeSyncable().length).toBe(100)
  })

  it('磁盘占用按 sizeBytes 汇总，超 50MB 触发预警', () => {
    expect(DISK_WARN_BYTES).toBe(50 * 1024 * 1024)
    seed([{ sizeBytes: DISK_WARN_BYTES + 1 }])
    expect(totalSizeBytes()).toBe(DISK_WARN_BYTES + 1)
    expect(isOverDiskLimit()).toBe(true)
  })
})
