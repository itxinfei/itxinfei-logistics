<template>
  <view class="page">
    <!-- 详情已加载后的操作级失败（如入自提点）：此时不走整页错误态，用内联错误条 -->
    <ErrorBar v-if="detail && errorMsg" :message="errorMsg" />
    <template v-if="detail">
    <!-- 头部：运单号 + 状态 + 任务类型 -->
    <view class="card head-card">
      <view class="head-no">
        <text class="head-label">运单号</text>
        <text class="head-value">{{ detail.orderNumber || detail.id }}</text>
      </view>
      <view class="head-tags">
        <u-tag :text="statusView(detail.status).text" :type="statusView(detail.status).type" size="mini" />
        <u-tag :text="typeView(detail.taskType).text" type="primary" plain size="mini" />
      </view>
    </view>

    <!-- 寄件人 -->
    <view class="card addr-card">
      <view class="wm-layer" v-if="wmText">
        <text class="wm-text" v-for="n in 8" :key="n">{{ wmText }}</text>
      </view>
      <text class="addr-title">寄件人</text>
      <view class="addr-row"><text class="addr-key">姓名</text><text class="addr-val">{{ maskName(sender?.name) }}</text></view>
      <view class="addr-row" hover-class="row-hover" @click="callPhone('sender')">
        <text class="addr-key">电话</text><text class="addr-val addr-link">{{ maskPhone(sender?.phoneNumber) }}</text>
      </view>
      <view class="addr-row"><text class="addr-key">单位</text><text class="addr-val">{{ sender?.company || '—' }}</text></view>
      <view class="addr-row" hover-class="row-hover" @click="navTo(sender?.address, detail?.senderLng, detail?.senderLat)">
        <text class="addr-key">地址</text><text class="addr-val addr-link">{{ sender?.address || '—' }}</text>
      </view>
    </view>

    <!-- 收件人 -->
    <view class="card addr-card">
      <view class="wm-layer" v-if="wmText">
        <text class="wm-text" v-for="n in 8" :key="n">{{ wmText }}</text>
      </view>
      <text class="addr-title">收件人</text>
      <view class="addr-row"><text class="addr-key">姓名</text><text class="addr-val">{{ maskName(receiver?.name) }}</text></view>
      <view class="addr-row" hover-class="row-hover" @click="callPhone('receiver')">
        <text class="addr-key">电话</text><text class="addr-val addr-link">{{ maskPhone(receiver?.phoneNumber) }}</text>
      </view>
      <view class="addr-row"><text class="addr-key">单位</text><text class="addr-val">{{ receiver?.company || '—' }}</text></view>
      <view class="addr-row" hover-class="row-hover" @click="navTo(receiver?.address, detail?.receiverLng, detail?.receiverLat)">
        <text class="addr-key">地址</text><text class="addr-val addr-link">{{ receiver?.address || '—' }}</text>
      </view>
    </view>

    <!-- 货物信息（详情才有） -->
    <view class="card goods-card" v-if="hasGoods">
      <text class="addr-title">货物信息</text>
      <view class="addr-row"><text class="addr-key">货物类型</text><text class="addr-val">{{ detail.goodsTypeName || '—' }}</text></view>
      <view class="addr-row"><text class="addr-key">重量</text><text class="addr-val">{{ detail.weight != null ? detail.weight + ' kg' : '—' }}</text></view>
      <view class="addr-row"><text class="addr-key">数量</text><text class="addr-val">{{ detail.quantity != null ? detail.quantity : '—' }}</text></view>
      <view class="addr-row"><text class="addr-key">支付方式</text><text class="addr-val">{{ detail.paymentMethod || '—' }}</text></view>
      <view class="addr-row"><text class="addr-key">金额</text><text class="addr-val amount">{{ detail.amount != null ? '¥' + detail.amount : '—' }}</text></view>
    </view>

    <!-- 路由时间轴（标题常驻：无节点也可进地图看实时位置） -->
    <view class="card route-card">
      <view class="route-head">
        <text class="addr-title addr-title--flat">路由轨迹</text>
        <text class="route-entry" @click="goRoute">地图路线 ›</text>
      </view>
      <!-- 修改点：uview-plus 无 u-time-line 组件，改用普通 view + CSS 时间轴 -->
      <view class="tl" v-if="routeList.length">
        <view class="tl-row" v-for="(node, idx) in routeList" :key="idx">
          <view class="tl-dot"></view>
          <view class="route-node">
            <text class="route-agency">{{ node.agencyName || '—' }}</text>
            <text class="route-time">{{ node.arrivalTime || '' }}</text>
          </view>
        </view>
      </view>
      <text v-else class="route-empty">暂无路由节点，可进地图查看实时位置</text>
    </view>
    </template>

    <!-- 加载失败/空态：请求层已统一提示，这里给内联文案与重试入口，避免白屏 -->
    <view v-else-if="loading" class="state-block">
      <text class="state-text">任务详情加载中…</text>
    </view>

    <view v-else class="state-block">
      <text class="state-text">{{ errorMsg || '任务详情加载失败，请重试' }}</text>
      <u-button type="primary" text="重新加载" shape="circle" @click="loadDetail"></u-button>
    </view>
  </view>

  <!-- 操作按钮（按状态显示：未完成时可操作）。
       底栏只外露 1 个当前主操作 + 「更多」，其余动作收进系统 action-sheet，
       避免 6+ 按钮单行横滑把末位「核验」截断；原有动作与显隐条件一个不删，只改收纳位置。 -->
  <ActionBar v-if="canOperate && primaryAction">
    <u-button
      class="primary-action-btn"
      type="primary"
      :text="primaryAction.text"
      shape="circle"
      @click="primaryAction.run()"
    ></u-button>
    <u-button
      v-if="moreActions.length"
      class="more-action-btn"
      plain
      text="更多"
      shape="circle"
      @click="openMoreActions"
    ></u-button>
  </ActionBar>

  <!-- P0-4 收寄验视弹窗：后端硬校验（未验视/无结论/拒收一律拒绝揽收），此处只负责录入 -->
  <u-popup :show="pickupVisible" mode="center" :round="12" @close="pickupVisible = false">
    <view class="pickup-form">
      <text class="pickup-title">收寄验视</text>
      <text class="pickup-tip">按规定开箱验视后方可揽收，结论与内件如实填写</text>

      <view class="pickup-field">
        <text class="pickup-label">验视结论</text>
        <u-radio-group v-model="pickupForm.inspectResult" placement="row">
          <u-radio :name="1" label="通过" :customStyle="{ marginRight: 'var(--s-6)' }"></u-radio>
          <u-radio :name="3" label="需开箱复核"></u-radio>
        </u-radio-group>
      </view>

      <view class="pickup-field">
        <text class="pickup-label">内件品名</text>
        <u-input v-model="pickupForm.innerGoods" placeholder="开箱所见实际内件" border="surround"></u-input>
      </view>

      <view class="pickup-field">
        <text class="pickup-label">实重（kg）</text>
        <u-input v-model="pickupForm.actualWeight" type="digit" placeholder="实测重量" border="surround"></u-input>
      </view>

      <view class="pickup-actions">
        <u-button text="取消" shape="circle" @click="pickupVisible = false"></u-button>
        <u-button
          type="primary"
          text="确认揽收"
          shape="circle"
          :loading="pickupSubmitting"
          @click="submitPickup"
        ></u-button>
      </view>
    </view>
  </u-popup>
