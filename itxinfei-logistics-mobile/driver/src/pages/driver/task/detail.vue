<template>
  <view class="page">
    <!-- 次级加载（关联订单/最新位置）失败提示：主加载成功时才出现，避免重复 toast -->
    <ErrorBar :message="msg" />
    <!-- 三态统一：加载中 / 失败（带诊断文案与重试）/ 任务不存在 / 正常 -->
    <StatusBlock
      :state="taskState"
      :message="errorMsg"
      :empty-text="missingId ? '缺少任务参数，请从任务列表进入' : '未获取到任务'"
      @retry="loadAll"
    >
      <!-- 任务信息 -->
      <view class="card">
        <view class="card-title">任务信息</view>
        <view class="row">
          <text class="label">任务单号</text>
          <text class="value">{{ task.taskNo || task.id }}</text>
        </view>
        <view class="row">
          <text class="label">状态</text>
          <u-tag
            :text="jobStatusView(task.status).text"
            :type="jobStatusView(task.status).type"
            size="mini"
          />
        </view>
        <view class="row">
          <text class="label">运单号</text>
          <text class="value">{{ waybillText(task.tranOrderNum) }}</text>
        </view>
        <view class="row">
          <text class="label">起始网点</text>
          <view class="value-link" @click="navToStart">
            <text class="value">{{ agencyName(task.startAgency) }}</text>
            <u-icon
              v-if="agencyName(task.startAgency, '')"
              name="arrow-right"
              color="var(--c-primary)"
              size="14"
            />
          </view>
        </view>
        <view class="row">
          <text class="label">目的网点</text>
          <view class="value-link" @click="navToEnd">
            <text class="value">{{ agencyName(task.endAgency) }}</text>
            <u-icon
              v-if="agencyName(task.endAgency, '')"
              name="arrow-right"
              color="var(--c-primary)"
              size="14"
            />
          </view>
        </view>
      </view>

      <!-- 关联订单 -->
      <view class="card">
        <view class="card-title">关联订单（{{ orders.length }}）</view>
        <u-empty v-if="orders.length === 0" mode="list" text="暂无关联订单"></u-empty>
        <!-- 后端 business/cargo/orders 返回订单 id 字符串数组（PageResponse.items: List<String>），
             不是对象；无 status 字段，故只展示订单号，缺状态时不出标签，避免恒「未知」 -->
        <view
          v-for="o in orders"
          :key="o.id || o"
          class="order-item"
        >
          <text class="order-no">{{ o.orderNumber || o }}</text>
          <u-tag
            v-if="o.status != null"
            :text="orderStatusView(o.status).text"
            :type="orderStatusView(o.status).type"
            size="mini"
          />
        </view>
      </view>

      <!-- 配载信息（C8《77》T6）：装车清单、计划/已扫件数、异常件；封签前展示未扫/异常清单 -->
      <view class="card">
        <view class="card-title">配载方案</view>
        <view v-if="errorText" class="plan-error">{{ errorText }}</view>
        <u-empty v-if="!plan" mode="list" text="暂无配载方案，请先由调度确认配载"></u-empty>
        <template v-else>
          <view class="row">
            <text class="label">方案号</text>
            <text class="value">{{ plan.planNo || plan.id }}</text>
          </view>
          <view class="row">
            <text class="label">方案状态</text>
            <u-tag :text="planStatusView(plan.status).text" :type="planStatusView(plan.status).type" size="mini" />
          </view>
          <view class="row">
            <text class="label">封签号</text>
            <text class="value">{{ plan.sealNo || '未封签' }}</text>
          </view>
          <view class="row">
            <text class="label">已扫 / 计划</text>
            <text class="value">{{ planStats.loadedQuantity }} / {{ planStats.plannedQuantity }} 件</text>
          </view>
          <view class="row">
            <text class="label">异常件</text>
            <text class="value">{{ planStats.exceptionCount }} 件</text>
          </view>

          <view v-for="o in planOrders" :key="o.id || o.transportOrderId" class="order-item">
            <view class="order-main">
              <text class="order-no">{{ o.transportOrderId || o.orderId || '—' }}</text>
              <text class="order-cargo">{{ o.cargoName || '—' }}</text>
            </view>
            <view class="order-side">
              <text class="order-num">{{ o.loadedQuantity ?? 0 }}/{{ o.plannedQuantity ?? 0 }}</text>
              <u-tag :text="orderStatusView(o.loadStatus).text" :type="orderStatusView(o.loadStatus).type" size="mini" />
              <u-button
                v-if="o.loadStatus === LOAD_ORDER_STATUS.EXCEPTION"
                type="warning"
                size="mini"
                text="豁免"
                @click="onExempt(o)"
              ></u-button>
            </view>
          </view>

          <view class="plan-actions">
            <u-button
              v-if="canScanLoad"
              type="primary"
              size="mini"
              text="装车扫码"
              @click="goScan(1)"
            ></u-button>
            <u-button
              v-if="canScanUnload"
              type="primary"
              size="mini"
              text="卸车扫码"
              @click="goScan(2)"
            ></u-button>
            <u-button
              v-if="canSeal"
              type="success"
              size="mini"
              :loading="sealing"
              text="封签"
              @click="onSeal"
            ></u-button>
          </view>
          <view v-if="!canSeal && plan.status !== LOAD_PLAN_STATUS.SEALED" class="plan-tip">
            未全部核验（含异常件）不能封签；封签后才允许发运
          </view>
        </template>
      </view>

      <!-- 最新位置 -->
      <view class="card">
        <view class="card-title">最新位置</view>
        <!-- 轨迹接口实际返回 longitude/latitude，原写法误用 lng/lat 导致显示 undefined；都缺时走空态 -->
        <text class="loc-text" v-if="latest && (latest.address || latest.longitude)"> {{
          latest.address || (latest.longitude + ',' + latest.latitude)
        }}</text>
        <u-empty v-else mode="address" text="暂无可追踪位置"></u-empty>
      </view>
      <!-- 操作按钮 -->
      <ActionBar>
      <u-button
        type="primary"
        text="提货"
        shape="circle"
        :disabled="!canPickup"
        @click="goPickup"
      ></u-button>
      <u-button
        type="success"
        text="送达"
        shape="circle"
        :disabled="!canDeliver"
        @click="goDeliver"
      ></u-button>
      <u-button
        type="warning"
        text="轨迹"
        shape="circle"
        plain
        @click="goTrack"
      ></u-button>
      <u-button
        type="error"
        text="异常"
        shape="circle"
        plain
        @click="goException"
      ></u-button>
      </ActionBar>
    </StatusBlock>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import StatusBlock from '@/components/StatusBlock.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import {
  cargoDetail,
  cargoOrders,
  traceLatest,
} from '@/common/api/driver'
import {
  LOAD_PLAN_STATUS,
  LOAD_ORDER_STATUS,
  loadPlanByTask,
  loadPlanSeal,
  loadPlanException,
  type LoadPlan,
  type LoadPlanOrder,
} from '@/common/api/loadPlan'
import { requestSafe, RequestState } from '@/common/request/safe'
import { useUserStore } from '@/common/store/user'
import { DRIVER_JOB_STATUS, driverJobStatusView, orderStatusView } from '@/common/constants'
import { onLoad } from '@dcloudio/uni-app'
import { agencyName, waybillText } from '@/common/utils/agency'

