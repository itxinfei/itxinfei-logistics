<template>
  <view class="page courier-home">
    <!-- 中性标题区：品牌 + 问候；不再用红渐变 hero 承载白字 -->
    <view class="home-head">
      <text class="head-brand t-aux">心飞物流 · 快递员工作台</text>
      <text class="t-title head-greeting">您好，快递员</text>
      <text class="t-aux head-sub">取件派件 · 扫码接单 · 实时追踪</text>
    </view>

    <ErrorBar :message="errorMsg" />

    <!-- 弱网提示（《110》§2.4）：仅弱网出现，常显不抢焦点；容量超限转红色告警 -->
    <WeaknetBanner
      :weaknet="weaknet"
      :pending-count="staffPending"
      :over-capacity="overCapacity"
      :syncing="staffSyncing"
    />

    <!-- 作业端第一步：扫码。主按钮 ≥96rpx，删掉只赋值不加载数据的装饰 u-tabs -->
    <view class="card scan-cta card-press">
      <text class="t-sub scan-label">开始作业</text>
      <u-button
        type="primary"
        text="扫码接单"
        shape="circle"
        :customStyle="ctaStyle"
        @click="onScan"
      />
      <text class="t-tip scan-hint">扫面单直接验视揽收，扫客户取件码直接核销</text>
    </view>

    <!-- 取派任务量：失败给可见文案与重试，不把失败伪装成 0 -->
    <view class="card stat-card">
      <view class="stat-item">
        <text class="stat-num">{{ statFailed ? '—' : pickupCount }}</text>
        <text class="stat-label">取件任务</text>
      </view>
      <view class="stat-divider"></view>
      <view class="stat-item">
        <text class="stat-num">{{ statFailed ? '—' : dispatchCount }}</text>
        <text class="stat-label">派件任务</text>
      </view>
    </view>
    <view v-if="statFailed" class="stat-error">
      <text class="t-tip">任务数暂不可用</text>
      <u-button type="primary" plain size="mini" text="重试" @click="loadCount" />
    </view>

    <!-- 离线队列（DRV-04）：有积压才出现；补传失败保留记录，不静默丢弃 -->
    <view v-if="queueCount > 0" class="offline-bar">
      <text class="t-tip">{{ queueCount }} 条操作待补传（断网时已存本地）</text>
      <u-button type="primary" plain size="mini" text="立即补传" :loading="flushing" @click="manualFlush" />
    </view>

    <!-- 弱网队列指示器（《110》§2.4）：与上方 DRV-04 通用队列并存，点进离线中心 -->
    <view v-if="staffPending > 0" class="offline-row">
      <OfflineQueueIndicator :count="staffPending" @open-detail="goOfflineCenter" />
    </view>

    <!-- 常用功能：原“扫单交接/异常”按钮行与三宫格合并为一张宫格卡，动作与处理函数不变 -->
    <view class="card func-card">
      <text class="func-title">常用功能</text>
      <view class="func-grid">
        <view class="func-item" hover-class="func-item-hover" @click="goTab('pages/courier/task/list')">
          <view class="func-icon"><u-icon name="list" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="func-text">我的任务</text>
        </view>
        <view class="func-item" hover-class="func-item-hover" @click="goTerminalRoute">
          <view class="func-icon"><u-icon name="map" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="func-text">今日路线</text>
        </view>
        <view class="func-item" hover-class="func-item-hover" @click="onScanHandover">
          <view class="func-icon"><u-icon name="scan" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="func-text">扫单交接</text>
        </view>
        <view class="func-item" hover-class="func-item-hover" @click="goWarehousing">
          <view class="func-icon"><u-icon name="grid" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="func-text">批量入库</text>
        </view>
        <view class="func-item" hover-class="func-item-hover" @click="onScanException">
          <view class="func-icon"><u-icon name="error-circle" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="func-text">扫单报异常</text>
        </view>
        <view class="func-item" hover-class="func-item-hover" @click="goStats">
          <view class="func-icon"><u-icon name="star" size="24" color="var(--c-primary)"></u-icon></view>
          <text class="func-text">绩效统计</text>
        </view>
      </view>
    </view>

    <!-- 作业流程指引：纯说明，四步均对应上方真实功能，不编造业务数据 -->
    <view class="card flow-card">
      <text class="func-title">作业流程</text>
      <view class="flow-steps">
        <view class="flow-step"><text class="flow-no">1</text><text class="flow-text">扫码接单，验视揽收</text></view>
        <view class="flow-step"><text class="flow-no">2</text><text class="flow-text">批量入库或扫单交接</text></view>
        <view class="flow-step"><text class="flow-no">3</text><text class="flow-text">末端签收 / 身份证核验</text></view>
        <view class="flow-step"><text class="flow-no">4</text><text class="flow-text">异常件扫码上报留痕</text></view>
      </view>
    </view>

    <!-- 同步失败人工上报（《110》§2.4.2）：第 4 次自动重试仍失败才弹 -->
    <SyncRetryModal
      :visible="modalVisible"
      :count="manualItems.length"
      @close="modalVisible = false"
      @manual-report="reportManual"
    />
  </view>