</template>

<script setup lang="ts">
// 任务详情：接 id，调 taskDetail + taskRoute，展示收寄件人 / 货物 / 路由，按状态显示操作按钮
import { ref, computed, reactive } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import {
  taskDetail,
  taskRoute,
  pickupArrive,
  contactPhone,
  userProfile,
  pickupCollect,
} from '@/common/api/courier'
import { taskStatusView, taskTypeView } from '@/common/constants'
import { maskName, maskPhone } from '@/common/utils/desensitive'
import { submitPickupVerify } from '@/common/utils/pickup-verify'
import { submitInboundArrive } from '@/common/utils/inbound-arrive'
import { parseScanResult, feedbackScan } from '@shared/scan/scan-code'
import { onLoad, onShow } from '@dcloudio/uni-app'

const id = ref('')
const detail = ref<any>(null)
const routeList = ref<any[]>([])
const errorMsg = ref('')
// 首屏加载态：仅 catch 才置错误，避免加载中显示失败
const loading = ref(false)
// 扫码直达验视：由 onLoad 的 autoPickup=1 触发，仅消费一次
const autoOpenPickup = ref(false)
// DIS-01 列表「导航」直达：由 onLoad 的 autoNav=1 触发，详情加载完成后自动按任务目标地址调起导航，仅消费一次
const autoNav = ref(false)

