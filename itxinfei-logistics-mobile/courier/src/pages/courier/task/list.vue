<template>
  <view class="page">
    <!-- 取件 / 派件 双标签：taskType 1=取件 2=派件 -->
    <u-tabs
      :list="tabs"
      :current="tabIndex"
      @click="onTab"
      lineColor="var(--c-primary)"
      :activeStyle="{ color: 'var(--c-primary)' }"
      :inactiveStyle="{ color: 'var(--c-text-2)' }"
    ></u-tabs>

    <!-- 状态筛选（status 走后端契约，非硬编码过滤，《70》§3.3②） -->
    <view class="status-bar">
      <view
        v-for="s in statusOptions"
        :key="s.label"
        class="status-chip"
        :class="{ active: statusFilter === s.value }"
        @click="onStatus(s.value)"
      >{{ s.label }}</view>
    </view>

    <!-- 扫单快捷入口：交接、异常上报（《131》S1/S5） -->
    <view class="quick-scan-row">
      <u-button size="mini" plain type="primary" text="扫单交接" @click="onScanHandover"></u-button>
      <u-button size="mini" plain type="primary" text="扫单报异常" @click="onScanException"></u-button>
    </view>

    <!-- 可抢任务（DIS-01 / D-56）：仅当本网点存在「待人工分配」任务（自动派兜底无人可派）时出现 -->
    <view v-if="grabPoolList.length > 0" class="grab-wrap">
      <view class="grab-head">
        <text class="grab-title">待抢任务（{{ grabTotal }}）</text>
        <text class="grab-tip">本网点无人可派，先到先得</text>
      </view>
      <view v-for="g in grabPoolList" :key="'grab-' + g.id" class="card task-card grab-card">
        <view class="task-head">
          <view class="task-no-wrap">
            <text class="task-no">{{ g.orderNumber || g.id }}</text>
          </view>
          <u-tag :text="typeView(g.taskType).text" type="warning" plain size="mini" />
        </view>
        <view class="task-body">
          <text class="task-line">任务地址：{{ g.address || '—' }}</text>
          <text v-if="g.distanceText" class="task-line task-meta">{{ g.distanceText }}</text>
        </view>
        <view class="task-actions">
          <u-button
            size="small"
            type="warning"
            text="抢单"
            :loading="grabLoadingId === g.id"
            @click.stop="onGrab(g)"
          ></u-button>
        </view>
      </view>
    </view>

    <!-- 任务列表 -->
    <view class="list-wrap">
      <StatusBlock
        :state="listState"
        message="任务列表加载失败，请检查网络后重试"
        empty-text="暂无任务"
        @retry="loadData()"
      >
      <view
        v-for="item in list"
        :key="item.id"
        class="card task-card"
        @click="goDetail(item.id)"
      >
        <view class="task-head">
          <view class="task-no-wrap">
            <text class="task-no">{{ item.orderNumber || item.id }}</text>
          </view>
          <u-tag :text="statusView(item.status).text" :type="statusView(item.status).type" size="mini" />
        </view>
        <view class="task-type">
          <u-tag :text="typeView(item.taskType).text" type="primary" plain size="mini" />
        </view>
        <view class="task-body">
          <text class="task-line">寄件人：{{ maskName(item.sender) }}</text>
          <text class="task-line">收件人：{{ maskName(item.receiver) }}</text>
          <text class="task-line">寄件地址：{{ item.senderAddress || '—' }}</text>
          <text class="task-line">收件地址：{{ item.receiverAddress || '—' }}</text>
          <text v-if="item.distanceText" class="task-line task-meta">{{ item.distanceText }}</text>
        </view>
        <view class="task-actions">
          <u-button size="small" plain type="primary" text="导航" @click.stop="onNavigate(item)"></u-button>
          <u-button size="small" type="primary" text="去处理" @click.stop="goDetail(item.id)"></u-button>
        </view>
      </view>
      <u-loadmore v-if="list.length > 0" :status="loadStatus"></u-loadmore>
      </StatusBlock>
    </view>

    <!-- 底部操作条：tab 页要避开原生 tabBar，抬到其上方（action-bar--above-tabbar） -->
    <view class="action-bar action-bar--above-tabbar">
      <u-button type="primary" text="扫一扫接单" shape="circle" class="bar-btn" @click="onScan"></u-button>
    </view>
  </view>
</template>

<script setup lang="ts">
// 取派任务列表：u-tabs 取件/派件双标签 + 分页 + 状态/类型 tag + 收寄件人脱敏
import { ref, computed } from 'vue'
import StatusBlock from '@/components/StatusBlock.vue'
import { pickupDispatchPage, grabPool, grabTask } from '@/common/api/courier'
import { taskStatusView, taskTypeView } from '@/common/constants'
import { maskName } from '@/common/utils/desensitive'
import { onShow, onReachBottom, onPullDownRefresh } from '@dcloudio/uni-app'
import { parseScanResult, feedbackScan, scanWaybill } from '@shared/scan/scan-code'
import { submitPickupVerify } from '@/common/utils/pickup-verify'

