<template>
  <!-- 离线中心（《110》§2.4）：队列明细 + 手动同步 + 转人工上报；演示接入页 -->
  <view class="oc-page">
    <WeaknetBanner
      :weaknet="weaknet"
      :pending-count="staffPending"
      :over-capacity="overCapacity"
      :syncing="syncing"
    />

    <ErrorBar :message="errorMsg" />

    <view class="oc-stat card">
      <view class="oc-stat-item">
        <text class="oc-num">{{ staffPending }}</text>
        <text class="oc-label">待同步</text>
      </view>
      <view class="oc-divider"></view>
      <view class="oc-stat-item">
        <text class="oc-num">{{ doneCount }}</text>
        <text class="oc-label">已同步</text>
      </view>
      <view class="oc-divider"></view>
      <view class="oc-stat-item">
        <text class="oc-num oc-num--warn">{{ manualItems.length }}</text>
        <text class="oc-label">需上报</text>
      </view>
    </view>

    <u-button type="primary" text="立即同步" :loading="syncing" @click="onSync" />

    <view v-if="manualItems.length > 0" class="oc-report">
      <text class="oc-report-text">{{ manualItems.length }} 条多次同步失败，数据仍保留在本机</text>
      <u-button plain size="mini" text="登记上报" @click="reportManual" />
    </view>

    <view class="oc-list">
      <view v-for="item in list" :key="item.id" class="oc-item card">
        <view class="oc-item-main">
          <text class="oc-op">{{ opTypeLabel(item.opType) }}</text>
          <text class="oc-no">{{ item.orderNo || item.bizId }}</text>
        </view>
        <view class="oc-item-side">
          <text class="oc-status" :class="statusClass(item)">{{ statusText(item) }}</text>
          <text class="oc-time">{{ formatTime(item.createdAt) }}</text>
        </view>
      </view>
      <view v-if="!list.length" class="oc-empty">
        <text class="oc-empty-text">暂无离线记录</text>
      </view>
    </view>

    <SyncRetryModal
      :visible="modalVisible"
      :count="manualItems.length"
      @close="modalVisible = false"
      @manual-report="reportManual"
    />
  </view>
</template>

<script setup lang="ts">
// 离线中心：只读展示 + 触发同步；队列语义见 shared/queue/staffOfflineQueue.ts
import { computed, ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import WeaknetBanner from '@shared/ui/WeaknetBanner.vue'
import SyncRetryModal from '@shared/ui/SyncRetryModal.vue'
import { useStaffOffline } from '@/common/composables/useStaffOffline'
import {
  getQueue,
  opTypeLabel,
  MAX_AUTO_RETRIES,
  type StaffOfflineItem,
} from '@shared/queue/staffOfflineQueue'

const {
  weaknet,
  pendingCount: staffPending,
  overCapacity,
  syncing,
  modalVisible,
  manualItems,
  refresh: refreshStaff,
  syncNow: syncStaff,
  reportManual,
  startNetworkWatch,
} = useStaffOffline()

const list = ref<StaffOfflineItem[]>([])
const errorMsg = ref('')

const doneCount = computed(() => list.value.filter((i) => i.synced === 1).length)

function reload(): void {
  list.value = getQueue()
    .slice()
    .sort((a, b) => b.createdAt - a.createdAt)
  refreshStaff()
}

async function onSync(): Promise<void> {
  try {
    await syncStaff()
  } catch (e) {
    errorMsg.value = '同步未完成，请稍后重试'
  } finally {
    reload()
  }
}

function statusText(item: StaffOfflineItem): string {
  if (item.synced === 1) return '已同步'
  if (item.synced === 2 && item.retryCount > MAX_AUTO_RETRIES) return '需人工上报'
  if (item.synced === 2) return `失败·第 ${item.retryCount + 1} 次重试`
  return '待同步'
}

function statusClass(item: StaffOfflineItem): string {
  if (item.synced === 1) return 'oc-status--ok'
  if (item.synced === 2 && item.retryCount > MAX_AUTO_RETRIES) return 'oc-status--err'
  if (item.synced === 2) return 'oc-status--warn'
  return 'oc-status--info'
}

function formatTime(ts: number): string {
  const d = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getMonth() + 1}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

onShow(() => {
  startNetworkWatch()
  reload()
})
</script>

<style lang="scss" scoped>
/* 卡片口径：白底 + 1rpx 描边，不叠阴影（DESIGN.md §5） */
.card {
  background-color: var(--c-surface);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-md);
}
.oc-page {
  display: flex;
  flex-direction: column;
  gap: var(--s-4);
  padding: calc(var(--s-8) + env(safe-area-inset-top)) var(--s-4) var(--s-8);
}
.oc-stat {
  display: flex;
  align-items: center;
  padding: var(--s-4);
}
.oc-stat-item {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--s-1);
}
.oc-divider {
  width: 1rpx;
  height: var(--sz-72);
  background: var(--c-border);
}
.oc-num {
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
  font-variant-numeric: tabular-nums;
}
.oc-num--warn { color: var(--c-warning); }
.oc-label {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.oc-report {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
  padding: var(--s-3) var(--s-4);
  background-color: var(--c-error-light);
  border-radius: var(--r-sm);
}
.oc-report-text {
  font-size: var(--f-tip);
  color: var(--c-error);
  line-height: var(--lh-body);
}
.oc-list {
  display: flex;
  flex-direction: column;
  gap: var(--s-3);
}
.oc-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
  padding: var(--s-4);
}
.oc-item-main {
  display: flex;
  flex-direction: column;
  gap: var(--s-1);
  min-width: 0;
  flex: 1;
}
.oc-op {
  font-size: var(--f-body);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.oc-no {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.oc-item-side {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: var(--s-1);
  flex-shrink: 0;
}
.oc-status { font-size: var(--f-tip); }
.oc-status--ok { color: var(--c-success); }
.oc-status--warn { color: var(--c-warning); }
.oc-status--err { color: var(--c-error); }
.oc-status--info { color: var(--c-info); }
.oc-time {
  font-size: var(--f-tip);
  color: var(--c-text-4);
  font-variant-numeric: tabular-nums;
}
.oc-empty {
  padding: var(--s-10) 0;
  text-align: center;
}
.oc-empty-text { font-size: var(--f-aux); color: var(--c-text-3); }
</style>
