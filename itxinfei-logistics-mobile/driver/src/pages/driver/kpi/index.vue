<template>
  <view class="page">
    <!-- 月份切换：绩效按月归集，切月只换查询参数，不触发任何重算 -->
    <view class="card">
      <view class="row">
        <text class="label">统计月份</text>
        <picker mode="date" fields="month" :value="month" @change="onMonthChange">
          <view class="month-picker">
            <text class="month-text">{{ month }}</text>
            <u-icon name="arrow-right" color="var(--c-text-4)" size="14" />
          </view>
        </picker>
      </view>
    </view>

    <StatusBlock
      :state="pageState"
      :message="errorMsg"
      empty-text="本月还没有绩效结果，结算后由管理端归集"
      @retry="loadKpi"
    >
      <view class="card kpi-hero">
        <text class="hero-label">准时率</text>
        <text class="hero-value">{{ percent(card.onTimeRate) }}</text>
        <view v-if="card.sigmaFlag === 1 || card.sigmaFlag === 2" class="hero-tag">
          <u-tag
            :text="card.sigmaFlag === 1 ? '显著高于同岗位平均' : '显著低于同岗位平均'"
            :type="card.sigmaFlag === 1 ? 'success' : 'error'"
            size="mini"
            plain
          />
        </view>
        <text class="hero-hint">
          晚到 {{ card.lateCount }} 趟<text v-if="card.avgDelayMinutes">，平均晚 {{ card.avgDelayMinutes }} 分钟</text>
        </text>
      </view>

      <view class="gap-sm"></view>
      <view class="card">
        <view class="card-title">本月明细</view>
        <view class="row">
          <text class="label">作业趟次</text>
          <text class="value">{{ card.jobCount }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">已完成</text>
          <text class="value">{{ card.completedCount }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">准时到达</text>
          <text class="value">{{ card.onTimeCount }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">责任异常</text>
          <text class="value">{{ card.exceptionCount }}</text>
        </view>
        <u-line></u-line>
        <view class="row">
          <text class="label">赔付金额</text>
          <text class="value">{{ money(card.claimAmount) }}</text>
        </view>
      </view>

      <view class="gap-sm"></view>
      <text class="note">{{ kpi.scopeNote }}</text>
      <text class="note">对结果有疑问请在班后联系车队长核对，App 内不提供申诉入口。</text>
    </StatusBlock>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import StatusBlock from '@/components/StatusBlock.vue'
import { myKpi, type MyKpi } from '@/common/api/driver'
import { requestSafe, RequestState } from '@/common/request/safe'
import { debounce } from '@shared/request/safe'

/**
 * 我的绩效（《79》卡 F ④ 司机端只读页）。
 *
 * 数据是管理端归集好的月度快照，本页只查不算：
 * 前端再算一遍比率必然和后端口径对不上，所以准时率、波动标记全部直接用后端值。
 * 没有归集结果时显示"本月还没有绩效结果"，不能显示 0%（那会被读成"全部迟到"）。
 */

const month = ref(currentMonth())
const loading = ref(true)
const failed = ref(false)
const errorMsg = ref('')
const kpi = ref<MyKpi | null>(null)

const card = computed(() => kpi.value?.scorecard ?? null)
const collected = computed(() => !!kpi.value?.collected && !!card.value)

// 三态：加载中 / 失败 / 未归集 / 正常；未归集不算失败，因为等结算本来就是正常状态
const pageState = computed(() =>
  loading.value ? 'loading' : failed.value ? 'fail' : !collected.value ? 'empty' : 'success'
)

function currentMonth(): string {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
}

function percent(v?: number | null): string {
  if (v == null) return '—'
  return `${Number(v).toFixed(2)}%`
}

function money(v?: number | null): string {
  if (v == null) return '—'
  return `¥${Number(v).toFixed(2)}`
}

async function loadKpi() {
  loading.value = true
  failed.value = false
  errorMsg.value = ''
  const res = await requestSafe(() => myKpi(month.value), {
    fallback: '绩效数据加载失败，请检查网络后重试',
  })
  if (res.state === RequestState.FAIL) {
    failed.value = true
    errorMsg.value = res.message
    kpi.value = null
  } else {
    kpi.value = (res.data as MyKpi) || null
  }
  loading.value = false
}

function onMonthChange(e: any): void {
  month.value = String(e?.detail?.value || month.value).slice(0, 7)
  // 月份快速连滑时只发最后一次，避免连打接口
  loadKpiDebounced()
}

const loadKpiDebounced = debounce(() => {
  loadKpi()
}, 300)

onShow(() => {
  loadKpi()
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

.month-picker {
  display: flex;
  align-items: center;
  gap: var(--s-1);
}

.month-text {
  font-size: var(--f-body);
  color: var(--c-text-1);
}

.kpi-hero {
  display: flex;
  flex-direction: column;
  gap: var(--s-1);
}

.hero-label {
  font-size: var(--f-body);
  color: var(--c-text-3);
}

.hero-value {
  font-size: var(--f-display);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}

.hero-tag {
  margin-top: var(--s-1);
}

.hero-hint {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}

.note {
  display: block;
  margin: 0 var(--s-1);
  font-size: var(--f-tip);
  line-height: 1.7;
  color: var(--c-text-4);
}
</style>
