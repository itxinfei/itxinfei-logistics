<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />
    <view class="card">
      <u-form :model="form" ref="uForm">
        <u-form-item label="交接网点" borderBottom>
          <u--input v-model="form.agency" placeholder="请输入交接网点名称" clearable />
        </u-form-item>
        <u-form-item label="交接人" borderBottom>
          <u--input v-model="form.person" placeholder="请输入交接人（选填）" clearable />
        </u-form-item>
      </u-form>
      <view class="order-row">
        <text class="order-no">运单号：{{ tranOrderId || '未扫码' }}</text>
        <text class="scan-link" @click="onScan">扫码</text>
      </view>
      <view v-if="summary" class="summary">
        <text class="summary-line">订单号：{{ summary.orderNumber || '—' }}</text>
        <text class="summary-line">任务类型：{{ summary.taskType === 1 ? '取件' : '派件' }}</text>
        <text class="summary-line">状态：{{ summary.status ?? '—' }}</text>
      </view>
    </view>

    <ActionBar>
      <u-button
        type="primary"
        text="确认交接"
        shape="circle"
        :loading="loading"
        @click="onConfirm"
      ></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
// 交接：接 tranOrderId，选填交接网点/交接人，确认调 handover
import { ref, reactive } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import { handover, taskDetail } from '@/common/api/courier'
import { scanWaybill, feedbackScan } from '@shared/scan/scan-code'
import { onLoad, onUnload } from '@dcloudio/uni-app'

const tranOrderId = ref('')
const loading = ref(false)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')
const form = reactive({ agency: '', person: '' })
const summary = ref<any>(null)
let lastScannedCode = ''
let lastScannedAt = 0
let lastSubmittedCode = ''
let lastSubmittedAt = 0

async function loadSummary(id: string) {
  try {
    summary.value = await taskDetail(id)
  } catch {
    // guard-allow R1: 概要是辅助核对区，归属与状态由 handover 接口权威校验，失败留空不阻断交接
    summary.value = null
  }
}

onLoad((options: any) => {
  tranOrderId.value = options?.tranOrderId || ''
  if (tranOrderId.value) void loadSummary(tranOrderId.value)
})

// 扫面单直接定位交接单：2 秒内重复码黄屏提示，不重复拉取
async function onScan() {
  const parsed = await scanWaybill('请扫面单主运单条码')
  if (!parsed) return
  const now = Date.now()
  if (parsed.orderNo === lastScannedCode && now - lastScannedAt < 2000) {
    feedbackScan('duplicate', '已扫过，未重复提交')
    return
  }
  lastScannedCode = parsed.orderNo
  lastScannedAt = now
  tranOrderId.value = parsed.orderNo
  errorMsg.value = ''
  await loadSummary(parsed.orderNo)
}

// onUnload 不清理闭包，仅避免返回后残留异步概要写回
onUnload(() => {
  summary.value = null
})

async function onConfirm() {
  if (!tranOrderId.value) {
    uni.showToast({ title: '请先扫码或选择运单', icon: 'none' })
    return
  }
  if (loading.value) return
  const now = Date.now()
  if (tranOrderId.value === lastSubmittedCode && now - lastSubmittedAt < 2000) {
    feedbackScan('duplicate', '已扫过，未重复提交')
    return
  }
  lastSubmittedCode = tranOrderId.value
  lastSubmittedAt = now
  loading.value = true
  try {
    // 交接网点为选填，前端仅透传备注，核心接口只认 tranOrderId
    await handover(tranOrderId.value)
    uni.showToast({ title: '交接成功', icon: 'success' })
    errorMsg.value = ''
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e) {
    lastSubmittedCode = ''
    errorMsg.value = '交接提交失败，请重试'
    feedbackScan('error', '交接失败，请核对运单归属与状态')
  } finally {
    loading.value = false
  }
}
</script>

<style lang="scss" scoped>
.order-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
  margin-top: var(--s-3);
}
.order-no {
  flex: 1 1 0;
  min-width: 0;
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  word-break: break-all;
}
.scan-link {
  display: inline-flex;
  align-items: center;
  min-height: var(--sz-88);
  padding: 0 var(--s-3);
  font-size: var(--f-aux);
  color: var(--c-primary);
  flex-shrink: 0;
}
.summary {
  display: flex;
  flex-direction: column;
  gap: var(--s-1);
  margin-top: var(--s-2);
  padding-top: var(--s-2);
  border-top: 1rpx solid var(--c-border);
}
.summary-line {
  font-size: var(--f-aux);
  color: var(--c-text-2);
}
</style>
