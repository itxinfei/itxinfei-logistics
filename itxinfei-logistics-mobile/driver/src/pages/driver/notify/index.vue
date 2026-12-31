<template>
  <view class="page notify-page">
    <!-- 类别筛选：全部 / 调度指令 / 订单节点 / 系统（与后端 type 枚举对齐） -->
    <view class="tabs" role="tablist">
      <view
        v-for="(label, idx) in tabLabels"
        :key="label"
        class="tab"
        :class="{ 'is-active': tabIndex === idx }"
        role="tab"
        :aria-selected="tabIndex === idx"
        @click="switchTab(idx)"
      >
        <text class="tab-text">{{ label }}</text>
      </view>
    </view>

    <view class="head-row">
      <text class="t-aux">站内信只保留最近记录，重要变更以弹窗为准</text>
      <u-button
        v-if="unreadCount > 0"
        size="mini"
        :plain="true"
        text="全部已读"
        :loading="readingAll"
        :disabled="readingAll"
        @click="readAll"
      />
    </view>

    <StatusBlock
      :state="pageState"
      :message="errorMsg"
      loading-text="消息加载中…"
      empty-text="还没有消息"
      @retry="reload"
    >
      <view
        v-for="item in list"
        :key="item.id"
        class="card msg-card"
        :class="{ 'is-unread': item.readFlag === 0 }"
        hover-class="msg-card-hover"
        @click="onOpen(item)"
      >
        <view class="msg-head">
          <view class="msg-tags">
            <u-tag :text="typeText(item.type)" :type="typeTagType(item.type)" size="mini" plain />
            <u-tag
              v-if="item.businessType === ROUTE_CHANGED_TYPE"
              text="已改道"
              type="warning"
              size="mini"
              plain
            />
          </view>
          <text class="msg-time t-tip">{{ item.createTime }}</text>
        </view>

        <text class="msg-title t-body">{{ item.title }}</text>
        <text v-if="item.content" class="msg-content t-aux">{{ item.content }}</text>

        <view class="msg-foot">
          <text v-if="item.readFlag === 0" class="msg-unread t-tip">未读</text>
          <text v-else-if="item.ackedFlag === 1" class="msg-acked t-tip">已确认</text>
          <view class="msg-cta">
            <u-button
              v-if="item.ackRequired === 1 && item.ackedFlag !== 1"
              size="mini"
              type="primary"
              text="确认收到"
              :loading="ackingId === String(item.id)"
              :disabled="ackingId === String(item.id)"
              @click.stop="ackItem(item)"
            />
            <u-button
              v-else-if="item.ackedFlag === 1"
              size="mini"
              :plain="true"
              text="已确认"
              disabled
            />
          </view>
        </view>
      </view>

      <view v-if="hasMore" class="more">
        <u-button :loading="loadingMore" text="加载更多" size="small" @click="loadMore" />
      </view>
      <text v-else-if="list.length > 0" class="nomore t-tip">没有更多了</text>
    </StatusBlock>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app'
import StatusBlock from '@/components/StatusBlock.vue'
import {
  notifyPage,
  notifyRead,
  notifyAck,
  notifyReadAll,
  notifyUnreadCount,
  type NotifyItem,
} from '@/common/api/notify'
import { debounce, requestSafe, RequestState } from '@/common/request/safe'

/**
 * 消息中心（司机端，M3《113》§SPEC-3.2.1）。
 *
 * 首页「新的调度指令」卡只放最新 5 条未读，完整列表、按类别筛选、已读/全部已读、
 * 调度指令回执都在本页。改道路线的「查看新路线」由首页断线补发弹窗承担，
 * 本页只保证通知不漏看、可回执。
 */
// 与后端 NotifyService 常量一致：ROUTE_RECALCULATED
const ROUTE_CHANGED_TYPE = 'ROUTE_RECALCULATED'

const tabLabels = ['全部', '调度指令', '订单节点', '系统']
const tabTypes: Array<number | undefined> = [undefined, 2, 1, 3]
const tabIndex = ref(0)

const list = ref<NotifyItem[]>([])
const page = ref(1)
const pageSize = 10
const total = ref(0)
const unreadCount = ref(0)
const loading = ref(true)
const loadingMore = ref(false)
const readingAll = ref(false)
const failed = ref(false)
const errorMsg = ref('')
const ackingId = ref('')

const hasMore = computed(() => list.value.length < total.value)
const pageState = computed(() =>
  loading.value ? 'loading' : failed.value ? 'fail' : list.value.length === 0 ? 'empty' : 'success'
)

function typeText(t?: number | null): string {
  if (t === 2) return '调度指令'
  if (t === 1) return '订单节点'
  if (t === 3) return '系统'
  return '其他'
}

