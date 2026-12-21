<template>
  <el-popover placement="bottom-end" :width="380" trigger="click" popper-class="notify-bell__popper" @show="handleShow">
    <template #reference>
      <el-badge :value="badgeText" :hidden="totalUnread === 0" class="notify-bell" :max="99">
        <el-icon :size="18"><Bell /></el-icon>
      </el-badge>
    </template>

    <div class="notify-panel">
      <!-- 一个铃铛两个页签：站内信（业务事件，含需回执的调度指令）/ 公告（系统通知公告） -->
      <div class="notify-panel__tabs">
        <button
          type="button"
          :class="['notify-panel__tab', { 'is-active': activeTab === 'notify' }]"
          @click="switchTab('notify')"
        >
          <span>站内信</span>
          <span v-if="unread > 0" class="notify-panel__count">{{ unread > 99 ? "99+" : unread }}</span>
        </button>
        <button
          type="button"
          :class="['notify-panel__tab', { 'is-active': activeTab === 'notice' }]"
          @click="switchTab('notice')"
        >
          <span>公告</span>
          <span v-if="noticeUnread > 0" class="notify-panel__count">{{ noticeUnread > 99 ? "99+" : noticeUnread }}</span>
        </button>
      </div>

      <div v-loading="loading" class="notify-panel__body">
        <!-- 站内信 -->
        <template v-if="activeTab === 'notify'">
          <el-empty v-if="!loading && list.length === 0" description="暂无站内信" :image-size="64" />
          <ul v-else class="notify-list">
            <li
              v-for="item in list"
              :key="item.id"
              :class="['notify-list__item', { 'is-unread': item.readFlag === 0 }]"
              @click="handleItemClick(item)"
            >
              <div class="notify-list__row">
                <span class="notify-list__type">{{ typeLabel(item.type) }}</span>
                <span class="notify-list__time">{{ formatTime(item.createTime) }}</span>
              </div>
              <div class="notify-list__title">{{ item.title }}</div>
              <div v-if="item.content" class="notify-list__content">{{ item.content }}</div>
              <el-tag v-if="item.ackRequired === 1 && item.ackedFlag === 0" size="small" type="warning" effect="plain">
                待确认收到
              </el-tag>
              <el-tag v-else-if="item.ackRequired === 1" size="small" type="success" effect="plain">已确认</el-tag>
            </li>
          </ul>
        </template>

        <!-- 公告（我的未读公告） -->
        <template v-else>
          <el-empty v-if="noticeList.length === 0" :description="noticeEmptyText" :image-size="64" />
          <ul v-else class="notify-list">
            <li v-for="item in noticeList" :key="item.id" class="notify-list__item is-unread" @click="readNotice(item.id)">
              <div class="notify-list__row">
                <span class="notify-list__type">公告</span>
                <span class="notify-list__time">{{ formatTime(item.publishTime) }}</span>
              </div>
              <div class="notify-list__title">{{ item.title }}</div>
            </li>
          </ul>
        </template>
      </div>

      <div class="notify-panel__foot">
        <template v-if="activeTab === 'notify'">
          <el-button v-if="hasMore" link type="primary" size="small" :loading="loadingMore" @click="loadMore">
            加载更多
          </el-button>
          <span v-else-if="list.length > 0" class="notify-panel__end">没有更多了</span>
        </template>
        <el-button v-else link type="primary" size="small" @click="goMore">查看全部公告</el-button>

        <el-button v-if="currentUnread > 0" link type="primary" size="small" @click="readAllCurrent">全部已读</el-button>
      </div>
    </div>
  </el-popover>

  <NoticeDetailDialog v-model="dialogVisible" :detail="detail" />
</template>

<script setup lang="ts">
import { Bell } from "@element-plus/icons-vue";
import NotifyAPI, { type NotifyRecord, type NotifyType } from "@/api/notify";
import { useNotice } from "./useNotice";

/**
 * 顶栏消息铃铛（站内信 + 公告合并为一个入口）
 *
 * - 站内信：`/api/auth/notify/*`，业务节点通知（《79》卡 C / MSG-01）。
 *   未读数打开页面拉一次、之后 60s 轮询（页面不可见不轮询）；列表点开弹层才加载，按 20 条翻页。
 *   调度指令（ackRequired=1）点开走过 ack 回执，让调度工作台看到"已知悉"，不与已读合并语义。
 * - 公告：`/api/v1/notices/*`（useNotice），未读优先，点开看详情，"查看全部公告"跳我的通知页；SSE 实时推送。
 * - 角标数字 = 两类未读之和，避免顶栏出现两个铃铛两份红点。
 */