const userStore = useUserStore()
const id = ref('')
const task = ref<any>(null)
const orders = ref<any[]>([])
const latest = ref<any>(null)
const loading = ref(true)
const error = ref(false)
const errorMsg = ref('')
// 缺参态：无任务 id（异常入口/直接访问）时不再永久停在骨架加载，落明确空态引导
const missingId = ref(false)

// 配载方案（C8 T6）：任务未配载时为 null（空态）；errorText 承载可见的加载失败反馈
const plan = ref<LoadPlan | null>(null)
const errorText = ref('')
// 次级加载（关联订单/最新位置）失败提示；变量名须为守卫可识别的可见反馈词（msg/errorMsg/errorText/errorMessage）
const msg = ref('')
const sealing = ref(false)

function jobStatusView(s?: number) {
  return driverJobStatusView(s)
}

// 修改点：truckId 从容错取——优先任务 truckId，回退到当前用户 id
function truckId(): string {
  return (task.value && task.value.truckId) || userStore.userInfo?.id || ''
}

// 操作可用态与后端状态机对齐：提货仅待执行，送达仅进行中；避免已完成单仍可点
const canPickup = computed(
  () => task.value?.status === DRIVER_JOB_STATUS.PENDING && !task.value?.disable
)
const canDeliver = computed(() => task.value?.status === DRIVER_JOB_STATUS.PROCESSING)

// 三态出口：加载中 / 失败（带诊断文案与重试）/ 任务不存在（无重试意义）/ 正常
const taskState = computed(() =>
  (loading.value && !task.value) ? 'loading'
    : error.value ? 'fail'
      : !task.value ? 'empty'
        : 'success'
)

