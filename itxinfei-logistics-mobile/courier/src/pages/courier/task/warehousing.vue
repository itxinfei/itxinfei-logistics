<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />
    <!-- 单条确认：从任务详情进入时（提交按钮统一走底部 ActionBar） -->
    <view v-if="tranOrderId" class="card">
      <text class="title">运单信息</text>
      <text class="desc">确认后将运单标记为已入库，请核对运单信息无误。</text>
      <view class="order-no">运单号：{{ tranOrderId }}</view>
    </view>

    <!-- 连续扫码批量入库（《70》§3.3）：无需退出本页，逐条成功提示 + 批次计数 -->
    <view class="card">
      <view class="scan-head">
        <text class="title">扫码批量入库</text>
        <text class="count">{{ progressText }}</text>
      </view>
      <text class="desc">连续扫码逐条入库，扫完自动记录，无需退出本页。</text>
      <view class="expected-row">
        <text class="expected-label">应扫件数（选填）</text>
        <input v-model="expectedInput" class="expected-input" type="number" aria-label="应扫件数" placeholder="选填，填写后显示进度" />
      </view>

      <view v-if="batch.length" class="batch-list">
        <view v-for="(it, i) in batch" :key="i" class="batch-row">
          <u-icon
            :name="it.ok ? 'checkmark-circle-fill' : 'close-circle-fill'"
            :color="it.ok ? 'var(--c-success)' : 'var(--c-error)'"
            size="16"
          ></u-icon>
          <text class="batch-no">{{ it.code }}</text>
          <text class="batch-msg" :class="{ err: !it.ok }">{{ it.msg }}</text>
        </view>
      </view>
    </view>

    <!-- 唯一底部固定层：单条场景「入库」为主、「扫码入库」为辅；仅批量场景时扫码按钮独占整行 -->
    <ActionBar>
      <u-button
        v-if="tranOrderId"
        type="primary"
        text="入库"
        shape="circle"
        :loading="loading"
        @click="onConfirm"
      ></u-button>
      <u-button
        plain
        :text="continuous ? '停止连续扫码' : '开始连续扫码'"
        shape="circle"
        :loading="scanning"
        @click="toggleContinuous"
      ></u-button>
      <u-button
        v-if="!continuous"
        plain
        text="扫一单入库"
        shape="circle"
        :loading="scanning"
        @click="onScan"
      ></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
// guard-allow R9: 轻表单（运单ID + 扫码），校验是「单条 / 连续扫码批量」两条分支的手写前置判断，u-form rules 表达不了
// 入库：单条（带 tranOrderId 从任务详情进入）+ 连续扫码批量（无 param 时扫码逐条入库）
// 后端仅单条 PUT /courier/warehousing/{id}，批量由前端循环调用实现，不新增后端契约。
import { ref, computed } from 'vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import ActionBar from '@/components/ActionBar.vue'
import { warehousing } from '@/common/api/courier'
import { scanWaybill, formatScanProgress, feedbackScan } from '@shared/scan/scan-code'
import { onLoad, onHide, onUnload } from '@dcloudio/uni-app'

const tranOrderId = ref('')
const loading = ref(false)
const scanning = ref(false)
const continuous = ref(false)
const expectedInput = ref('')
const doneCount = ref(0)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')
const batch = ref<{ code: string; ok: boolean; msg: string }[]>([])
const expectedCount = computed(() => Math.max(0, Number(expectedInput.value) || 0))
const progressText = computed(() =>
  expectedCount.value > 0
    ? formatScanProgress(doneCount.value, expectedCount.value)
    : `本次已扫 ${doneCount.value} 件`
)

onLoad((options: any) => {
  tranOrderId.value = options?.tranOrderId || ''
})

// 切后台/卸载时停止自动重唤起，避免回到页面后相机被意外拉起
onHide(() => { continuous.value = false })
onUnload(() => { continuous.value = false })

async function onConfirm() {
  if (!tranOrderId.value) {
    uni.showToast({ title: '缺少运单标识', icon: 'none' })
    return
  }
  if (loading.value) return
  loading.value = true
  try {
    await warehousing(tranOrderId.value)
    uni.showToast({ title: '入库成功', icon: 'success' })
    errorMsg.value = ''
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e) {
    errorMsg.value = '入库失败，请重试'
  } finally {
    loading.value = false
  }
}

// 单次扫码入库：H5 演示站由 scanWaybill 走手输兜底
async function onScan() {
  if (scanning.value) return
  scanning.value = true
  try {
    const parsed = await scanWaybill('请扫面单主运单条码')
    if (parsed) await submitOne(parsed.orderNo)
  } finally {
    scanning.value = false
  }
}

// 连续扫码：扫完自动再唤起相机，用户取消或切页才退出（《131》S3）
async function toggleContinuous() {
  if (continuous.value) {
    continuous.value = false
    return
  }
  continuous.value = true
  scanning.value = true
  try {
    while (continuous.value) {
      const parsed = await scanWaybill('请扫面单主运单条码')
      if (!parsed) {
        continuous.value = false
        break
      }
      await submitOne(parsed.orderNo)
    }
  } finally {
    continuous.value = false
    scanning.value = false
  }
}

async function submitOne(code: string) {
  if (batch.value.some((b) => b.code === code)) {
    pushBatch(code, false, '重复扫描')
    feedbackScan('duplicate', '已扫过，未重复入库')
    return
  }
  try {
    await warehousing(code)
    doneCount.value++
    pushBatch(code, true, '入库成功')
    feedbackScan('success', '入库成功')
  } catch (e) {
    errorMsg.value = '入库失败，请重试'
    pushBatch(code, false, '入库失败')
    feedbackScan('error', '入库失败，请核对运单状态')
  }
}

function pushBatch(code: string, ok: boolean, msg: string) {
  batch.value.unshift({ code, ok, msg })
  if (batch.value.length > 20) batch.value.pop()
}
</script>

<style lang="scss" scoped>
.title {
  display: block;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.desc {
  display: block;
  font-size: var(--f-aux);
  color: var(--c-text-2);
  margin-top: var(--s-2);
}
.order-no {
  display: block;
  font-size: var(--f-body);
  color: var(--c-text-1);
  margin-top: var(--s-3);
  font-weight: var(--fw-semibold);
}
.scan-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
}
.count {
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.count-num {
  font-size: var(--f-sub);
  color: var(--c-primary);
  font-weight: var(--fw-semibold);
}
.expected-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
  margin-top: var(--s-3);
}
.expected-label {
  font-size: var(--f-aux);
  color: var(--c-text-2);
}
.expected-input {
  width: var(--sz-180);
  min-height: var(--sz-88);
  padding: 0 var(--s-3);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-sm);
  font-size: var(--f-aux);
  color: var(--c-text-1);
}
.batch-list {
  margin-top: var(--s-3);
  border-top: 2rpx solid var(--c-border);
  padding-top: var(--s-2);
}
.batch-row {
  display: flex;
  align-items: center;
  padding: var(--s-2) 0;
}
.batch-no {
  flex: 1;
  margin-left: var(--s-3);
  font-size: var(--f-aux);
  color: var(--c-text-1);
  word-break: break-all;
}
.batch-msg {
  font-size: var(--f-tip);
  color: var(--c-success);
  flex-shrink: 0;
}
.batch-msg.err {
  color: var(--c-error);
}
</style>
