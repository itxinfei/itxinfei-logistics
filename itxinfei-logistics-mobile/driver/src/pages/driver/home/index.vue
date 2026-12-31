<template>
  <view class="page driver-home">
    <!-- 中性头部：品牌红只留小面积点缀，不再铺满渐变 hero -->
    <view class="head">
      <view class="head-top">
        <text class="brand"><text class="accent-dot">·</text>心飞物流 · 司机端</text>
        <text class="head-date t-aux">{{ today }}</text>
      </view>
      <text class="greeting t-title">您好，{{ displayName }}</text>
      <text class="head-sub t-aux">今日运输任务与车辆定位</text>
    </view>

    <!-- 常驻定位上报状态条：正常 / 定位延迟 / 离线队列 N 条，失败不再静默 -->
    <view class="report-bar" role="status" aria-live="polite">
      <view class="report-dot" :class="reportStatus"></view>
      <view class="report-body">
        <text class="report-title">{{ statusTitle }}</text>
        <text class="report-desc t-aux">{{ statusDesc }}</text>
      </view>
      <u-button
        size="small"
        type="primary"
        :plain="true"
        :text="pushing ? '上报中' : '立即上报'"
        :loading="pushing"
        :disabled="pushing"
        @click="flushAndReport"
      />
    </view>
    <view class="report-switch">
      <text class="t-body">每 10 秒自动上报位置</text>
      <u-switch :value="reporting" activeColor="var(--c-primary)" @change="toggleReportDebounced" />
    </view>

    <!-- 计数三态：失败显示「—」与重试，不把失败伪装成 0 -->
    <view class="card stat-card">
      <view class="stat-item" @click="goWait">
        <text class="stat-num">{{ countState !== 'ok' ? '—' : waitCount }}</text>
        <text class="stat-label t-tip">待提货</text>
      </view>
      <view class="stat-item" @click="goOnTheWay">
        <text class="stat-num">{{ countState !== 'ok' ? '—' : onTheWayCount }}</text>
        <text class="stat-label t-tip">在途任务</text>
      </view>
      <view class="stat-item" @click="goHistory">
        <text class="stat-num">{{ countState !== 'ok' ? '—' : doneCount }}</text>
        <text class="stat-label t-tip">已完成</text>
      </view>
    </view>
    <view v-if="countState === 'fail'" class="fail-line">
      <text class="t-aux">任务数暂不可用</text>
      <u-button size="mini" :plain="true" text="重试" @click="loadCount" />
    </view>

    <!-- 证照到期提醒（CMP-01）：只列本人未处理项；无预警不占版面 -->
    <view v-if="licenseState === 'ok' && licenseList.length > 0" class="card warn-card">
      <text class="warn-title t-body">证照到期提醒</text>
      <view v-for="item in licenseList" :key="item.id" class="warn-row">
        <text class="warn-name t-body">{{ item.licenseType }}</text>
        <view class="warn-side">
          <text class="warn-due" :class="dueClass(item)">{{ dueText(item) }}</text>
          <!-- Q-X40：换证在途只展示状态；其余未处理项可提交换证申请（受理凭证可空） -->
          <view v-if="item.status === LICENSE_STATUS.RENEWING" class="warn-cta">
            <u-button size="mini" :plain="true" text="换证在途" disabled />
          </view>
          <view v-else-if="item.status !== LICENSE_STATUS.HANDLED" class="warn-cta">
            <u-button
              size="mini"
              type="warning"
              text="我要换证"
              :loading="renewingId === item.id"
              :disabled="renewingId === item.id"
              @click="applyRenew(item)"
            />
          </view>
        </view>
      </view>
    </view>
    <view v-else-if="licenseState === 'fail'" class="fail-line">
      <text class="t-aux">{{ licenseError }}</text>
      <u-button size="mini" :plain="true" text="重试" @click="loadLicense" />
    </view>

    <!-- 调度指令（MSG-03）：未读才占版面；「确认收到」写回执，调度工作台可见送达状态 -->
    <view v-if="notifyState === 'ok' && notifyList.length > 0" class="card notify-card">
      <view class="notify-head">
        <text class="notify-title t-sub">新的调度指令</text>
        <view class="notify-side">
          <text class="t-aux">{{ notifyCount }} 条未读</text>
          <u-button size="mini" :plain="true" text="查看全部" @click="goNotify" />
        </view>
      </view>
      <view v-for="item in notifyList" :key="item.id" class="notify-row">
        <view class="notify-body">
          <text class="notify-name t-body">{{ item.title }}</text>
          <text class="notify-desc t-aux">{{ item.content }}</text>
          <text class="notify-time t-tip">{{ item.createTime }}</text>
        </view>
        <u-button
          size="mini"
          type="primary"
          :plain="item.ackedFlag !== 1"
          :text="item.ackedFlag === 1 ? '已确认' : '确认收到'"
          :disabled="item.ackedFlag === 1 || ackingId === item.id"
          :loading="ackingId === item.id"
          @click="ackItem(item)"
        />
      </view>
    </view>

    <!-- 单手主操作：流内居中的主 CTA（非 fixed 底栏），热区不小于主按钮标尺，与 courier/customer 结构不同 -->
    <view class="main-cta-wrap">
      <text class="cta-hint t-aux">当前最优先</text>
      <u-button
        type="primary"
        shape="circle"
        :text="primaryCtaText"
        :customStyle="ctaStyle"
        @click="goPrimary"
      />
      <text class="cta-note t-tip">户外单手操作 · 待提货任务一键直达</text>
    </view>

    <!-- 次级入口：4 列图标宫格（与客户/快递员端统一），点击处理函数不变；主 CTA 仍保留流内、不做 fixed 底栏 -->
    <view class="card sub-grid-card">
      <text class="grid-title">常用功能</text>
      <view class="sub-grid">
        <view class="sub-grid-item" hover-class="sub-grid-item-hover" @click="goOnTheWay">
          <view class="sub-grid-icon"><u-icon name="list" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="sub-grid-text">在途任务</text>
        </view>
        <view class="sub-grid-item" hover-class="sub-grid-item-hover" @click="goCar">
          <view class="sub-grid-icon"><u-icon name="map" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="sub-grid-text">车辆信息</text>
        </view>
        <view class="sub-grid-item" hover-class="sub-grid-item-hover" @click="goHistory">
          <view class="sub-grid-icon"><u-icon name="clock" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="sub-grid-text">历史任务</text>
        </view>
        <view class="sub-grid-item" hover-class="sub-grid-item-hover" @click="onScanException">
          <view class="sub-grid-icon"><u-icon name="error-circle" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="sub-grid-text">扫单报异常</text>
        </view>
      </view>
    </view>

    <ErrorBar :message="errorMsg" />

    <!-- 改道补发弹窗（M3《113》§SPEC-3.2.1）：断线重连/再次进 App 时拉待推箱，
         同一排线同一版本只自动弹一次；未读站内信仍在消息中心可回看 -->
    <RouteChangeModal
      :visible="routeModalVisible"
      :notice="routeNotice"
      @view="onRouteView"
      @later="onRouteLater"
    />
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onUnmounted } from 'vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import RouteChangeModal from '@shared/ui/RouteChangeModal.vue'
import { onShow } from '@dcloudio/uni-app'
import {
  cargoWait,
  cargoOnTheWay,
  cargoHistory,
  locationPush,
  userProfile,
  licenseReminderMy,
  licenseRenewApply,
  type LicenseReminderItem,
} from '@/common/api/driver'
import { getOfflineQueue } from '@/common/utils/offline'
import {
  notifyUnreadCount,
  notifyPage,
  notifyAck,
  notifyLastRouteUpdate,
  type NotifyItem,
  type DriverRouteChangeNotice,
} from '@/common/api/notify'
import { hasShownRouteChange, markRouteChangeShown } from '@/common/utils/routeChangeShown'
import { flushQueue } from '@/common/utils/flushQueue'
import { useUserStore } from '@/common/store/user'
import { maskName } from '@/common/utils/desensitive'
import { safeReLaunch } from '@/common/nav.js'
import { scanWaybill } from '@shared/scan/scan-code'

