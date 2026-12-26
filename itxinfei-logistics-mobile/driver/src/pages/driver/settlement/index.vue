<template>
  <view class="page">
    <view class="card">
      <view class="row">
        <text class="label">结算状态</text>
        <picker :range="statusLabels" :value="statusIndex" @change="onStatusChange">
          <view class="picker-value">
            <text class="value">{{ statusLabels[statusIndex] }}</text>
            <u-icon name="arrow-right" color="var(--c-text-4)" size="14" />
          </view>
        </picker>
      </view>
    </view>

    <StatusBlock
      :state="pageState"
      :message="errorMsg"
      empty-text="还没有结算单，跑完一个结算周期后由车队核账生成"
      @retry="reload"
    >
      <view v-for="item in list" :key="item.id" class="card settle-card">
        <view class="settle-head">
          <text class="settle-no">{{ item.settleNo }}</text>
          <u-tag :text="statusText(item.status)" :type="statusTagType(item.status)" size="mini" plain />
        </view>
        <text class="period">{{ periodText(item) }}</text>

        <view class="row">
          <text class="label">完成趟次</text>
          <text class="value">{{ item.tripCount ?? '—' }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">基础工资</text>
          <text class="value">{{ money(item.baseWage) }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">趟次提成</text>
          <text class="value">{{ money(item.tripFee) }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">补贴</text>
          <text class="value">{{ money(item.allowance) }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">扣款</text>
          <text class="value deduction">{{ item.deduction ? '−' + money(item.deduction) : '—' }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label total-label">应发合计</text>
          <text class="total-value">{{ money(item.totalAmount) }}</text>
        </view>

        <view v-if="item.auditRemark" class="remark">
          <text class="remark-text">核账说明：{{ item.auditRemark }}</text>
        </view>
        <text v-if="item.paidTime" class="paid">发放时间 {{ item.paidTime }}</text>
      </view>

      <view v-if="hasMore" class="more">
        <u-button :loading="loadingMore" text="加载更多" size="small" @click="loadMore" />
      </view>
      <text class="note">金额以车队核账结果为准；对扣款有疑问请在班后联系车队长，App 内不提供申诉入口。</text>
    </StatusBlock>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import StatusBlock from '@/components/StatusBlock.vue'
import { mySettlements, type SettlementItem } from '@/common/api/settlement'
import { debounce, requestSafe, RequestState } from '@/common/request/safe'

/**
 * 我的结算（司机端只读页）。
 *
 * 司机一直只能在后台看结算单，App 里看不到自己这趟跑了多少钱，对扣款有疑问也没有依据。
 * 本页只查不算：总额、扣款、状态全部用后端值，前端再算一遍必然和核账结果对不上。
 * driverId 不在前端传，BFF 一律按登录态取本人。
 */

const statusLabels = ['全部', '待审核', '已审核', '已发放']
// 与后端结算状态码对齐：0 待审核 / 1 已审核 / 2 已发放
const statusCodes: Array<number | undefined> = [undefined, 0, 1, 2]
const statusIndex = ref(0)

const list = ref<SettlementItem[]>([])
const page = ref(1)
const pageSize = 10
const total = ref(0)
const loading = ref(true)
const loadingMore = ref(false)
const failed = ref(false)
const errorMsg = ref('')

const hasMore = computed(() => list.value.length < total.value)
const pageState = computed(() =>
  loading.value ? 'loading' : failed.value ? 'fail' : list.value.length === 0 ? 'empty' : 'success'
)

function money(v?: number | null): string {
  if (v == null) return '—'
  return `¥${Number(v).toFixed(2)}`
}

function periodText(item: SettlementItem): string {
  if (!item.periodStart && !item.periodEnd) return '结算周期未登记'
  return `结算周期 ${item.periodStart || '—'} 至 ${item.periodEnd || '—'}`
}

function statusText(s?: number | null): string {
  if (s === 0) return '待审核'
  if (s === 1) return '已审核'
  if (s === 2) return '已发放'
  return '状态未知'
}

function statusTagType(s?: number | null): 'primary' | 'success' | 'warning' | 'error' | 'info' {
  if (s === 2) return 'success'
  if (s === 1) return 'primary'
  if (s === 0) return 'warning'
  return 'info'
}

async function fetchPage(targetPage: number, append: boolean) {
  if (append) loadingMore.value = true
  else loading.value = true
  failed.value = false
  errorMsg.value = ''

  const status = statusCodes[statusIndex.value]
  const res = await requestSafe(() => mySettlements({ page: targetPage, pageSize, status }), {
    fallback: '结算单加载失败，请检查网络后重试',
  })

  if (res.state === RequestState.FAIL) {
    failed.value = true
    errorMsg.value = res.message
    if (!append) list.value = []
  } else {
    const data: any = res.data || {}
    const records: SettlementItem[] = data.records || []
    total.value = Number(data.total ?? 0)
    list.value = append ? list.value.concat(records) : records
    page.value = targetPage
  }
  loading.value = false
  loadingMore.value = false
}

function reload() {
  fetchPage(1, false)
}

function loadMore() {
  if (loadingMore.value || !hasMore.value) return
  fetchPage(page.value + 1, true)
}

// picker 连选加 200ms 防抖：只按最后一次状态查询，避免并发响应乱序覆盖
const onStatusChange = debounce((e: any): void => {
  const idx = Number(e?.detail?.value ?? 0)
  if (idx === statusIndex.value) return
  statusIndex.value = Number.isFinite(idx) ? idx : 0
  reload()
}, 200)

onShow(() => {
  reload()
})
</script>

<style lang="scss" scoped>
.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--s-2) 0;
}

.label {
  font-size: var(--f-body);
  color: var(--c-text-3);
}

.value {
  font-size: var(--f-body);
  color: var(--c-text-1);
}

.picker-value {
  display: flex;
  align-items: center;
  gap: var(--s-1);
}

.settle-card {
  margin-bottom: var(--s-3);
}

.settle-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.settle-no {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}

.period {
  display: block;
  margin-top: var(--s-1);
  margin-bottom: var(--s-2);
  font-size: var(--f-tip);
  color: var(--c-text-4);
}

.deduction {
  color: var(--c-danger);
}

.total-label {
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}

.total-value {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-brand);
}

.remark {
  margin-top: var(--s-2);
  padding: var(--s-2);
  border-radius: var(--r-sm);
  background: var(--c-bg-2);
}

.remark-text {
  font-size: var(--f-tip);
  line-height: 1.6;
  color: var(--c-text-3);
}

.paid {
  display: block;
  margin-top: var(--s-2);
  font-size: var(--f-tip);
  color: var(--c-text-4);
}

.more {
  padding: var(--s-3) 0;
}

.note {
  display: block;
  margin: 0 var(--s-1);
  font-size: var(--f-tip);
  line-height: 1.7;
  color: var(--c-text-4);
}
</style>