const sender = computed(() => detail.value?.sender || null)
const receiver = computed(() => detail.value?.receiver || null)
// PI-02 地址水印：当前快递员标识 + 取详情时间，斜向平铺在两张地址卡内（与内容同层）
const wmText = ref('')

function formatNow(): string {
  const d = new Date()
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

async function loadWatermark() {
  try {
    const u: any = await userProfile()
    const who = u?.name || u?.phone || '快递员'
    wmText.value = `${who} ${formatNow()}`
  } catch (e) {
    // guard-allow R1: 水印属辅助标记，失败即回落「快递员 + 时间」保底文案，不打扰操作人
    wmText.value = `快递员 ${formatNow()}`
  }
}
const hasGoods = computed(
  () =>
    detail.value &&
    (detail.value.goodsTypeName != null ||
      detail.value.weight != null ||
      detail.value.amount != null)
)
// 未完成（非已完成 4 / 已取消 5）时显示操作按钮
const canOperate = computed(
  () => detail.value && detail.value.status !== 4 && detail.value.status !== 5
)
// 自提点自取件（VLG-03）：主操作为「入自提点」，不走上门签收
const isSelfPick = computed(() => detail.value && detail.value.deliveryMode === 2)

// P0-4 揽收入口：仅取件任务（taskType=1）且未完成（status 1 待执行 / 2 进行中）时显示
const canPickup = computed(
  () =>
    !!detail.value &&
    detail.value.taskType === 1 &&
    (detail.value.status === 1 || detail.value.status === 2)
)

// 验视表单：拒收（2）不在选项内——后端会直接拒绝揽收，必须走拒收流程
const pickupVisible = ref(false)
const pickupSubmitting = ref(false)
const pickupForm = reactive({
  inspectResult: 1 as 1 | 3,
  innerGoods: '',
  actualWeight: '',
})

function openPickup() {
  pickupForm.inspectResult = 1
  pickupForm.innerGoods = ''
  pickupForm.actualWeight = ''
  pickupVisible.value = true
}

async function submitPickup() {
  const d = detail.value
  if (!d) return
  if (pickupForm.inspectResult !== 1 && pickupForm.inspectResult !== 3) {
    uni.showToast({ title: '请选择验视结论', icon: 'none' })
    return
  }
  const weight = pickupForm.actualWeight === '' ? undefined : Number(pickupForm.actualWeight)
  if (weight !== undefined && (!Number.isFinite(weight) || weight <= 0)) {
    uni.showToast({ title: '实重需为大于 0 的数字', icon: 'none' })
    return
  }
  pickupSubmitting.value = true
  try {
    await pickupCollect(d.id, {
      orderNumber: d.orderNumber,
      inspected: 1,
      inspectResult: pickupForm.inspectResult,
      innerGoods: pickupForm.innerGoods.trim() || undefined,
      actualWeight: weight,
    })
    uni.showToast({ title: '揽收成功', icon: 'success' })
    pickupVisible.value = false
    loadDetail()
  } catch (e) {
    // 后端 400（未验视/缺结论/拒收）已在请求层提示，这里只补操作失败态，避免弹窗假成功
    uni.showToast({ title: '揽收失败，请重试', icon: 'none' })
  } finally {
    pickupSubmitting.value = false
  }
}

function statusView(s?: number) {
  return taskStatusView(s)
}
function typeView(t?: number) {
  return taskTypeView(t)
}

// route 返回可能是数组，或 {items:[...]} / {routeList:[...]}，统一兜底
function normalizeRoute(r: any): any[] {
  if (!r) return []
  if (Array.isArray(r)) return r
  if (Array.isArray(r.items)) return r.items
  if (Array.isArray(r.routeList)) return r.routeList
  return []
}

async function loadDetail() {
  loading.value = true
  try {
    const [d, r] = await Promise.all([taskDetail(id.value), taskRoute(id.value)])
    detail.value = d || null
    routeList.value = normalizeRoute(r)
    errorMsg.value = ''
    if (autoNav.value && detail.value) {
      autoNav.value = false
      openTaskNav(detail.value)
    }
  } catch (e) {
    // 失败已由请求层统一提示；清空详情与路线并置内联错误，避免旧数据残留/白屏
    detail.value = null
    routeList.value = []
    errorMsg.value = '任务详情加载失败，请重试'
  } finally {
    loading.value = false
  }
  if (autoOpenPickup.value) {
    autoOpenPickup.value = false
    if (canPickup.value) {
      openPickup()
    } else {
      feedbackScan('error', '该任务不属于当前快递员或当前状态不可揽收')
    }
  }
}

/** 扫客户取件二维码出库：走既有 PICKUP_VERIFY 离线队列 */
function onScanPickupQrcode() {
  uni.scanCode({
    success: async (res) => {
      const parsed = parseScanResult(res.result || '')
      if (parsed.kind !== 'PICKUP_QR') {
        feedbackScan('error', '请扫客户取件二维码')
        return
      }
      try {
        const r = await submitPickupVerify({ orderId: parsed.orderNo, pickupCode: parsed.pickupCode })
        if (!r.queued) feedbackScan('error', r.message)
        else if (r.online) uni.showToast({ title: '核销已提交', icon: 'success' })
        else feedbackScan('duplicate', r.message)
      } catch {
        feedbackScan('error', '核销失败，请重试')
      }
    },
    fail: () => feedbackScan('error', '已取消扫码'),
  })
}

function goSign() {
  uni.navigateTo({
    url:
      '/pages/courier/pod/sign?tranOrderId=' +
      (detail.value?.tranOrderId || id.value) +
      '&orderNumber=' +
      (detail.value?.orderNumber || ''),
  })
}
function goWarehousing() {
  uni.navigateTo({
    url: '/pages/courier/task/warehousing?tranOrderId=' + (detail.value?.tranOrderId || id.value),
  })
}

// 入自提点（VLG-03）：确认后调 BFF 编排端点，成功后刷新详情隐藏入口
// 《110》§2.2 补齐（2026-12-31）：断网或网络类失败时转 staff 离线队列（INBOUND_ARRIVE），
// 由后端恢复网络后做与在线相同的两步（oms 写入库时间 + work 任务置完成），两步都幂等、重放安全。
// 业务类失败（如支付未结清、任务已取消）不进队列，直接提示，避免把确定失败的条目反复重试。
function handlePickupArrive() {
  const d = detail.value
  if (!d) return
  uni.showModal({
    title: '入自提点',
    content: '确认该包裹已送达自提点并交接入库吗？',
    success: async (res) => {
      if (!res.confirm) return
      const orderNo = d.orderNumber || ''
      const queueOffline = async () => {
        const q = await submitInboundArrive({ orderId: orderNo, orderNo })
        if (q.queued) {
          uni.showToast({ title: q.message, icon: 'none' })
          return true
        }
        errorMsg.value = q.message || '入自提点操作失败，请重试'
        return false
      }
      // 断网：不白等超时，直接入队
      const connected = await new Promise<boolean>((resolve) => {
        uni.getNetworkType({
          success: (r: any) => resolve(r?.networkType !== 'none'),
          fail: () => resolve(false),
        })
      })
      if (!connected) {
        await queueOffline()
        return
      }
      try {
        await pickupArrive(d.tranOrderId || id.value, d.pickupOrgId || '')
        uni.showToast({ title: '已入自提点', icon: 'success' })
        loadDetail()
      } catch (e) {
        // 在线调用失败：网络不可达/超时也转队列（幂等可重放）；业务拒绝按队列预检拒收，不改状态
        // guard-allow R1: 用户可见反馈在被调用的 queueOffline() 内（成功 showToast / 失败 errorMsg），本块只负责转队列
        const queued = await queueOffline()
        if (!queued) return
      }
    },
  })
}
function goHandover() {
  uni.navigateTo({
    url: '/pages/courier/task/handover?tranOrderId=' + (detail.value?.tranOrderId || id.value),
  })
}
function goVerify() {
  uni.navigateTo({
    url: '/pages/courier/task/verify?orderNumber=' + (detail.value?.orderNumber || ''),
  })
}
// 异常上报：tranOrderId 优先，任务 id 作为 transportTaskId 兜底（report 页三参容错）
function goException() {
  uni.navigateTo({
    url:
      '/pages/courier/exception/report?tranOrderId=' +
      (detail.value?.tranOrderId || id.value) +
      '&orderNumber=' +
      encodeURIComponent(detail.value?.orderNumber || '') +
      '&transportTaskId=' +
      id.value,
  })
}
// 配送路线：route 页按任务 id 取节点 + 10s 轮询实时位置
function goRoute() {
  uni.navigateTo({ url: '/pages/courier/task/route?id=' + id.value })
}

// 底部操作收敛（P2-1）：按原模板顺序收集当前状态下全部可见动作，主操作按业务优先级挑 1 个外露，
// 其余进「更多」系统 action-sheet；不删除任何动作与显隐条件。
interface TaskAction {
  key: string
  text: string
  run: () => void
}
const allActions = computed<TaskAction[]>(() => {
  const d = detail.value
  if (!d) return []
  const list: TaskAction[] = []
  if (canPickup.value) list.push({ key: 'pickup', text: '揽收', run: openPickup })
  list.push({ key: 'scanOut', text: '扫取件码出库', run: onScanPickupQrcode })
  if (!isSelfPick.value) list.push({ key: 'sign', text: '去签收', run: goSign })
  if (isSelfPick.value && !d.pickupArriveTime) {
    list.push({ key: 'arrive', text: '入自提点', run: handlePickupArrive })
  }
  list.push({ key: 'warehouse', text: '入库', run: goWarehousing })
  list.push({ key: 'handover', text: '交接', run: goHandover })
  list.push({ key: 'verify', text: '核验', run: goVerify })
  list.push({ key: 'exception', text: '异常上报', run: goException })
  return list
})
// 主操作优先级：取件任务先揽收 → 自提件先入点 → 上门件去签收 → 兜底扫码出库
const primaryAction = computed<TaskAction | null>(() => {
  const d = detail.value
  let key = 'scanOut'
  if (canPickup.value) key = 'pickup'
  else if (isSelfPick.value && d && !d.pickupArriveTime) key = 'arrive'
  else if (!isSelfPick.value) key = 'sign'
  return allActions.value.find((a) => a.key === key) || allActions.value[0] || null
})
const moreActions = computed<TaskAction[]>(() =>
  allActions.value.filter((a) => a.key !== primaryAction.value?.key)
)
function openMoreActions() {
  const items = moreActions.value
  if (!items.length) return
  uni.showActionSheet({
    itemList: items.map((a) => a.text),
    success: (res) => {
      const action = items[res.tapIndex]
      if (action) action.run()
    },
    // 用户取消不提示
    fail: () => {},
  })
}

// 联系客户（PI-02）：详情里的号码已脱敏展示，拨号前按次向服务端取真号，
// 服务端做归属校验 + 审计日志，前端不缓存也不落明文
async function callPhone(type: 'sender' | 'receiver') {
  if (!id.value) return
  try {
    const res: any = await contactPhone(id.value, type)
    const phone = res?.phone
    if (!phone) {
      uni.showToast({ title: '未获取到联系电话', icon: 'none' })
      return
    }
    // fail 必须给反馈：静默失败会让用户以为点了没反应（H5/无 SIM 环境必然走这里）
    uni.makePhoneCall({
      phoneNumber: String(phone),
      fail: () => {
        uni.showToast({ title: '拨号失败，请检查设备后重试', icon: 'none' })
      },
    })
  } catch (e) {
    uni.showToast({ title: '获取联系电话失败，请重试', icon: 'none' })
  }
}

// 地图导航（DIS-01）：有订单坐标优先按坐标调起地图（uni.openLocation / H5 高德标点），
// 没坐标回落地址文本检索；H5 无坐标沿用高德搜索，App 端无坐标复制地址便于粘贴到地图 App
function isValidCoord(v?: string | null): boolean {
  return v != null && v !== '' && Number.isFinite(Number(v))
}

function navTo(address?: string, lng?: string | null, lat?: string | null) {
  const addr = (address || '').trim()
  const hasCoord = isValidCoord(lng) && isValidCoord(lat)
  // #ifdef H5
  if (hasCoord) {
    window.open(`https://uri.amap.com/marker?position=${lng},${lat}&name=${encodeURIComponent(addr || '任务地址')}`, '_blank')
    return
  }
  if (!addr) return
  window.open(`https://uri.amap.com/search?keyword=${encodeURIComponent(addr)}`, '_blank')
  // #endif
  // #ifndef H5
  if (hasCoord) {
    uni.openLocation({
      latitude: Number(lat),
      longitude: Number(lng),
      name: addr || '任务地址',
      address: addr,
      fail: () => {
        if (!addr) return
        uni.setClipboardData({
          data: addr,
          success: () => uni.showToast({ title: '地址已复制', icon: 'none' }),
        })
      },
    })
    return
  }
  if (!addr) return
  uni.setClipboardData({
    data: addr,
    success: () => uni.showToast({ title: '地址已复制', icon: 'none' }),
  })
  // #endif
}

// 列表「导航」直达：取件去寄件地、派件去收件地（详情已带坐标与完整地址）
function openTaskNav(d: any) {
  if (!d) return
  if (d.taskType === 1) {
    navTo(d.sender?.address, d.senderLng, d.senderLat)
  } else {
    navTo(d.receiver?.address, d.receiverLng, d.receiverLat)
  }
}

// onLoad 直接接收页面参数（uni-app 自动注入，不能从 'vue' 导入）
onLoad((options: any) => {
  id.value = options?.id || ''
  autoOpenPickup.value = options?.autoPickup === '1'
  autoNav.value = options?.autoNav === '1'
  loadWatermark()
  loadDetail()
})

// 签收/拒收/入库/交接等操作页返回后任务状态会变：onShow 重新拉详情，避免按钮与状态陈旧可重复提交。
// 首屏跳过一次，避免与 onLoad 的首次 loadDetail 重复请求。
let firstShow = true
onShow(() => {
  if (firstShow) {
    firstShow = false
    return
  }
  if (id.value) loadDetail()
})
</script>

<style lang="scss" scoped>
.head-card {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.head-no {
  display: flex;
  flex-direction: column;
}
.head-label {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.head-value {
  min-width: 0;
  overflow-wrap: anywhere;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-top: var(--s-1);
}
.head-tags {
  display: flex;
  gap: var(--s-2);
}
.addr-title {
  display: block;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-2);
}
/* PI-02 地址水印：内嵌在地址卡内（非全屏 fixed 层），截图即带，不提供单独关闭入口 */
.addr-card {
  position: relative;
  overflow: hidden;
}
.wm-layer {
  position: absolute;
  inset: 0;
  display: flex;
  flex-wrap: wrap;
  align-content: space-around;
  justify-content: space-around;
  pointer-events: none;
}
.wm-text {
  transform: rotate(-25deg);
  font-size: var(--f-tip);
  color: var(--c-text-3);
  opacity: 0.12;
  white-space: nowrap;
}
.addr-title--flat {
  margin-bottom: 0;
}
/* 电话/地址行可点，命中区不得只有文字行高（原约 21px） */
.addr-row {
  display: flex;
  align-items: center;
  min-height: var(--sz-88);
  font-size: var(--f-aux);
  margin-top: var(--s-1);
}
.addr-key {
  width: var(--sz-140);
  color: var(--c-text-3);
}
.addr-val {
  flex: 1 1 auto;
  min-width: 0;
  overflow-wrap: anywhere;
  color: var(--c-text-2);
}
.addr-link {
  color: var(--c-primary);
}
.row-hover {
  background-color: var(--c-primary-light);
}
.addr-val.amount {
  color: var(--c-error);
  font-weight: var(--fw-semibold);
}
.route-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: var(--s-2);
}
.route-entry {
  display: inline-flex;
  align-items: center;
  min-height: var(--sz-88);
  padding: 0 var(--s-2);
  font-size: var(--f-aux);
  color: var(--c-primary);
}
.route-empty {
  display: block;
  font-size: var(--f-tip);
  color: var(--c-text-3);
  padding: var(--s-1) 0;
}
.route-node {
  display: flex;
  justify-content: space-between;
  flex: 1;
  padding-bottom: var(--s-3);
  border-bottom: 1rpx solid var(--c-border);
}
.tl-row {
  display: flex;
  align-items: flex-start;
}
.tl-dot {
  width: var(--s-3);
  height: var(--s-3);
  border-radius: var(--r-round);
  background: var(--c-primary);
  margin: var(--s-2) var(--s-3) 0 0;
  flex-shrink: 0;
}
.route-agency {
  font-size: var(--f-aux);
  color: var(--c-text-1);
}
.route-time {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
/* 底栏布局已统一到全局 .action-bar（单行横滑），此处不再重复定义 */
.state-block {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--s-4);
  padding: var(--s-6) var(--s-4);
}
.state-text {
  font-size: var(--f-body);
  color: var(--c-text-3);
}

/* P0-4 收寄验视弹窗 */
.pickup-form {
  display: flex;
  flex-direction: column;
  gap: var(--s-4);
  width: var(--sz-620);
  padding: var(--s-5);
  background: var(--c-surface);
  box-sizing: border-box;
}
.pickup-title {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.pickup-tip {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  line-height: 1.5;
}
.pickup-field {
  display: flex;
  flex-direction: column;
  gap: var(--s-2);
}
.pickup-label {
  font-size: var(--f-tip);
  color: var(--c-text-2);
}
.pickup-actions {
  display: flex;
  gap: var(--s-3);
  margin-top: var(--s-2);
}
/* 底栏收敛为「主操作 + 更多」：主按钮占满剩余宽度，更多按钮固定不缩 */
.primary-action-btn {
  flex: 1 1 auto;
  min-width: 0;
}
.more-action-btn {
  flex: 0 0 auto;
}
</style>