const tabs = [{ name: '取件' }, { name: '派件' }]
const tabIndex = ref(0)
const list = ref<any[]>([])
const loading = ref(false)
const error = ref(false)
const loadStatus = ref('loadmore')
const listState = computed(() =>
  loading.value && list.value.length === 0 ? 'loading'
    : error.value ? 'fail'
      : list.value.length === 0 ? 'empty' : 'success'
)
const page = ref(1)
const pageSize = 10
const total = ref(0)
// 状态筛选（null=全部，走后端 status 参数）
const statusFilter = ref<number | null>(null)
const statusOptions = [
  { label: '全部', value: null as number | null },
  { label: '待执行', value: 1 },
  { label: '执行中', value: 2 },
  { label: '待确认', value: 3 },
  { label: '已完成', value: 4 },
]
function statusView(s?: number) {
  return taskStatusView(s)
}
function typeView(t?: number) {
  return taskTypeView(t)
}

// DIS-01 定位（gcj02）：拿到才传后端算距离/排序，失败或拒绝授权则按无定位运行，不阻断列表
const coord = ref<{ lng: string; lat: string } | null>(null)
function locate(): Promise<void> {
  return new Promise((resolve) => {
    uni.getLocation({
      type: 'gcj02',
      success: (res: any) => {
        const lng = Number(res?.longitude)
        const lat = Number(res?.latitude)
        coord.value = Number.isFinite(lng) && Number.isFinite(lat)
          ? { lng: lng.toFixed(6), lat: lat.toFixed(6) }
          : null
        resolve()
      },
      fail: () => {
        coord.value = null
        resolve()
      },
    })
  })
}

// 距离与预计时长的展示文案（后端算好，前端只格式化）：约 X.X km · 约 N 分钟
function withDistanceText(item: any) {
  const meters = item?.distanceMeters
  if (meters == null || !(meters > 0)) {
    return { ...item, distanceText: '' }
  }
  const km = meters >= 1000 ? `${(meters / 1000).toFixed(1)} km` : `${Math.round(meters)} m`
  const eta = item?.estimatedMinutes ? ` · 约 ${item.estimatedMinutes} 分钟` : ''
  return { ...item, distanceText: `距您约 ${km}${eta}` }
}

// 抢单池（DIS-01 / D-56）：仅本网点「待人工分配」任务；池为空时入口整块不渲染
const grabPoolList = ref<any[]>([])
const grabTotal = ref(0)
const grabLoadingId = ref('')
const grabPageSize = 5
async function loadGrabPool() {
  try {
    const params: any = { page: 1, pagesize: grabPageSize }
    if (coord.value) {
      params.lng = coord.value.lng
      params.lat = coord.value.lat
    }
    const res: any = await grabPool(params)
    const items = (res && res.items) || []
    grabPoolList.value = items.map(withDistanceText)
    grabTotal.value = (res && res.counts) || 0
  } catch (e) {
    // 抢单池属增强入口，拉取失败不打断主列表，保持空池（不展示入口）
    // guard-allow R1: 失败提示由请求层统一 toast，此处刻意静默降级，不二次弹窗打断主列表
    grabPoolList.value = []
    grabTotal.value = 0
  }
}

async function onGrab(g: any) {
  if (!g?.id || grabLoadingId.value) return
  grabLoadingId.value = g.id
  try {
    await grabTask(String(g.id))
    uni.showToast({ title: '抢单成功', icon: 'success' })
    // 抢到的任务进入我的列表、从池中消失：两边同时刷新
    await Promise.all([loadData(), loadGrabPool()])
  } catch (e) {
    // 已被抢走/已指派等业务拒绝已由请求层提示，刷新池让列表回到真实状态
    // guard-allow R1: 业务拒绝文案由请求层 toast，这里只静默刷新池、不重复提示
    await loadGrabPool()
  } finally {
    grabLoadingId.value = ''
  }
}

// 导航：跳详情由详情页用订单坐标调起系统地图（无坐标自动回落地址检索），避免列表页重复取坐标
function onNavigate(item: any) {
  if (!item?.id) return
  uni.navigateTo({ url: '/pages/courier/task/detail?id=' + item.id + '&autoNav=1' })
}

// 定位完成后再拉列表，保证首屏即按距离排序；下拉刷新同口径
async function refreshAll() {
  await locate()
  await Promise.all([loadData(), loadGrabPool()])
}