async function loadAll() {
  if (!id.value) return
  loading.value = true
  error.value = false
  errorMsg.value = ''
  errorText.value = ''
  msg.value = ''
  plan.value = null
  // 主加载：任务详情，失败统一由 StatusBlock 展示诊断文案与重试
  const result = await requestSafe(() => cargoDetail(id.value), {
    fallback: '任务详情加载失败，请检查网络后重试',
  })
  if (result.state === RequestState.FAIL) {
    error.value = true
    errorMsg.value = result.message
    loading.value = false
    return
  }
  task.value = result.data || null
  // 关联订单 / 最新位置：次级加载，失败给出可见提示，不直接改主错误态
  try {
    const res = await cargoOrders(id.value)
    // 容错：接口可能返回列表或 {items}
    if (Array.isArray(res)) orders.value = res
    else orders.value = (res && res.items) || []
  } catch (e) {
    msg.value = '关联订单加载失败，请重试'
    orders.value = []
  }
  // 最新位置（免鉴权，按 truck 类型）
  try {
    latest.value = await traceLatest(truckId(), 'truck')
  } catch (e) {
    msg.value = '最新位置加载失败，请重试'
    latest.value = null
  }
  // 配载清单：失败不阻塞任务详情主流程，但给可见提示
  await loadPlan()
  loading.value = false
}

/** 加载配载方案（按运输任务）；无 taskId / 无方案均为正常空态，失败给可见文案 */
async function loadPlan() {
  const taskId = (task.value as any)?.transportTaskId
  if (!taskId) {
    plan.value = null
    return
  }
  try {
    plan.value = (await loadPlanByTask(String(taskId))) || null
    errorText.value = ''
  } catch (e) {
    plan.value = null
    errorText.value = '配载信息加载失败，请重试'
  }
}

const planOrders = computed(() =>
  [...(plan.value?.orders ?? [])].sort(
    (a, b) => (a.loadSeq ?? 0) - (b.loadSeq ?? 0)
  )
)

const planStats = computed(() => {
  const orders = plan.value?.orders ?? []
  return {
    plannedQuantity: orders.length
      ? orders.reduce((sum, o) => sum + (o.plannedQuantity ?? 0), 0)
      : (plan.value?.plannedQuantity ?? 0),
    loadedQuantity: orders.length
      ? orders.reduce((sum, o) => sum + (o.loadedQuantity ?? 0), 0)
      : (plan.value?.loadedQuantity ?? 0),
    exceptionCount: orders.filter(
      (o) => o.loadStatus === LOAD_ORDER_STATUS.EXCEPTION
    ).length,
  }
})

function planStatusView(s?: number) {
  const map: Record<number, { text: string; type: string }> = {
    [LOAD_PLAN_STATUS.PENDING_MANUAL]: { text: '待人工', type: 'warning' },
    [LOAD_PLAN_STATUS.CONFIRMED]: { text: '已确认', type: 'primary' },
    [LOAD_PLAN_STATUS.LOADING]: { text: '装车中', type: 'primary' },
    [LOAD_PLAN_STATUS.SEALED]: { text: '已封签', type: 'success' },
    [LOAD_PLAN_STATUS.UNLOADED]: { text: '已卸车', type: 'default' },
    [LOAD_PLAN_STATUS.CANCELLED]: { text: '已取消', type: 'default' },
  }
  return map[s ?? -1] || { text: '未知', type: 'default' }
}

function orderStatusView(s?: number) {
  const map: Record<number, { text: string; type: string }> = {
    [LOAD_ORDER_STATUS.WAITING]: { text: '待装', type: 'default' },
    [LOAD_ORDER_STATUS.LOADED]: { text: '已装', type: 'success' },
    [LOAD_ORDER_STATUS.EXCEPTION]: { text: '异常', type: 'warning' },
    [LOAD_ORDER_STATUS.MANUAL_EXEMPT]: { text: '豁免', type: 'warning' },
  }
  return map[s ?? -1] || { text: '未知', type: 'default' }
}

const canScanLoad = computed(
  () =>
    !!plan.value &&
    [LOAD_PLAN_STATUS.CONFIRMED, LOAD_PLAN_STATUS.LOADING].includes(plan.value.status ?? -1)
)
const canScanUnload = computed(
  () =>
    !!plan.value &&
    [LOAD_PLAN_STATUS.SEALED, LOAD_PLAN_STATUS.UNLOADED].includes(plan.value.status ?? -1)
)
// 封签前置：仅已确认/装车中可发起；后端仍会强校验“全部已装或豁免”
const canSeal = computed(
  () =>
    !!plan.value &&
    [LOAD_PLAN_STATUS.CONFIRMED, LOAD_PLAN_STATUS.LOADING].includes(plan.value.status ?? -1)
)

function goScan(eventType: number) {
  if (!plan.value) return
  uni.navigateTo({
    url:
      '/pages/driver/task/scan?planId=' +
      plan.value.id +
      '&planNo=' +
      encodeURIComponent(plan.value.planNo || '') +
      '&eventType=' +
      eventType,
  })
}