const PAGE_SIZE = 20;
/** 轮询间隔（毫秒）：改这里即可，外部化在 settings 里统一做 */
const POLL_INTERVAL = 60_000;

type TabKey = "notify" | "notice";

const activeTab = ref<TabKey>("notify");
const unread = ref(0);
const loading = ref(false);
const loadingMore = ref(false);
const list = ref<NotifyRecord[]>([]);
const total = ref(0);
const pageNum = ref(1);

const {
  list: noticeList,
  unreadTotal: noticeUnread,
  activeStatus: noticeStatus,
  emptyText: noticeEmptyText,
  detail,
  dialogVisible,
  switchStatus: switchNoticeStatus,
  refresh: refreshNotice,
  read: readNotice,
  readAll: readAllNotice,
  goMore,
} = useNotice();

/** 未读数一律收敛成非负整数：接口异常时返回对象/字符串会让徽标渲染成 “[object Object]” */
function toCount(value: unknown): number {
  const n = Number(value);
  return Number.isFinite(n) ? Math.max(0, Math.floor(n)) : 0;
}

const totalUnread = computed(() => toCount(unread.value) + toCount(noticeUnread.value));
const currentUnread = computed(() => (activeTab.value === "notify" ? unread.value : noticeUnread.value));
const badgeText = computed(() => (totalUnread.value > 99 ? "99+" : String(totalUnread.value)));
const hasMore = computed(() => list.value.length < total.value);

let timer: ReturnType<typeof setInterval> | null = null;

async function fetchUnread() {
  try {
    unread.value = toCount(await NotifyAPI.unreadCount());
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

/** 打开弹层：站内信列表按需加载，公告页签保证停在与"未读"口径一致的列表上 */
async function handleShow() {
  void fetchUnread();
  if (activeTab.value === "notify") {
    await loadList();
  } else {
    await refreshNotice();
  }
}

async function switchTab(tab: TabKey) {
  if (activeTab.value === tab) return;
  activeTab.value = tab;
  if (tab === "notify") {
    await loadList();
  } else {
    if (noticeStatus.value !== 0) await switchNoticeStatus(0);
    await refreshNotice();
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

function readAllCurrent() {
  if (activeTab.value === "notify") {
    void handleReadAll();
  } else {
    void readAllNotice();
  }
}

function typeLabel(type: NotifyType) {
  return type === 2 ? "调度指令" : type === 1 ? "订单动态" : "系统通知";
}

/** 后端时间可能是 ISO 或 'yyyy-MM-dd HH:mm:ss'，统一显示为 MM-dd HH:mm */
function formatTime(v?: string | Date) {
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

  &__tabs {
    display: flex;
    flex-shrink: 0;
    gap: var(--space-1);
    padding: var(--space-1);
    margin-bottom: var(--space-2);
    background: var(--el-fill-color-light);
    border-radius: var(--radius-sm);
  }

  &__tab {
    display: inline-flex;
    flex: 1;
    gap: var(--space-2);
    align-items: center;
    justify-content: center;
    height: 28px;
    padding: 0 var(--space-3);
    font-size: var(--el-font-size-small);
    color: var(--el-text-color-secondary);
    cursor: pointer;
    background: transparent;
    border: 0;
    border-radius: var(--radius-sm);

    &.is-active {
      font-weight: 600;
      color: var(--el-color-primary);
      background: var(--el-bg-color-overlay);
      box-shadow: var(--card-shadow);
    }
  }

  &__count {
    min-width: 18px;
    height: 16px;
    padding: 0 var(--space-1);
    font-size: var(--el-font-size-extra-small);
    line-height: 16px;
    color: var(--el-color-white);
    text-align: center;
    background: var(--el-color-danger);
    border-radius: var(--radius-round);
  }

  &__body {
    flex: 1;
    min-height: 0;
    overflow-y: auto;
  }

  &__foot {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: space-between;
    min-height: 28px;
    border-top: 1px solid var(--el-border-color-lighter);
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