// 分页加载：pagesize 全小写，读取 res.items / res.counts
async function loadData(refresh = true) {
  if (refresh) {
    page.value = 1
    list.value = []
  }
  loading.value = true
  error.value = false
  try {
    const params: any = {
      page: page.value,
      pagesize: pageSize,
      taskType: tabIndex.value + 1, // 1 取件 / 2 派件
      status: statusFilter.value ?? undefined,
    }
    if (coord.value) {
      params.lng = coord.value.lng
      params.lat = coord.value.lat
      params.sort = 'distance'
    }
    const res = await pickupDispatchPage(params)
    const items = ((res && res.items) || []).map(withDistanceText)
    list.value = refresh ? items : list.value.concat(items)
    total.value = (res && res.counts) || 0
    loadStatus.value = list.value.length >= total.value ? 'nomore' : 'loadmore'
  } catch (e) {
    if (list.value.length === 0) error.value = true
  } finally {
    loading.value = false
    uni.stopPullDownRefresh()
  }
}

function onTab(e: any) {
  tabIndex.value = e.index
  statusFilter.value = null
  loadData()
}

function onStatus(v: number | null) {
  statusFilter.value = v
  loadData()
}

function goDetail(id: string) {
  uni.navigateTo({ url: '/pages/courier/task/detail?id=' + id })
}

// 扫一扫接单：统一走摄像头取景页（演示环境同样进该页，由页内手动输入兜底）
function onScan() {
  // #ifdef H5
  // H5 端 uni.scanCode 不可用：统一走摄像头取景页（含识别失败的手动入口）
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
      uni.navigateTo({ url: '/pages/courier/task/detail?id=' + parsed.orderNo + '&autoPickup=1' })
    },
    // 取消或调起失败都要有反馈，不能静默
    fail: () => {
      uni.showToast({ title: '已取消扫码', icon: 'none' })
    },
  })
  // #endif
}

// 扫单交接 / 扫单报异常：扫主运单条码直达对应作业页
async function onScanHandover() {
  const parsed = await scanWaybill('请扫面单主运单条码')
  if (!parsed) return
  uni.navigateTo({ url: '/pages/courier/task/handover?tranOrderId=' + encodeURIComponent(parsed.orderNo) })
}

async function onScanException() {
  const parsed = await scanWaybill('请扫面单主运单条码')
  if (!parsed) return
  uni.navigateTo({ url: '/pages/courier/exception/report?tranOrderId=' + encodeURIComponent(parsed.orderNo) })
}

// 上拉加载更多：注册 onReachBottom 页面生命周期
onReachBottom(() => {
  // loading 守卫：连触底时不再并发请求，避免页码连跳
  if (!loading.value && list.value.length < total.value) {
    page.value += 1
    loadData(false)
  }
})

onShow(() => refreshAll())
onPullDownRefresh(() => refreshAll())
</script>

<style lang="scss" scoped>
.quick-scan-row {
  display: flex;
  gap: var(--s-3);
  padding: var(--s-3) var(--s-4) 0;
}
.quick-scan-row > * { flex: 1; }
.list-wrap {
  margin-top: var(--s-3);
  /* 避让量要算准：.page 已留 184rpx(fixed-bottom-h + s-6)，而操作条抬在 tabBar(100rpx) 之上、
     栏高 112rpx(=s-3*2 + 88)，合计需 212rpx，故此处只补差值 28rpx + 安全区。
     原来两套占位直接相加会多出约 160rpx 空洞 */
  padding-bottom: calc(var(--s-7) + env(safe-area-inset-bottom));
}
.state-wrap {
  padding-top: var(--sz-120);
}
.retry-wrap {
  display: flex;
  justify-content: center;
  padding: var(--s-4) 0;
}
.status-bar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--s-2);
  padding: var(--s-3) var(--s-4) 0;
}
.status-chip {
  /* 触控热区 ≥44px：用最小高度压住，胶囊内居中 */
  display: inline-flex;
  align-items: center;
  min-height: var(--sz-88);
  box-sizing: border-box;
  padding: var(--s-1) var(--s-5);
  border-radius: var(--r-round);
  background: var(--c-surface);
  color: var(--c-text-2);
  font-size: var(--f-tip);
}
.status-chip.active {
  background: var(--c-primary);
  color: var(--c-primary-on);
}
.task-card {
  padding: var(--s-4);
}
.task-no-wrap {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  min-width: 0;
}
.bar-btn {
  flex: 1;
}
.task-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
/* 单号占主宽并省略，长单号不挤压右侧标签 */
.task-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.task-type {
  margin-top: var(--s-2);
}
.task-body {
  margin-top: var(--s-2);
}
.task-line {
  display: block;
  font-size: var(--f-aux);
  color: var(--c-text-2);
  margin-top: var(--s-1);
}
.task-meta {
  color: var(--c-primary);
  font-weight: var(--fw-semibold);
}
.task-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--s-2);
  margin-top: var(--s-3);
}
.grab-wrap {
  margin-top: var(--s-3);
  padding: 0 var(--s-4);
}
.grab-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: var(--s-2);
}
.grab-title {
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.grab-tip {
  font-size: var(--f-tip);
  color: var(--c-text-2);
}
.grab-card {
  margin-bottom: var(--s-3);
}
</style>