async function onSeal() {
  if (!plan.value) return
  errorText.value = ''
  const confirmed = await new Promise<boolean>((resolve) => {
    uni.showModal({
      title: '确认封签',
      content: '封签将锁定装车清单，并作为发运门禁；存在未扫/异常件时后端会拒绝',
      success: (res) => resolve(!!res.confirm),
      fail: () => resolve(false),
    })
  })
  if (!confirmed) return
  sealing.value = true
  try {
    await loadPlanSeal(plan.value.id)
    uni.showToast({ title: '封签成功', icon: 'success' })
    await loadPlan()
  } catch (e) {
    // 失败原因由 request 统一 toast；页面内保留可读文案
    errorText.value = '封签提交失败，请重试'
  } finally {
    sealing.value = false
  }
}

async function onExempt(order: LoadPlanOrder) {
  if (!plan.value || !order.transportOrderId) return
  errorText.value = ''
  const remark = await new Promise<string>((resolve) => {
    uni.showModal({
      title: '异常件豁免',
      editable: true,
      placeholderText: '请输入异常原因（必填）',
      success: (res) => resolve((res.content || '').trim()),
      fail: () => resolve(''),
    })
  })
  if (!remark) {
    uni.showToast({ title: '请填写异常原因', icon: 'none' })
    return
  }
  try {
    await loadPlanException(
      plan.value.id,
      String(order.transportOrderId),
      'MANUAL_EXEMPT',
      remark
    )
    uni.showToast({ title: '已豁免', icon: 'success' })
    await loadPlan()
  } catch (e) {
    // 失败原因由 request 统一 toast；页面内保留可读文案
    errorText.value = '异常件豁免提交失败，请重试'
  }
}

function goPickup() {
  // 修改点：传 taskTransportId（实为 DriverJobId），页面内容错
  uni.navigateTo({ url: '/pages/driver/task/pickup?taskTransportId=' + id.value + '&id=' + id.value })
}
function goDeliver() {
  uni.navigateTo({ url: '/pages/driver/task/deliver?taskTransportId=' + id.value + '&id=' + id.value })
}
function goTrack() {
  uni.navigateTo({ url: '/pages/driver/task/track?truckId=' + truckId() })
}
function goException() {
  uni.navigateTo({
    url:
      '/pages/driver/exception/report?id=' +
      id.value +
      '&transportTaskId=' +
      (task.value?.transportTaskId || ''),
  })
}

// 导航到起始网点：任务 DTO 无网点坐标，按地名检索（《70》§3.2②）；网点名兼容 name/transport
function navToStart() {
  navToAgencyName(agencyName(task.value?.startAgency, ''))
}

// 导航到目的网点（《70》§3.2② 起点/终点双导航）
function navToEnd() {
  navToAgencyName(agencyName(task.value?.endAgency, ''))
}

// 网点导航公共实现：任务 DTO 无坐标，按地名检索
function navToAgencyName(name?: string) {
  if (!name) return
  // #ifdef H5
  window.open(`https://uri.amap.com/search?keyword=${encodeURIComponent(name)}`, '_blank')
  // #endif
  // #ifndef H5
  uni.setClipboardData({
    data: name,
    success: () => uni.showToast({ title: '网点名称已复制', icon: 'none' }),
  })
  // #endif
}

onLoad((opt: any) => {
  id.value = opt.id || ''
  // 无 id 直接落缺参空态：否则 loadAll 首行 return 后 loading 恒为 true，页面永久骨架假加载
  if (!id.value) {
    missingId.value = true
    loading.value = false
    return
  }
  loadAll()
})
</script>

<style lang="scss" scoped>
.card-title {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-3);
}
.row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-2) 0;
}
.label {
  flex: 0 0 auto;
  margin-right: var(--s-2);
  font-size: var(--f-body);
  color: var(--c-text-3);
}
/* 值字段允许收缩并省略，长单号/地址/车牌不撑破整行 */
.value {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: right;
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.value-link {
  display: flex;
  align-items: center;
  gap: var(--s-1);
  min-height: var(--sz-88);
}
.order-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-2) 0;
  border-top: 1rpx solid var(--c-border);
}
.order-no {
  font-size: var(--f-aux);
  color: var(--c-text-2);
}
.loc-text {
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.order-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-2);
  padding: var(--s-2) 0;
  border-top: 1rpx solid var(--c-border);
}
/* 配载清单左侧允许收缩，长单号省略；右侧数量/标签固定不挤压 */
.order-main {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
}
.order-no {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-aux);
  color: var(--c-text-2);
}
.order-cargo {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  margin-top: var(--s-1);
}
.order-side {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: var(--s-1);
}
.order-num {
  font-size: var(--f-aux);
  color: var(--c-text-1);
}
.plan-actions {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  margin-top: var(--s-3);
}
.plan-tip {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  margin-top: var(--s-2);
}
.plan-error {
  padding: var(--s-3);
  background: var(--c-primary-light);
  border-radius: var(--r-md);
  font-size: var(--f-aux);
  color: var(--c-error);
  margin-bottom: var(--s-3);
}
</style>