function typeTagType(t?: number | null): 'primary' | 'success' | 'warning' | 'error' | 'info' {
  if (t === 2) return 'primary'
  if (t === 1) return 'success'
  if (t === 3) return 'info'
  return 'info'
}

async function loadUnread() {
  try {
    const c = await notifyUnreadCount()
    unreadCount.value = Number(c) || 0
  } catch {
    // guard-allow R1: 未读数是辅助信息，失败不影响列表主体；下次 onShow 自动重试
  }
}

async function fetchPage(targetPage: number, append: boolean) {
  if (append) loadingMore.value = true
  else loading.value = true
  failed.value = false
  errorMsg.value = ''

  const type = tabTypes[tabIndex.value]
  const res = await requestSafe(
    () => notifyPage({ pageNum: targetPage, pageSize, ...(type != null ? { type } : {}) }),
    { fallback: '消息加载失败，请检查网络后重试' }
  )

  if (res.state === RequestState.FAIL) {
    failed.value = true
    errorMsg.value = res.message
    if (!append) list.value = []
  } else {
    const data: any = res.data || {}
    const records: NotifyItem[] = Array.isArray(data.list) ? data.list : []
    total.value = Number(data.total ?? 0)
    list.value = append ? list.value.concat(records) : records
    page.value = targetPage
  }
  loading.value = false
  loadingMore.value = false
}

function reload() {
  fetchPage(1, false)
  loadUnread()
}

function loadMore() {
  if (loadingMore.value || !hasMore.value) return
  fetchPage(page.value + 1, true)
}

const switchTab = debounce((idx: number): void => {
  if (idx === tabIndex.value) return
  tabIndex.value = idx
  reload()
}, 150)

/** 点开消息：未读先标已读（回执与否不强制），让红点即时消掉 */
async function onOpen(item: NotifyItem) {
  if (item.readFlag === 0) {
    try {
      await notifyRead(item.id)
      item.readFlag = 1
      if (unreadCount.value > 0) unreadCount.value -= 1
    } catch {
      // guard-allow R1: 单条已读失败不弹窗打扰；红点留到下次 onShow 刷新时再消
    }
  }
}

async function ackItem(item: NotifyItem) {
  if (item.ackedFlag === 1 || ackingId.value) return
  ackingId.value = String(item.id)
  try {
    await notifyAck(item.id)
    item.ackedFlag = 1
    item.readFlag = 1
    uni.showToast({ title: '已确认收到', icon: 'success' })
  } catch {
    uni.showToast({ title: '确认失败，请重试', icon: 'none' })
  } finally {
    ackingId.value = ''
  }
}

async function readAll() {
  if (readingAll.value) return
  readingAll.value = true
  try {
    const n = await notifyReadAll()
    uni.showToast({ title: Number(n) > 0 ? `已读 ${n} 条` : '没有未读消息', icon: 'none' })
    await reload()
  } catch {
    uni.showToast({ title: '操作失败，请重试', icon: 'none' })
  } finally {
    readingAll.value = false
  }
}

onShow(() => {
  reload()
})

onPullDownRefresh(() => {
  reload()
  uni.stopPullDownRefresh()
})
</script>

<style lang="scss" scoped>
.tabs {
  display: flex;
  gap: var(--s-2);
  margin-bottom: var(--s-3);
}
.tab {
  padding: var(--s-2) var(--s-4);
  border-radius: var(--r-round);
  background: var(--c-fill-1);
}
.tab.is-active {
  background: var(--c-primary-light);
}
.tab.is-active .tab-text { color: var(--c-primary); }
.tab-text { font-size: var(--f-aux); color: var(--c-text-2); }

.head-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
  margin-bottom: var(--s-3);
}

.msg-card {
  margin-bottom: var(--s-3);
}
.msg-card-hover {
  transform: scale(var(--tap-scale));
}
.msg-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-2);
}
.msg-tags {
  display: flex;
  gap: var(--s-2);
}
.msg-time { flex-shrink: 0; }
.msg-title {
  display: block;
  margin-top: var(--s-2);
  color: var(--c-text-1);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.msg-content {
  display: block;
  margin-top: var(--s-1);
  line-height: var(--lh-body);
  word-break: break-all;
}
.msg-foot {
  margin-top: var(--s-3);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
}
.msg-unread { color: var(--c-warning); }
.msg-acked { color: var(--c-success); }
.msg-cta { flex-shrink: 0; }

.more { padding: var(--s-3) 0; }
.nomore {
  display: block;
  text-align: center;
  padding: var(--s-4) 0;
}
</style>
