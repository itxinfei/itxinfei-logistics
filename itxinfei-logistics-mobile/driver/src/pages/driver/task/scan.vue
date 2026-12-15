<template>
  <view class="page">
    <view class="card">
      <view class="card-title">{{ modeText }}</view>
      <view class="mode-row">
        <u-tag :text="modeText" type="primary" size="mini" />
        <text v-if="planNo" class="mode-plan">方案 {{ planNo }}</text>
      </view>
      <!-- 操作前引导：纯提示文案，非数据空态，不走 u-empty 语义 -->
      <view v-if="!ready" class="scan-guide">缺少配载方案参数，请从任务详情进入</view>
      <template v-else>
        <u-button
          type="primary"
          :text="scanButtonText"
          shape="circle"
          :loading="scanning"
          @click="onScan"
        ></u-button>
        <view class="gap-sm"></view>
        <view v-if="lastResult" class="scan-result" aria-live="polite">
          <text class="sr-label">最近一次扫码</text>
          <text class="sr-value">{{ lastResult.scanCode }}</text>
          <text class="sr-status" :class="lastResult.success ? 'is-ok' : 'is-fail'">
            {{ lastResult.message }}
          </text>
        </view>
        <view v-if="errorText" class="scan-error">{{ errorText }}</view>
        <view v-if="successCount > 0" class="scan-count">本次已进入 {{ successCount }} 票</view>
        <view class="scan-tip">计划/已扫件数为申报或人工件数，不做包裹级条码核验</view>
      </template>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { loadPlanScan } from '@/common/api/loadPlan'

const planId = ref('')
const planNo = ref('')
const eventType = ref(1)
const scanning = ref(false)
const successCount = ref(0)
const lastResult = ref<{ scanCode: string; success: boolean; message: string } | null>(null)
// 提交失败的可说明文案（request 已统一 toast 具体原因，这里保留页面内提示）
const errorText = ref('')

const ready = computed(() => !!planId.value)
const modeText = computed(() => (eventType.value === 2 ? '卸车扫码' : '装车扫码'))
const scanButtonText = computed(() => (eventType.value === 2 ? '扫货物条码（卸车）' : '扫订单 / 运单 / 货物条码'))

function onScan() {
  if (!planId.value) return
  uni.scanCode({
    success: async (res) => {
      const scanCode = (res.result || '').trim()
      if (!scanCode) return
      scanning.value = true
      try {
        errorText.value = ''
        // data=false 表示重复扫码（BFF 预判，WORK 幂等兜底），不计入进度
        const counted = await loadPlanScan(planId.value, { scanCode, eventType: eventType.value })
        if (counted === false) {
          lastResult.value = { scanCode, success: false, message: '重复扫码，未重复计数' }
          uni.showToast({ title: '重复扫码，未重复计数', icon: 'none' })
        } else {
          successCount.value += 1
          lastResult.value = { scanCode, success: true, message: '扫码成功，已计入装车进度' }
          uni.showToast({ title: '扫码成功', icon: 'success' })
        }
      } catch (e) {
        // 失败原因由 request 统一 toast；这里保留最近一次记录与页面内提示
        lastResult.value = { scanCode, success: false, message: '扫码失败，请重试' }
        errorText.value = '扫码提交失败，请重试'
      } finally {
        scanning.value = false
      }
    },
    fail: () => {},
  })
}

onLoad((opt: any) => {
  planId.value = opt.planId || ''
  planNo.value = opt.planNo || ''
  eventType.value = Number(opt.eventType) === 2 ? 2 : 1
})
</script>

<style lang="scss" scoped>
.card-title {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-3);
}
.mode-row {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  margin-bottom: var(--s-3);
}
.mode-plan {
  font-size: var(--f-aux);
  color: var(--c-text-2);
}
.scan-guide {
  padding: var(--s-8) var(--s-4);
  text-align: center;
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.scan-result {
  display: flex;
  flex-direction: column;
  padding: var(--s-3);
  background: var(--c-primary-light);
  border-radius: var(--r-md);
}
.sr-label {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.sr-value {
  font-size: var(--f-body);
  color: var(--c-text-1);
  margin-top: var(--s-1);
  word-break: break-all;
}
.sr-status {
  margin-top: var(--s-1);
  font-size: var(--f-aux);
}
.is-ok {
  color: var(--c-success);
}
.is-fail {
  color: var(--c-error);
}
.scan-count {
  margin-top: var(--s-3);
  font-size: var(--f-aux);
  color: var(--c-primary);
}
.scan-tip {
  margin-top: var(--s-2);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.scan-error {
  margin-top: var(--s-3);
  font-size: var(--f-aux);
  color: var(--c-error);
}
</style>
