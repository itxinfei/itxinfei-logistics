<template>
  <view class="page terminal-route-page">
    <!-- 概览：说明这页是什么，避免与「路由轨迹」页混淆 -->
    <view class="card head-card">
      <text class="t-title">今日末端路线</text>
      <text class="t-aux head-sub">共 {{ points.length }} 站，按建议顺序执行</text>
      <text class="t-tip head-note">偏离计划路线时会自动重排；未排线的任务排在最后</text>
    </view>

    <StatusBlock
      :state="listState"
      :message="errorMsg || '末端路线暂不可用，请稍后重试'"
      empty-text="今日暂无待办停靠点"
      loading-text="正在获取今日路线…"
      @retry="load"
    >
      <view
        v-for="(p, i) in points"
        :key="p.taskId != null ? p.taskId : 'row-' + i"
        class="card stop-card"
        hover-class="card-press"
        @click="goDetail(p)"
      >
        <!-- 顺序号：seq 为 null 表示未排线，明确标注而不是留空 -->
        <view class="stop-seq">
          <text class="seq-no">{{ seqText(p.seq) }}</text>
          <text v-if="p.seq == null" class="t-tip seq-unplanned">未排线</text>
        </view>
        <view class="stop-main">
          <view class="stop-top">
            <u-tag :text="typeView(p.taskType).text" plain size="mini" />
            <text class="stop-org">{{ p.orgName || '未维护网点' }}</text>
          </view>
          <text class="t-tip stop-order">订单号 {{ p.orderId || '—' }}</text>
        </view>
        <u-tag
          :text="statusView(p.status).text"
          :type="statusView(p.status).type"
          size="mini"
        />
      </view>
    </StatusBlock>
  </view>
</template>

<script setup lang="ts">
// 今日末端路线（《109》§4.3 / M3 缺口 6）：展示智能重排后的执行顺序。
// 只读展示，不做手动重算——重算入口在管理端（dispatch:ops:rerun）。
import { ref, computed } from 'vue'
import StatusBlock from '@/components/StatusBlock.vue'
import { terminalRouteToday, type TerminalRoutePoint } from '@/common/api/courier'
import { taskStatusView, taskTypeView } from '@/common/constants'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'

const points = ref<TerminalRoutePoint[]>([])
const loading = ref(false)
// 失败文案：请求层已统一 toast，这里保留具体原因供失败态展示（不静默吞错）
const errorMsg = ref('')

const listState = computed(() => {
  if (loading.value && points.value.length === 0) return 'loading'
  if (errorMsg.value) return 'fail'
  if (points.value.length === 0) return 'empty'
  return 'success'
})

function seqText(seq?: number | null) {
  return seq == null ? '—' : String(seq)
}

function statusView(s?: number) {
  return taskStatusView(s)
}
function typeView(t?: number) {
  return taskTypeView(t)
}

async function load() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await terminalRouteToday()
    // 演示模式未命中时 request 层返回 {}，兜底成空数组，避免页面崩
    points.value = Array.isArray(res) ? res : []
  } catch (e) {
    errorMsg.value = '末端路线暂不可用，请稍后重试'
  } finally {
    loading.value = false
  }
}

// 点站点进任务详情，与取派列表同一落点
function goDetail(p: TerminalRoutePoint) {
  if (p.taskId == null) return
  uni.navigateTo({ url: '/pages/courier/task/detail?id=' + p.taskId })
}

onShow(load)
onPullDownRefresh(() => {
  load().finally(() => uni.stopPullDownRefresh())
})
</script>

<style lang="scss" scoped>
.head-card { padding: var(--s-4); }
.head-sub { display: block; margin-top: var(--s-2); }
.head-note { display: block; margin-top: var(--s-3); }

.stop-card {
  display: flex;
  align-items: center;
  gap: var(--s-3);
}

/* 顺序号：最小宽度固定保证序号对齐；「未排线」三字横排时自然撑开，不折成竖排 */
.stop-seq {
  flex: 0 0 auto;
  min-width: var(--sz-56);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.seq-no {
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
  color: var(--c-primary);
  font-variant-numeric: tabular-nums;
}
.seq-unplanned {
  margin-top: var(--s-1);
  white-space: nowrap;
}

/* 中间信息区可收缩，网点名超长时省略号截断，不撑破卡片 */
.stop-main {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--s-2);
}
.stop-top {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  min-width: 0;
}
.stop-org {
  flex: 1 1 0;
  min-width: 0;
  font-size: var(--f-body);
  color: var(--c-text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.stop-order {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