const userStore = useUserStore()
const userInfo = computed(() => userStore.userInfo)
// 姓名优先取登录态；演示/免登录场景登录态为空，回落到 userProfile 拉到的姓名，最后才用「司机」
// （maskName 对空值统一返回 '-'，不能靠 || 兜底）
const profileName = ref('')
const displayName = computed(() => {
  const name = userInfo.value?.name || profileName.value
  return name ? maskName(name) : '司机'
})
const today = computed(() => {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
})

const waitCount = ref(0)
const onTheWayCount = ref(0)
const doneCount = ref(0)
const countState = ref<'loading' | 'ok' | 'fail'>('loading')
const truckId = ref('')
const errorMsg = ref('')

// ============ 证照到期提醒：只影响提示卡，失败/为空都不阻塞主任务流 ============
const licenseState = ref<'loading' | 'ok' | 'fail'>('loading')
const licenseList = ref<LicenseReminderItem[]>([])
const licenseError = ref('证照提醒暂不可用')

// 证照提醒状态：与后端 LicenseReminderStatus 枚举一一对应（0待处理/1已提醒/2已处理/3换证在途）
const LICENSE_STATUS = { PENDING: 0, REMINDED: 1, HANDLED: 2, RENEWING: 3 } as const
const renewingId = ref('')

