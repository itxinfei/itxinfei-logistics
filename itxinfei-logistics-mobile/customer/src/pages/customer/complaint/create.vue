<template>
  <view class="page">
    <u-navbar
      title="提交工单"
      :auto-back="true"
      :borderBottom="false"
      bgColor="var(--c-surface)"
      title-color="var(--c-text-1)"
      left-icon-color="var(--c-text-1)"
      placeholder
    />

    <view class="card">
      <view class="card-title">工单信息</view>
      <view class="info-row">
        <text class="info-label">关联运单号</text>
        <input
          aria-label="关联运单号"
          v-model="form.orderNoInput"
          class="info-input"
          type="number"
          placeholder="可空，扫码或输入数字订单ID"
          placeholder-class="ph"
        />
        <text class="scan-link" @click="onScanOrder">扫码</text>
      </view>
      <u-line></u-line>
      <view class="info-row" @click="openTypePicker">
        <text class="info-label">工单类型</text>
        <view class="picker-value">
          <text :class="['info-value', form.type ? '' : 'placeholder']">
            {{ typeLabel || '请选择' }}
          </text>
          <u-icon name="arrow-right" color="var(--c-text-4)" size="14" />
        </view>
      </view>
      <u-line></u-line>
      <view class="info-row" @click="openPriorityPicker">
        <text class="info-label">优先级</text>
        <view class="picker-value">
          <text class="info-value">{{ priorityLabel }}</text>
          <u-icon name="arrow-right" color="var(--c-text-4)" size="14" />
        </view>
      </view>
    </view>

    <view class="card">
      <view class="card-title">诉求描述</view>
      <view class="info-row">
        <input
          aria-label="工单标题"
          v-model="form.title"
          class="info-input"
          placeholder="一句话概括（128 字以内）"
          placeholder-class="ph"
          maxlength="128"
        />
      </view>
      <u-line></u-line>
      <view class="textarea-wrap">
        <textarea
          aria-label="问题详细描述"
          v-model="form.description"
          class="textarea"
          placeholder="请详细描述遇到的问题、发生时间地点，便于客服核实（1000 字以内）"
          placeholder-class="ph"
          maxlength="1000"
          :show-confirm-bar="false"
        />
        <text class="counter">{{ (form.description || '').length }}/1000</text>
      </view>
    </view>

    <view class="tips">
      <text class="tip-line">· 提交后由客服受理核实，处理进度可在「我的工单」查看。</text>
      <text class="tip-line">· 涉及货物破损/丢失，客服核实后可能转为理赔流程。</text>
    </view>

    <view class="submit">
      <u-button
        type="error"
        text="提交工单"
        shape="circle"
        :loading="submitting"
        :disabled="!canSubmit"
        @click="submit"
      />
    </view>
  </view>
</template>

<script setup>
// guard-allow R9: 轻表单（类型 + 优先级 + 描述），校验跨字段且依赖扫码定位结果，集中在 canSubmit 计算属性与 submit 入口，u-form rules 表达不了
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { COMPLAINT_TYPES, COMPLAINT_PRIORITIES, complaintTypeLabel, createComplaint } from '@/common/api/complaint.js'
import { scanWaybill, feedbackScan } from '@shared/scan/scan-code'

/**
 * 提交工单（货主端 C19）。
 *
 * 货主遇到服务态度/时效/乱收费等问题，过去只能在电话里说、事后没凭证。
 * 本页只负责「发起」，受理/定责/关闭由客服在后台完成；关联运单可选，BFF 会核对归属。
 */

const submitting = ref(false)
const form = reactive({
  orderNoInput: '',
  type: '',
  priority: 2,
  title: '',
  description: '',
})

const typeLabel = computed(() => complaintTypeLabel(form.type))
const priorityLabel = computed(
  () => COMPLAINT_PRIORITIES.find((p) => p.value === form.priority)?.label || '普通'
)
const canSubmit = computed(
  () => !!form.type && !!form.title.trim() && !!form.description.trim() && !submitting.value
)

function openTypePicker() {
  uni.showActionSheet({
    itemList: COMPLAINT_TYPES.map((t) => t.label),
    success: ({ tapIndex }) => {
      form.type = COMPLAINT_TYPES[tapIndex].value
    },
  })
}

function openPriorityPicker() {
  uni.showActionSheet({
    itemList: COMPLAINT_PRIORITIES.map((p) => p.label),
    success: ({ tapIndex }) => {
      form.priority = COMPLAINT_PRIORITIES[tapIndex].value
    },
  })
}

// 扫纯数字订单ID带出关联订单（Q-1=A：长运单号禁止转 Number，避免 NaN 提交）
async function onScanOrder() {
  const parsed = await scanWaybill('请扫纯数字订单ID')
  if (!parsed) return
  if (!/^\d{8,24}$/.test(parsed.orderNo)) {
    feedbackScan('error', '仅支持扫纯数字订单ID，请从订单详情进入或联系客服')
    return
  }
  form.orderNoInput = parsed.orderNo
  feedbackScan('success', '已填入关联订单ID')
}

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    await createComplaint({
      orderId: form.orderNoInput ? Number(form.orderNoInput) : undefined,
      type: form.type,
      title: form.title.trim(),
      description: form.description.trim(),
      priority: form.priority,
    })
    uni.showToast({ title: '已提交，客服会尽快处理', icon: 'none' })
    form.type = ''
    form.title = ''
    form.description = ''
    form.orderNoInput = ''
    setTimeout(() => uni.redirectTo({ url: '/pages/customer/complaint/list' }), 800)
  } catch (e) {
    const msg = (e && (e.message || e.msg)) || '提交失败，请稍后重试'
    uni.showToast({ title: msg, icon: 'none' })
  } finally {
    submitting.value = false
  }
}

onLoad((options) => {
  // 从运单详情/轨迹带入 orderId 时预填关联运单
  const fromOrder = options && (options.orderId || options.id)
  if (fromOrder) form.orderNoInput = String(fromOrder)
})
</script>

<style lang="scss" scoped>
.card-title {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-3);
}

.info-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--s-2) 0;
}

.info-label {
  font-size: var(--f-body);
  color: var(--c-text-3);
}

.info-value {
  font-size: var(--f-body);
  color: var(--c-text-1);
  max-width: 60%;
  text-align: right;
}

.info-input {
  flex: 1;
  min-width: 0;
  font-size: var(--f-body);
  color: var(--c-text-1);
  text-align: right;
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

.placeholder {
  color: var(--c-text-4);
}

.picker-value {
  display: flex;
  align-items: center;
  gap: var(--s-1);
}

.textarea-wrap {
  padding: var(--s-2) 0 var(--s-1);
}

.textarea {
  width: 100%;
  min-height: var(--sz-200);
  font-size: var(--f-body);
  line-height: 1.6;
  color: var(--c-text-1);
}

.counter {
  display: block;
  text-align: right;
  font-size: var(--f-tip);
  color: var(--c-text-4);
}

.ph {
  color: var(--c-text-4);
}

.tips {
  padding: var(--s-1) var(--s-2) var(--s-3);
}

.tip-line {
  display: block;
  font-size: var(--f-tip);
  line-height: 1.7;
  color: var(--c-text-4);
}

.submit {
  padding: 0 var(--s-1) var(--s-3);
}
</style>