</template>

<script setup lang="ts">
// 快递员工作台：扫码优先 + 取派计数三态；无装饰控件、无可点击但无落地的入口
import { ref } from 'vue'
import { courierCount } from '@/common/api/courier'
import { getOfflineQueue } from '@/common/utils/offline'
import { flushQueue } from '@/common/utils/flushQueue'
import { useUserStore } from '@/common/store/user'
import { onShow } from '@dcloudio/uni-app'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import WeaknetBanner from '@shared/ui/WeaknetBanner.vue'
import OfflineQueueIndicator from '@shared/ui/OfflineQueueIndicator.vue'
import SyncRetryModal from '@shared/ui/SyncRetryModal.vue'
import { useStaffOffline } from '@/common/composables/useStaffOffline'
import { safeReLaunch } from '@/common/nav.js'
import { parseScanResult, feedbackScan, scanWaybill } from '@shared/scan/scan-code'
import { submitPickupVerify } from '@/common/utils/pickup-verify'

// 弱网队列（《110》§2.4）：模块级单例状态，home 与离线中心页共享
const {
  weaknet,
  pendingCount: staffPending,
  overCapacity,
  syncing: staffSyncing,
  modalVisible,
  manualItems,
  refresh: refreshStaff,
  syncNow: syncStaff,
  reportManual,
  startNetworkWatch,
} = useStaffOffline()

const userStore = useUserStore()
const ctaStyle = { height: 'var(--s-13)', fontSize: 'var(--f-sub)' }
const stat = ref<any>(null)
const statFailed = ref(false)
const pickupCount = ref(0)
const dispatchCount = ref(0)
const queueCount = ref(0)
const errorMsg = ref('')
const flushing = ref(false)

// 离线队列计数：进入页面即刷新，让用户看到积压量
function refreshQueue() {
  queueCount.value = getOfflineQueue().length
}