function dueText(item: LicenseReminderItem): string {
  const days = Number(item.remainingDays)
  if (!Number.isFinite(days)) return item.dueDate || '到期日未知'
  if (days < 0) return `已过期 ${Math.abs(days)} 天`
  if (days === 0) return '今天到期'
  return `${days} 天后到期`
}

function dueClass(item: LicenseReminderItem): string {
  const days = Number(item.remainingDays)
  // 已过期用错误色，其余按档位：7 天内橙色，更远仅文字弱化
  if (Number.isFinite(days) && days <= 0) return 'is-expired'
  if (Number.isFinite(days) && days <= 7) return 'is-soon'
  return ''
}

async function loadLicense() {
  licenseState.value = 'loading'
  try {
    const res = await licenseReminderMy()
    licenseList.value = Array.isArray(res) ? res : []
    licenseState.value = 'ok'
  } catch (e: any) {
    licenseList.value = []
    licenseError.value = e?.message ? `证照提醒加载失败：${e.message}` : '证照提醒暂不可用'
    licenseState.value = 'fail'
    errorMsg.value = licenseError.value
  }
}

/**
 * 提交换证申请（Q-X40）：该提醒进入「换证在途」临时态。
 * 失败提示由请求封装统一弹出，这里不再重复 toast；成功后重拉列表反映最新状态。
 */
async function applyRenew(item: LicenseReminderItem) {
  if (renewingId.value) return
  const res: any = await new Promise((resolve) => {
    uni.showModal({
      title: '我要换证',
      content: `为「${item.licenseType}」提交换证申请？`,
      placeholderText: '受理凭证/审批单号（可空）',
      editable: true,
      confirmText: '提交',
      cancelText: '取消',
      success: (r) => resolve(r),
      fail: () => resolve({ confirm: false }),
    })
  })
  if (!res.confirm) return
  const voucher = String(res.content ?? '').trim()
  renewingId.value = item.id
  try {
    await licenseRenewApply(item.id, voucher)
    uni.showToast({ title: '已提交换证申请', icon: 'success' })
    await loadLicense()
  } catch (e: any) {
    // 请求封装已弹出失败 toast；此处同步挂到页面错误条，保证留痕且不静默（UI 守卫 R1）
    errorMsg.value = e?.message ? `换证申请未提交：${e.message}` : '换证申请未提交，请稍后重试'
  } finally {
    renewingId.value = ''
  }
}

// ============ 调度指令（MSG-03）：未读数 + 未读指令 + 确认回执 ============
const notifyState = ref<'loading' | 'ok' | 'fail'>('loading')
const notifyCount = ref(0)
const notifyList = ref<NotifyItem[]>([])
const ackingId = ref('')

