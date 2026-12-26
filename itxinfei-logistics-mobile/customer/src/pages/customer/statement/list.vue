<!--
  作者：心飞为你飞
  主页：https://gitee.com/itxinfei
  仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
  描述：对账单列表页（FEAT-014）
-->
<template>
  <view class="page">
    <!-- tabBar 根页：不显示返回图标（uview-plus 3.8.130 无 back prop，false 会残留一个点了没反应的箭头） -->
    <u-navbar :title="'我的账单'" left-icon="" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <!-- 筛选：状态 chips；账单只归集本人名下（customerId 由服务端解析），不接受前端传客户 -->
    <view class="filter-bar">
      <AppTabBar label="账单状态" :items="statusTabItems" :current="statusKey" @change="switchStatus" />
    </view>

    <!-- 列表三态统一由 StatusBlock 提供，失败带可诊断文案与重试 -->
    <StatusBlock
      :state="listState"
      :message="errorMsg"
      empty-text="暂无对账单，账期结束后由财务出账"
      @retry="reload"
    >
      <view class="bill-list">
        <view
          v-for="item in list"
          :key="item.id"
          class="card bill-card card-press"
          hover-class="card-hover"
          @click="goDetail(item.id)"
        >
          <view class="bill-head">
            <view class="bill-no">{{ item.billNo || ('账单#' + item.id) }}</view>
            <u-tag :text="statusLabel(item.status).text" :type="statusLabel(item.status).type" :plain="false" />
          </view>
          <view class="bill-period t-aux">账期 {{ fmtDate(item.periodStart) }} ~ {{ fmtDate(item.periodEnd) }}</view>
          <view class="bill-foot">
            <view class="foot-left">
              <text class="amount">¥{{ money(item.totalAmount) }}</text>
              <text class="count">{{ item.orderCount ?? '-' }} 笔</text>
            </view>
            <text class="due t-tip">到期 {{ fmtDate(item.dueDate) }}</text>
          </view>
        </view>
        <u-loadmore :status="loadStatus" />
      </view>
    </StatusBlock>

    <!-- 底部导航由 pages.json 原生 tabBar 提供，不再叠加页内 u-tabbar -->
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app';
import { page } from '../../../common/api/statement.js';
import { useUserStore } from '../../../stores/user.js';
import { createInFlight, debounce, requestSafe, RequestState, pageParams, pagePayload } from '../../../common/request/safe.js';
import StatusBlock from '../../../components/StatusBlock.vue';
import AppTabBar from '../../../components/AppTabBar.vue';
import { safeReLaunch } from '../../../common/nav.js';

const userStore = useUserStore();
const list = ref([]);
const loading = ref(false);
const error = ref(false);
const errorMsg = ref('');
const pageNum = ref(1);
const pageSize = 10;
const total = ref(0);
const loadStatus = ref('loadmore');
const inFlight = createInFlight(); // onShow 与下拉刷新并发时复用同一个 Promise

// 状态口径与后端 FreightBill 常量一致：0待确认 / 1已确认 / 2已核销 / 4争议中（3已作废不出现在客户端）
// 标签色遵循 DESIGN.md §2.3：待处理=warning、进行中=primary、已完成=success、异常=error
const STATUS_TABS = [
  { key: 'all', label: '全部', status: null },
  { key: 'pending', label: '待确认', status: 0 },
  { key: 'confirmed', label: '已确认', status: 1 },
  { key: 'disputed', label: '争议中', status: 4 },
  { key: 'written_off', label: '已核销', status: 2 },
];
const statusKey = ref('all');
const statusTabItems = STATUS_TABS.map((t) => ({ key: t.key, text: t.label }));

const STATUS_META = {
  0: { text: '待确认', type: 'warning' },
  1: { text: '已确认', type: 'primary' },
  2: { text: '已核销', type: 'success' },
  4: { text: '争议中', type: 'error' },
};
const statusLabel = (s) => STATUS_META[s] || { text: '未知', type: 'info' };

const listState = computed(() =>
  loading.value && list.value.length === 0 ? 'loading'
    : error.value ? 'fail'
      : list.value.length === 0 ? 'empty' : 'success'
);

// 金额展示：后端 BigDecimal 序列化为数字或字符串，统一两位小数；缺失显示 '-' 而不是 0.00
const money = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n.toFixed(2) : '-';
};
// 账期/到期是 LocalDate，后端输出 ISO 串（2026-12-01），直接截前 10 位，避免时区换算漂移
const fmtDate = (v) => (v ? String(v).slice(0, 10) : '-');

// 状态切换加 200ms 防抖：连点 tab 只发最后一次，配合 in-flight 去重避免旧响应覆盖新筛选
const switchStatus = debounce((key) => {
  if (statusKey.value === key) return;
  statusKey.value = key;
  reload();
}, 200);

const loadList = async (reset = false) => {
  if (reset) {
    pageNum.value = 1;
    list.value = [];
  }
  loading.value = true;
  error.value = false;
  errorMsg.value = '';
  const cur = STATUS_TABS.find((t) => t.key === statusKey.value);
  const params = {
    ...pageParams(pageNum.value, pageSize, 'lower'),
    status: cur ? cur.status : null,
  };
  // 三值返回 + in-flight 去重：失败不再被吞成空数组，也不重复发请求
  const result = await inFlight('statement-list', () =>
    requestSafe(page(params), { fallback: '账单加载失败，请检查网络后重试' })
  );
  if (result.state === RequestState.FAIL) {
    loadStatus.value = 'loadmore';
    if (list.value.length === 0) {
      error.value = true;
      errorMsg.value = result.message;
    } else {
      // 续页失败：回滚页码并提示，避免静默丢一页
      pageNum.value -= 1;
      uni.showToast({ title: '加载更多失败，请重试', icon: 'none' });
    }
  } else {
    const { items, counts } = pagePayload(result.data);
    total.value = counts;
    list.value = reset ? items : list.value.concat(items);
    loadStatus.value = list.value.length >= total.value ? 'nomore' : 'loadmore';
  }
  loading.value = false;
};

const reload = () => {
  loadStatus.value = 'loadmore';
  loadList(true);
};
const goDetail = (id) => uni.navigateTo({ url: `/pages/customer/statement/detail?id=${id}` });

onPullDownRefresh(async () => {
  await loadList(true);
  uni.stopPullDownRefresh();
});

onReachBottom(() => {
  if (loadStatus.value === 'nomore' || loading.value) return;
  pageNum.value += 1;
  loadList(false);
});

onShow(() => {
  if (!userStore.isLogin) {
    // reLaunch 与并发导航竞态时会被取消并 reject，由 safeReLaunch 静默处理
    safeReLaunch('/pages/customer/login/index');
    return;
  }
  loadList(true);
});
</script>

<style lang="scss" scoped>
.filter-bar {
  padding: var(--s-4) 0 0;
}
.card-hover {
  background-color: var(--c-primary-light);
}
.bill-list {
  padding: 0;
}
.bill-card {
  padding: var(--s-4);
}
.bill-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.bill-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.bill-head .u-tag { flex-shrink: 0; }
.bill-period {
  margin-top: var(--s-3);
}
.bill-foot {
  margin-top: var(--s-4);
  padding-top: var(--s-4);
  border-top: 1rpx solid var(--c-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.foot-left {
  min-width: 0;
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.amount {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-right: var(--s-3);
  font-variant-numeric: tabular-nums;
}
.count { margin-right: var(--s-3); }
.due {
  flex-shrink: 0;
}
</style>
