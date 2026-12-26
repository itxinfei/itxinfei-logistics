<template>
  <view class="page">
    <u-navbar
      title="申请理赔"
      :auto-back="true"
      :borderBottom="false"
      bgColor="var(--c-surface)"
      title-color="var(--c-text-1)"
      left-icon-color="var(--c-text-1)"
      placeholder
    />

    <view class="card">
      <view class="info-row">
        <text class="info-label">运单号</text>
        <view class="picker-value">
          <text class="info-value">{{ orderNo || orderId || '—' }}</text>
          <text class="scan-link" @click="onScanOrder">扫码定位</text>
        </view>
      </view>
      <u-line></u-line>
      <view class="info-row">
        <text class="info-label">理赔单号</text>
        <text class="info-value">{{ lastClaimNo || '提交后生成' }}</text>
      </view>
    </view>

    <view class="card">
      <view class="card-title">异常情况</view>
      <view class="info-row" @click="openTypePicker">
        <text class="info-label">异常类型</text>
        <view class="picker-value">
          <text :class="['info-value', form.exceptionType ? '' : 'placeholder']">
            {{ typeLabel || '请选择' }}
          </text>
          <u-icon name="arrow-right" color="var(--c-text-4)" size="14" />
        </view>
      </view>
      <u-line></u-line>
      <view class="textarea-wrap">
        <textarea
          aria-label="异常情况描述"
          v-model="form.remark"
          class="textarea"
          placeholder="请描述货物受损/丢失情况、发生时间地点，便于客服核实（500 字以内）"
          placeholder-class="ph"
          maxlength="500"
          :show-confirm-bar="false"
        />
        <text class="counter">{{ (form.remark || '').length }}/500</text>
      </view>
    </view>

    <view class="tips">
      <text class="tip-line">· 提交后由客服核实定责，定责结果和赔付进度会在下方同步。</text>
      <text class="tip-line">· 理赔判定以运单签收记录、照片凭证和保险条款为准。</text>
    </view>

    <view class="submit">
      <u-button
        type="error"
        text="提交理赔申请"
        shape="circle"
        :loading="submitting"
        :disabled="!canSubmit"
        @click="submit"
      />
    </view>

    <view v-if="claims.length" class="card">
      <view class="card-title">本单理赔记录</view>
      <view v-for="c in claims" :key="c.id" class="claim-item">
        <view class="claim-head">
          <text class="claim-type">{{ typeLabelOf(c.exceptionType) }}</text>
          <u-tag :text="statusText(c.status)" :type="statusTagType(c.status)" size="mini" plain />
        </view>
        <text class="claim-time">登记时间 {{ c.registerTime || '—' }}</text>
        <text v-if="c.remark" class="claim-remark">{{ c.remark }}</text>
        <text v-if="c.responsibleParty" class="claim-party">责任方：{{ c.responsibleParty }}</text>
      </view>
    </view>

    <!-- 历史查询失败要显式说明，否则会被读成「本单没有理赔记录」而重复申请 -->
    <view v-else-if="claimsError" class="tips">
      <text class="tip-line">本单历史理赔记录加载失败，不影响本次申请；可重新扫码定位后再试。</text>
    </view>
  </view>
</template>

<script setup>
// guard-allow R9: 轻表单（异常类型 + 备注），校验跨字段且依赖扫码定位结果，集中在 canSubmit 计算属性与 submit 入口，u-form rules 表达不了
import { computed, reactive, ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import { CLAIM_TYPES, registerClaim, claimByOrder } from '@/common/api/claim.js'
import { scanWaybill, feedbackScan } from '@shared/scan/scan-code'

/**
 * 申请理赔（货主端）。
 *
 * 以前只有客服能在后台登记理赔，货主发现货损只能在电话里说，事后没有凭证。
 * 本页只负责「发起 + 看进度」，定责和赔付仍由客服在后台完成。
 * orderId 从运单详情页带进来，BFF 会用登录态核对订单归属，不是本人订单直接 403。
 */

const orderId = ref('')
const orderNo = ref('')
const lastClaimNo = ref('')
const submitting = ref(false)
const claims = ref([])
const claimsError = ref(false)

const form = reactive({ exceptionType: '', remark: '' })

const typeLabel = computed(() => typeLabelOf(form.exceptionType))
const canSubmit = computed(() => !!orderId.value && !!form.exceptionType && !submitting.value)

function typeLabelOf(v) {
  const hit = CLAIM_TYPES.find((t) => t.value === v)
  return hit ? hit.label : ''
}

function statusText(s) {
  // 与后端 ExceptionClaimStatus 对齐：0 已登记 / 1 已定责 / 2 已赔付 / 9 已撤销
  if (s === 0) return '待核实'
  if (s === 1) return '已定责'
  if (s === 2) return '已赔付'
  if (s === 9) return '已撤销'
  return '处理中'
}

function statusTagType(s) {
  if (s === 2) return 'success'
  if (s === 1) return 'primary'
  if (s === 9) return 'info'
  return 'warning'
}

function openTypePicker() {
  uni.showActionSheet({
    itemList: CLAIM_TYPES.map((t) => t.label),
    success: ({ tapIndex }) => {
      form.exceptionType = CLAIM_TYPES[tapIndex].value
    },
  })
}

async function loadClaims() {
  if (!orderId.value) return
  claimsError.value = false
  try {
    const res = await claimByOrder(orderId.value)
    const data = res && (res.data || res)
    claims.value = (data && data.records) || []
    if (claims.value.length) lastClaimNo.value = claims.value[0].claimNo || ''
  } catch (e) {
    claimsError.value = true
    claims.value = []
  }
}

// 扫纯数字订单ID定位理赔订单（Q-1=A：长运单号禁止直接当 orderId 提交）
async function onScanOrder() {
  const parsed = await scanWaybill('请扫纯数字订单ID')
  if (!parsed) return
  if (!/^\d{8,24}$/.test(parsed.orderNo)) {
    feedbackScan('error', '仅支持扫纯数字订单ID，请从订单详情进入或联系客服')
    return
  }
  orderId.value = parsed.orderNo
  orderNo.value = ''
  feedbackScan('success', '已定位订单，请核对后提交')
  await loadClaims()
}

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    const res = await registerClaim({
      orderId: Number(orderId.value),
      exceptionType: form.exceptionType,
      remark: (form.remark || '').trim() || null,
    })
    const created = res && (res.data || res)
    lastClaimNo.value = (created && created.claimNo) || ''
    uni.showToast({ title: '已提交，客服会尽快核实', icon: 'none' })
    form.exceptionType = ''
    form.remark = ''
    await loadClaims()
  } catch (e) {
    const msg = (e && (e.message || e.msg)) || '提交失败，请稍后重试'
    uni.showToast({ title: msg, icon: 'none' })
  } finally {
    submitting.value = false
  }
}

onLoad((options) => {
  orderId.value = (options && (options.orderId || options.id)) || ''
  orderNo.value = (options && options.orderNo) || ''
  loadClaims()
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
  min-height: var(--sz-180);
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

.claim-item {
  padding: var(--s-2) 0;
  border-bottom: 1px solid var(--c-line);
}

.claim-item:last-child {
  border-bottom: none;
}

.claim-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.claim-type {
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-medium);
}

.claim-time,
.claim-party {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  color: var(--c-text-4);
}

.claim-remark {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  line-height: 1.6;
  color: var(--c-text-3);
}
</style>