async function loadNotify() {
  notifyState.value = 'loading'
  try {
    // 只取未读的调度指令（type=2）：首页不承担完整消息中心职责，够用即可
    const [count, page] = await Promise.all([
      notifyUnreadCount(),
      notifyPage({ pageNum: 1, pageSize: 5, readFlag: 0, type: 2 }),
    ])
    notifyCount.value = Number(count) || 0
    notifyList.value = page?.list || []
    notifyState.value = 'ok'
  } catch {
    // 消息是辅助通道：失败不占版面、不报错打扰，下次 onShow 再试
    notifyList.value = []
    notifyState.value = 'fail'
  }
}

async function ackItem(item: NotifyItem) {
  if (item.ackedFlag === 1 || ackingId.value) return
  ackingId.value = String(item.id)
  try {
    await notifyAck(item.id)
    uni.showToast({ title: '已确认收到', icon: 'success' })
    await loadNotify()
  } catch {
    // 列表保持原样供重试；请求层只保证网络/鉴权类失败有提示，这里补一条明确反馈，避免点了没反应
    uni.showToast({ title: '确认失败，请重试', icon: 'none' })
  } finally {
    ackingId.value = ''
  }
}

// ============ 改道补发（M3《113》§SPEC-3.2.1）：拉 Redis 待推箱 + 本地防重复 ============
const routeNotice = ref<DriverRouteChangeNotice | null>(null)
const routeModalVisible = ref(false)

function goNotify() {
  uni.navigateTo({ url: '/pages/driver/notify/index' })
}

/**
 * 断线重连/再次进 App 时拉一次待推箱：有改道且该「排线+版本」没弹过才弹。
 * 已弹过的不再打扰——待推箱后端 TTL 7 天只读不删，靠本地标记去重。
 */
async function maybePopupRouteChange() {
  if (routeModalVisible.value) return
  try {
    const n = await notifyLastRouteUpdate()
    if (!n || n.routePlanId == null) return
    const version = n.routeVersion ?? '-'
    if (hasShownRouteChange(n.routePlanId, version)) return
    routeNotice.value = n
    routeModalVisible.value = true
  } catch {
    // guard-allow R1: 待推箱读取失败按「无需补发」处理；改道站内信仍在消息中心未读，不重复打扰司机
  }
}

function markAndClose() {
  const n = routeNotice.value
  if (n && n.routePlanId != null) markRouteChangeShown(n.routePlanId, n.routeVersion ?? '-')
  routeModalVisible.value = false
}

function onRouteView() {
  markAndClose()
  goOnTheWay()
}

function onRouteLater() {
  markAndClose()
}

// ============ 定位上报：状态条 + 离线队列 ============
const reporting = ref(false)
const pushing = ref(false)
// 补传互斥锁：silentFlush（onShow 自动）与 flushAndReport（手动）共用，避免并发重复发送同 id
const flushing = ref(false)
const reportStatus = ref<'idle' | 'ok' | 'delay' | 'offline'>('idle')
const offlineCount = ref(0)
const lastPushAt = ref('')
let timer: any = null

const statusTitle = computed(() => {
  if (reportStatus.value === 'ok') return '定位上报正常'
  if (reportStatus.value === 'delay') return '定位获取延迟'
  if (reportStatus.value === 'offline') return `离线队列 ${offlineCount.value} 条待补传`
  return '定位上报未开启'
})
const statusDesc = computed(() => {
  if (reportStatus.value === 'ok') return lastPushAt.value ? `最近上报 ${lastPushAt.value}` : '车辆位置已同步'
  if (reportStatus.value === 'delay') return '请检查定位权限与 GPS 信号'
  if (reportStatus.value === 'offline') return '网络恢复后点「立即上报」补传'
  return '开启自动上报，或点「立即上报」手动同步一次'
})
const primaryCtaText = computed(() =>
  countState.value === 'fail' ? '查看待提货任务' : `查看待提货任务${waitCount.value ? '（' + waitCount.value + '）' : ''}`
)
const ctaStyle = { height: 'var(--s-13)', minHeight: 'var(--s-13)', fontSize: 'var(--f-sub)' }