// 静默补传：onShow 自动尝试一次，失败不打扰（仅更新计数）
// 401 时队列无法清完，会话内只提示一次，避免每次 onShow 重复弹
let offlineAuthNotified = false
async function silentFlush() {
  // 与手动补传共用 flushing 锁，避免 onShow 与点击并发导致同 id 重复发送
  if (flushing.value) return
  if (!getOfflineQueue().length) return
  const r = await flushQueue()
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

// 手动补传： Loading 态可见，结果明确反馈
async function manualFlush() {
  if (flushing.value) return
  flushing.value = true
  try {
    const r = await flushQueue()
    refreshQueue()
    uni.showToast({
      title:
        r.unauthorized > 0
          ? '登录已过期，请重新登录后补传'
          : r.fail > 0
            ? `补传 ${r.ok} 条，${r.fail} 条仍待补传`
            : `已补传 ${r.ok} 条`,
      icon: 'none',
    })
  } finally {
    flushing.value = false
  }
}

function goTab(path: string) {
  uni.switchTab({ url: '/' + path })
}

// 绩效统计不是 tabBar 页，switchTab 不可达，走 navigateTo
function goStats() {
  uni.navigateTo({ url: '/pages/courier/stats/index' })
}

// 今日末端路线（M3 缺口 6）：非 tabBar 页，走 navigateTo
function goTerminalRoute() {
  uni.navigateTo({ url: '/pages/courier/task/terminal-route' })
}

// 扫码接单：解析运单号后跳详情；取消扫码也给出明确反馈
function onScan() {
  // #ifdef H5
  // H5 直接进摄像头取景页：能识别条码就跳对应任务，识别不了给手动入口
  uni.navigateTo({ url: '/pages/courier/scan/index' })
  return
  // #endif
  // #ifndef H5
  uni.scanCode({
    success: async (res) => {
      const parsed = parseScanResult(res.result || '')
      if (parsed.kind === 'PICKUP_QR') {
        const r = await submitPickupVerify({ orderId: parsed.orderNo, pickupCode: parsed.pickupCode })
        if (!r.queued) feedbackScan('error', r.message)
        else if (r.online) uni.showToast({ title: '核销已提交', icon: 'success' })
        else feedbackScan('duplicate', r.message)
        return
      }
      if (parsed.kind !== 'WAYBILL') {
        feedbackScan('error', '请扫面单主运单条码或客户取件二维码')
        return
      }
      // 扫面单直达收寄验视弹窗，不再只跳详情
      uni.navigateTo({ url: '/pages/courier/task/detail?id=' + parsed.orderNo + '&autoPickup=1' })
    },
    fail: () => {
      uni.showToast({ title: '已取消扫码', icon: 'none' })
    },
  })
  // #endif
}

// 扫单交接：扫面单直达交接确认页（《131》S1）
async function onScanHandover() {
  const parsed = await scanWaybill('请扫面单主运单条码')
  if (!parsed) return
  uni.navigateTo({ url: '/pages/courier/task/handover?tranOrderId=' + encodeURIComponent(parsed.orderNo) })
}

// 扫单报异常：扫面单直达异常上报页（《131》S5）
async function onScanException() {
  const parsed = await scanWaybill('请扫面单主运单条码')
  if (!parsed) return
  uni.navigateTo({ url: '/pages/courier/exception/report?tranOrderId=' + encodeURIComponent(parsed.orderNo) })
}

// 批量入库：非 tabBar 页，走 navigateTo
function goWarehousing() {
  uni.navigateTo({ url: '/pages/courier/task/warehousing' })
}

// 离线中心页：查看队列明细、手动同步、转人工上报（《110》§2.4）
function goOfflineCenter() {
  uni.navigateTo({ url: '/pages/courier/offline/index' })
}

// 首页计数：taskType 1=取件 2=派件；失败进入可见错误态，不清空成 0
async function loadCount() {
  try {
    const [p, d] = await Promise.all([
      courierCount({ taskType: 1 }),
      courierCount({ taskType: 2 }),
    ])
    pickupCount.value = Number((p && p.count) ?? p) || 0
    dispatchCount.value = Number((d && d.count) ?? d) || 0
    stat.value = true
    statFailed.value = false
    errorMsg.value = ''
  } catch (e) {
    stat.value = false
    statFailed.value = true
    errorMsg.value = '任务数暂不可用，请重试'
  }
}

onShow(() => {
  // 弱网监听幂等注册一次；进入页面即刷新队列并尝试同步一轮（失败静默留本地）
  startNetworkWatch()
  refreshStaff()
  syncStaff()
  // 未登录不进工作台取数，直接回登录页（请求层 401 也会兜底，这里提前拦一次）
  if (!userStore.isLogin) {
    // reLaunch 与并发导航竞态时会被取消并 reject，由 safeReLaunch 静默处理
    safeReLaunch('/pages/courier/login/index')
    return
  }
  loadCount()
  refreshQueue()
  silentFlush()
})
</script>

<style lang="scss" scoped>
.home-head {
  display: flex;
  flex-direction: column;
  padding: calc(var(--s-8) + env(safe-area-inset-top)) 0 var(--s-6);
}
.head-brand { letter-spacing: var(--s-1); }
.head-greeting { margin-top: var(--s-3); }
.head-sub { margin-top: var(--s-2); }
.scan-cta { padding: var(--s-4); }
.scan-label { display: block; margin-bottom: var(--s-4); }
.scan-hint { display: block; text-align: center; margin-top: var(--s-3); }
.stat-card { display: flex; align-items: center; }
.stat-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
}
.stat-divider {
  width: 1rpx;
  height: var(--sz-72);
  background: var(--c-border);
}
.stat-num {
  font-size: var(--f-title);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  font-variant-numeric: tabular-nums;
}
.stat-label {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  margin-top: var(--s-1);
}
.stat-error {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--c-error);
  margin-bottom: var(--s-4);
}
.stat-error .u-button { margin-left: var(--s-3); }
.offline-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--s-3) var(--s-4);
  margin-bottom: var(--s-4);
  background: var(--c-primary-light);
  border-radius: var(--r-sm);
}
.offline-bar .u-button { margin-left: var(--s-3); }
.offline-row {
  display: flex;
  justify-content: flex-end;
  margin-bottom: var(--s-4);
}
/* tabBar 根页：补足底部原生栏 + 安全区高度，避免新增卡片滚到底时被遮挡（与客户首页同口径） */
.courier-home {
  padding-bottom: calc(var(--tabbar-h) + var(--s-6) + env(safe-area-inset-bottom));
}
/* 常用功能宫格：3 列 flex 负边距，兼容小程序端（grid/gap 基准不稳，沿用客户首页方案） */
.func-title {
  display: block;
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
  margin-bottom: var(--s-4);
}
.func-grid {
  display: flex;
  flex-wrap: wrap;
  margin: calc(var(--s-3) / -2);
}
.func-item {
  flex: 0 0 calc(33% - var(--s-3));
  margin: calc(var(--s-3) / 2);
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: var(--s-4) 0;
  border-radius: var(--r-md);
  transition: transform 100ms var(--ease-out), background-color 150ms ease;
}
.func-item-hover {
  transform: scale(var(--tap-scale));
  background: var(--c-primary-light);
}
.func-icon {
  width: var(--s-13);
  height: var(--s-13);
  border-radius: var(--r-md);
  background: var(--c-primary-light);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: var(--s-2);
}
.func-text {
  margin-top: var(--s-1);
  font-size: var(--f-aux);
  color: var(--c-text-2);
  text-align: center;
}
/* 作业流程指引 */
.flow-steps { display: flex; flex-direction: column; gap: var(--s-3); }
.flow-step { display: flex; align-items: center; gap: var(--s-3); }
.flow-no {
  flex-shrink: 0;
  width: var(--s-6);
  height: var(--s-6);
  border-radius: var(--r-round);
  background: var(--c-primary-light);
  color: var(--c-primary);
  font-size: var(--f-tip);
  font-weight: var(--fw-semibold);
  display: flex;
  align-items: center;
  justify-content: center;
}
.flow-text {
  flex: 1 1 0;
  min-width: 0;
  font-size: var(--f-aux);
  line-height: var(--lh-body);
  color: var(--c-text-2);
}
</style>
