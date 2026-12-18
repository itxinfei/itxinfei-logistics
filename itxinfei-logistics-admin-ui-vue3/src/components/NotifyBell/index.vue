<template>
  <el-popover placement="bottom-end" :width="380" trigger="click" popper-class="notify-bell__popper" @show="loadList">
    <template #reference>
      <el-badge :value="badgeText" :hidden="unread === 0" class="notify-bell" :max="99">
        <el-icon :size="18"><Bell /></el-icon>
      </el-badge>
    </template>

    <div class="notify-panel">
      <div class="notify-panel__head">
        <span class="notify-panel__title">站内信</span>
        <el-button v-if="unread > 0" link type="primary" size="small" @click="handleReadAll">全部已读</el-button>
      </div>

      <div v-loading="loading" class="notify-panel__body">
        <el-empty v-if="!loading && list.length === 0" description="暂无消息" :image-size="64" />
        <ul v-else class="notify-list">
          <li v-for="item in list" :key="item.id" :class="['notify-list__item', { 'is-unread': item.readFlag === 0 }]" @click="handleItemClick(item)">
            <div class="notify-list__row">
              <span class="notify-list__type">{{ typeLabel(item.type) }}</span>
              <span class="notify-list__time">{{ formatTime(item.createTime) }}</span>
            </div>
            <div class="notify-list__title">{{ item.title }}</div>
            <div v-if="item.content" class="notify-list__content">{{ item.content }}</div>
            <el-tag v-if="item.ackRequired === 1 && item.ackedFlag === 0" size="small" type="warning" effect="plain">待确认收到</el-tag>
            <el-tag v-else-if="item.ackRequired === 1" size="small" type="success" effect="plain">已确认</el-tag>
          </li>
        </ul>
      </div>

      <div class="notify-panel__foot">
        <el-button v-if="hasMore" link type="primary" size="small" :loading="loadingMore" @click="loadMore">
          加载更多
        </el-button>
        <span v-else-if="list.length > 0" class="notify-panel__end">没有更多了</span>
      </div>
    </div>
  </el-popover>
</template>

<script setup lang="ts">
import { Bell } from "@element-plus/icons-vue";
import NotifyAPI, { type NotifyRecord, type NotifyType } from "@/api/notify";

/**
 * 顶栏站内信铃铛（《79》卡 C / MSG-01）
 *
 * - 未读数：打开页面拉一次，之后每 60 秒轮询一次（卡里明确不做 WebSocket，轮询够用）；
 *   页面不可见时不轮询，避免切到后台标签页还在打接口。
 * - 列表：点开弹层才加载，按 20 条翻页，避免每次刷新都把整箱消息拉下来。
 * - 已读：点单条即置已读；调度指令（ackRequired=1）提供"确认收到"回执，走 ack 接口而非 read，
 *   因为回执要让调度工作台看到"司机已知悉"，两个语义不能合并。
 */
const PAGE_SIZE = 20;
/** 轮询间隔（毫秒）：卡 C 规定外部化前先用常量，改这里即可 */
const POLL_INTERVAL = 60_000;

const unread = ref(0);
const loading = ref(false);
const loadingMore = ref(false);
const list = ref<NotifyRecord[]>([]);
const total = ref(0);
const pageNum = ref(1);

const badgeText = computed(() => (unread.value > 99 ? "99+" : String(unread.value)));
const hasMore = computed(() => list.value.length < total.value);

let timer: ReturnType<typeof setInterval> | null = null;

async function fetchUnread() {
  try {
    unread.value = (await NotifyAPI.unreadCount()) ?? 0;
  } catch {
    // 未读数失败不打扰用户：红点保持原值，下个轮询周期再试
  }
}

async function loadList() {
  loading.value = true;
  pageNum.value = 1;
  try {
    const res = await NotifyAPI.page({ pageNum: 1, pageSize: PAGE_SIZE });
    list.value = res?.list ?? [];
    total.value = res?.total ?? 0;
  } catch {
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

async function loadMore() {
  if (loadingMore.value || !hasMore.value) return;
  loadingMore.value = true;
  try {
    const next = pageNum.value + 1;
    const res = await NotifyAPI.page({ pageNum: next, pageSize: PAGE_SIZE });
    list.value = list.value.concat(res?.list ?? []);
    total.value = res?.total ?? total.value;
    pageNum.value = next;
  } finally {
    loadingMore.value = false;
  }
}

async function handleItemClick(item: NotifyRecord) {
  if (item.readFlag === 0) {
    await NotifyAPI.read(item.id);
    item.readFlag = 1;
    unread.value = Math.max(0, unread.value - 1);
  }
  // 需要回执的调度指令：点开即视为"确认收到"，与已读合并为一次用户动作
  if (item.ackRequired === 1 && item.ackedFlag === 0) {
    await NotifyAPI.ack(item.id);
    item.ackedFlag = 1;
  }
}

async function handleReadAll() {
  const n = await NotifyAPI.readAll();
  list.value.forEach((i) => (i.readFlag = 1));
  unread.value = 0;
  ElMessage.success(n > 0 ? `已全部标记为已读（${n} 条）` : "没有未读消息");
}

function typeLabel(type: NotifyType) {
  return type === 2 ? "调度指令" : type === 1 ? "订单动态" : "系统通知";
}

/** 后端时间可能是 ISO 或 'yyyy-MM-dd HH:mm:ss'，统一显示为 MM-dd HH:mm */
function formatTime(v?: string) {
  if (!v) return "";
  const s = String(v).replace("T", " ");
  return s.length >= 16 ? s.slice(5, 16) : s;
}

function startPolling() {
  stopPolling();
  timer = setInterval(() => {
    if (document.visibilityState === "visible") void fetchUnread();
  }, POLL_INTERVAL);
}

function stopPolling() {
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
}

onMounted(() => {
  void fetchUnread();
  startPolling();
});

onUnmounted(stopPolling);
</script>

<style lang="scss" scoped>
.notify-bell {
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.notify-panel {
  display: flex;
  flex-direction: column;
  max-height: 420px;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding-bottom: var(--el-component-size-small, 6px);
    border-bottom: 1px solid var(--el-border-color-lighter);
  }

  &__title {
    font-size: var(--el-font-size-base);
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__body {
    flex: 1;
    overflow-y: auto;
  }

  &__foot {
    display: flex;
    align-items: center;
    justify-content: center;
    min-height: 28px;
  }

  &__end {
    font-size: var(--el-font-size-extra-small);
    color: var(--el-text-color-placeholder);
  }
}

.notify-list {
  padding: 0;
  margin: 0;
  list-style: none;

  &__item {
    padding: var(--el-component-size-small, 8px) 0;
    cursor: pointer;
    border-bottom: 1px solid var(--el-border-color-lighter);

    &:last-child {
      border-bottom: none;
    }

    &.is-unread .notify-list__title {
      font-weight: 600;
    }

    &:hover .notify-list__title {
      color: var(--el-color-primary);
    }
  }

  &__row {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  &__type {
    font-size: var(--el-font-size-extra-small);
    color: var(--el-color-primary);
  }

  &__time {
    font-size: var(--el-font-size-extra-small);
    color: var(--el-text-color-placeholder);
  }

  &__title {
    margin-top: var(--space-1);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--el-font-size-small);
    color: var(--el-text-color-primary);
    white-space: nowrap;
  }

  &__content {
    display: -webkit-box;
    margin-top: var(--space-1);
    overflow: hidden;
    -webkit-line-clamp: 2;
    font-size: var(--el-font-size-extra-small);
    color: var(--el-text-color-secondary);
    -webkit-box-orient: vertical;
  }
}
</style>