function refreshQueue() {
  try {
    offlineCount.value = getOfflineQueue().length
  } catch (e) {
    offlineCount.value = 0
    errorMsg.value = '离线队列读取失败，请重启应用后重试'
  }
  if (offlineCount.value > 0) reportStatus.value = 'offline'
}

function getLocation(): Promise<{ lng: number; lat: number }> {
  return new Promise((resolve, reject) => {
    uni.getLocation({
      type: 'wgs84',
      success: (res) => resolve({ lng: res.longitude, lat: res.latitude }),
      fail: () => reject(new Error('定位获取失败')),
    })
  })
}

function clockText() {
  const d = new Date()
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

// manual=true 时给一次确证反馈；定时上报只更新状态条，避免每 10 秒弹窗
async function pushOnce(manual = false) {
  if (pushing.value) return
  pushing.value = true
  try {
    const loc = await getLocation()
    await locationPush({
      businessId: userInfo.value?.id || '',
      name: userInfo.value?.name || '',
      phone: userInfo.value?.phone || '',
      licensePlate: userInfo.value?.licensePlate || '',
      type: 'truck',
      lng: loc.lng,
      lat: loc.lat,
      currentTime: new Date().toISOString(),
      team: userInfo.value?.team || '',
      transportTaskId: '',
      coordSystem: 'WGS84',
      source: 'MOBILE',
    })
    errorMsg.value = ''
    reportStatus.value = 'ok'
    lastPushAt.value = clockText()
    if (manual) uni.showToast({ title: '位置已上报', icon: 'success' })
  } catch (e: any) {
    const locationFailed = /定位获取失败/.test(String(e?.message || ''))
    errorMsg.value = locationFailed
      ? '定位获取失败，请检查定位权限与 GPS 信号'
      : '上报失败，已加入离线队列，待网络恢复补传'
    reportStatus.value = locationFailed ? 'delay' : 'offline'
  } finally {
    pushing.value = false
    refreshQueue()
  }
}

// 先补传离线队列，再上报当前位置；逐条移除成功项
async function flushAndReport() {
  if (flushing.value) return
  flushing.value = true
  try {
    await flushAndReportLocked()
  } finally {
    flushing.value = false
  }
}

async function flushAndReportLocked() {
  const queued = getOfflineQueue()
  if (!queued.length) {
    await pushOnce(true)
    return
  }
  // 统一走 flushQueue：仅 HTTP 2xx 判成功、失败保留、同 id 幂等去重
  const r = await flushQueue()
  const ok = r.ok
  const fail = r.fail
  if (r.unauthorized > 0) {
    errorMsg.value = '登录已过期，请重新登录后补传'
  } else if (fail > 0) {
    errorMsg.value = `仍有 ${fail} 条定位未补传，请稍后重试`
  }
  refreshQueue()
  if (fail === 0 && r.unauthorized === 0) errorMsg.value = ''
  uni.showToast({
    title: r.unauthorized > 0
      ? '登录已过期，请重新登录后补传'
      : fail
        ? `补传 ${ok} 条，${fail} 条仍待补传`
        : `已补传 ${ok} 条`,
    icon: 'none',
  })
  await pushOnce(false)
}

// 防抖：开关连点不重复起定时器，也不重复立即上报
function debounce<T extends (...args: any[]) => void>(fn: T, wait = 300) {
  let t: any = null
  return (...args: Parameters<T>) => {
    if (t) clearTimeout(t)
    t = setTimeout(() => fn(...args), wait)
  }
}

function toggleReport(val: boolean) {
  reporting.value = val
  if (timer) {
    clearInterval(timer)
    timer = null
  }
  if (val) {
    pushOnce(false)
    timer = setInterval(() => pushOnce(false), 10000)
  } else {
    reportStatus.value = 'idle'
  }
}
const toggleReportDebounced = debounce((val: boolean) => toggleReport(val), 300)

function goWait() {
  uni.switchTab({ url: '/pages/driver/task/wait' })
}
function goPrimary() {
  goWait()
}
function goOnTheWay() {
  uni.navigateTo({ url: '/pages/driver/task/onTheWay' })
}
function goHistory() {
  uni.navigateTo({ url: '/pages/driver/task/history' })
}

// 扫单报异常：扫主运单条码直达异常上报页，按 Q-4=A 保持在线提交
async function onScanException() {
  const parsed = await scanWaybill('请扫面单主运单条码')
  if (!parsed) return
  uni.navigateTo({
    url: '/pages/driver/exception/report?tranOrderId=' + encodeURIComponent(parsed.orderNo),
  })
}

// 车辆随运输任务走；预取失败不阻塞，点击入口时兜底再取
async function goCar() {
  let id = truckId.value
  if (!id) {
    try {
      const p = await userProfile()
      id = p?.truckId || ''
    } catch (e) {
      errorMsg.value = '车辆信息暂不可用，请稍后重试'
    }
  }
  uni.navigateTo({ url: '/pages/driver/car/info' + (id ? '?id=' + id : '') })
}

async function loadCount() {
  countState.value = 'loading'
  try {
    const [waitRes, onRes, doneRes] = await Promise.all([
      cargoWait({ page: 1, pagesize: 1 }),
      cargoOnTheWay(),
      cargoHistory({ page: 1, pagesize: 1 }),
    ])
    waitCount.value = (waitRes && waitRes.counts) || 0
    onTheWayCount.value = onRes && typeof onRes === 'object' && Object.keys(onRes).length > 0 ? 1 : 0
    doneCount.value = (doneRes && doneRes.counts) || 0
    countState.value = 'ok'
  } catch (e) {
    countState.value = 'fail'
    errorMsg.value = '任务数暂不可用，点重试再试一次'
  }
}

async function loadTruck() {
  try {
    const p = await userProfile()
    truckId.value = p?.truckId || ''
    profileName.value = p?.name || ''
  } catch (e) {
    errorMsg.value = '车辆信息预取失败，进入车辆页时会重试'
  }
}

// 静默补传：onShow 自动尝试，失败保留队列、不打扰（401 会话内只提示一次）
// 与 courier/customer 对齐；司机端原为离线队列唯一闭环端，补齐自动触发
let offlineAuthNotified = false
async function silentFlush() {
  // 与立即上报/手动补传共用 flushing 锁，避免并发导致同 id 重复发送
  if (flushing.value) return
  if (!getOfflineQueue().length) return
  flushing.value = true
  let r
  try {
    r = await flushQueue()
  } finally {
    flushing.value = false
  }
  refreshQueue()
  if (r.unauthorized > 0) {
    if (!offlineAuthNotified) {
      offlineAuthNotified = true
      uni.showToast({ title: '登录已过期，请重新登录后补传', icon: 'none' })
    }
  } else if (r.ok > 0) {
    uni.showToast({ title: `已补传 ${r.ok} 条`, icon: 'none' })
  }
}

onShow(() => {
  // 未登录不进首页取数，直接回登录页（请求层 401 也会兜底，这里提前拦一次）
  if (!userStore.isLogin) {
    // reLaunch 与并发导航竞态时会被取消并 reject，由 safeReLaunch 静默处理
    safeReLaunch('/pages/driver/login/index')
    return
  }
  loadCount()
  loadTruck()
  loadLicense()
  loadNotify()
  maybePopupRouteChange()
  refreshQueue()
  silentFlush()
})
onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>

<style lang="scss" scoped>
.head {
  /* custom 导航页自行让出刘海/状态栏高度，与 courier/customer 首页一致；普通 H5 浏览器 inset 为 0，不多留间距 */
  padding: calc(var(--s-5) + env(safe-area-inset-top)) var(--s-1) var(--s-6);
  display: flex;
  flex-direction: column;
}
.head-top { display: flex; justify-content: space-between; align-items: center; }
.brand { font-size: var(--f-aux); color: var(--c-text-2); }
.greeting { margin-top: var(--s-4); }
.head-sub { margin-top: var(--s-1); }
.report-bar {
  display: flex;
  align-items: center;
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-md);
  padding: var(--s-4);
  margin-bottom: var(--s-3);
}
.report-dot {
  width: var(--s-3);
  height: var(--s-3);
  border-radius: var(--r-round);
  background: var(--c-text-4);
  margin-right: var(--s-3);
  flex-shrink: 0;
}
.report-dot.ok { background: var(--c-success); }
.report-dot.delay { background: var(--c-warning); }
.report-dot.offline { background: var(--c-error); }
.report-body { flex: 1; display: flex; flex-direction: column; min-width: 0; }
.report-title { font-size: var(--f-body); font-weight: var(--fw-semibold); color: var(--c-text-1); }
.report-desc { margin-top: var(--s-1); }
.report-switch {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 0 var(--s-1) var(--s-4);
}
.stat-card { display: flex; }
.stat-item { flex: 1; display: flex; flex-direction: column; align-items: center; }
.stat-num {
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
  line-height: var(--lh-tight);
  color: var(--c-text-1);
}
.stat-label { margin-top: var(--s-2); }
.fail-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 var(--s-2) var(--s-4);
}
.warn-card {
  display: flex;
  flex-direction: column;
}
.warn-title { font-weight: var(--fw-semibold); color: var(--c-text-1); }
/* 调度指令卡（MSG-03）：与证照卡同构，标题左侧强调、右侧给回执按钮 */
.notify-card {
  display: flex;
  flex-direction: column;
}
.notify-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--s-3);
}
.notify-title { font-weight: var(--fw-semibold); color: var(--c-text-1); }
.notify-side {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  flex-shrink: 0;
}
.notify-row {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--s-3);
  margin-top: var(--s-3);
  padding-top: var(--s-3);
  border-top: 1rpx solid var(--c-border);
}
.notify-body {
  display: flex;
  flex: 1 1 0;
  min-width: 0;
  flex-direction: column;
  gap: var(--s-1);
}
.notify-name { color: var(--c-text-1); }
.notify-desc { line-height: var(--lh-body); }
.warn-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--s-3);
  margin-top: var(--s-3);
}
.warn-name { color: var(--c-text-2); }
.warn-side {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  flex-shrink: 0;
}
/* mini 按钮视觉不变，点击热区四周各扩 --s-1（约 4px），户外单手误触更少 */
.warn-cta {
  position: relative;
}
.warn-cta::before {
  content: "";
  position: absolute;
  top: calc(var(--s-1) * -1);
  right: calc(var(--s-1) * -1);
  bottom: calc(var(--s-1) * -1);
  left: calc(var(--s-1) * -1);
}
.warn-due { color: var(--c-text-3); font-size: var(--f-aux); flex-shrink: 0; }
.warn-due.is-soon { color: var(--c-warning); }
.warn-due.is-expired { color: var(--c-error); }
.main-cta-wrap {
  margin-top: var(--s-9);
  display: flex;
  flex-direction: column;
  align-items: center;
}
.cta-hint { margin-bottom: var(--s-3); }
.cta-note { margin-top: var(--s-3); }
/* tabBar 根页底部留白与客户/快递员端对齐，避开原生栏 + 安全区 */
.driver-home {
  padding-bottom: calc(var(--tabbar-h) + var(--s-6) + env(safe-area-inset-bottom));
}
/* 次级入口：4 列图标宫格 */
.sub-grid-card { margin-top: var(--s-6); }
.grid-title {
  display: block;
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
  margin-bottom: var(--s-3);
}
.sub-grid { display: flex; }
.sub-grid-item {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--s-3) 0;
  border-radius: var(--r-md);
  transition: transform 100ms var(--ease-out), background-color 150ms ease;
}
.sub-grid-item-hover {
  transform: scale(var(--tap-scale));
  background: var(--c-primary-light);
}
.sub-grid-icon {
  width: var(--s-13);
  height: var(--s-13);
  border-radius: var(--r-md);
  background: var(--c-primary-light);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: var(--s-2);
}
.sub-grid-text {
  font-size: var(--f-aux);
  color: var(--c-text-2);
  text-align: center;
}
</style>
