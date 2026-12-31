<!--
  作者：心飞为你飞
  主页：https://gitee.com/itxinfei
  仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
  描述：我的发票列表页（批 2.2 客户对账门户）
-->
<template>
  <view class="page">
    <!-- tabBar 根页：不显示返回图标（uview-plus 3.8.130 无 back prop，false 会残留一个点了没反应的箭头） -->
    <u-navbar :title="'我的发票'" left-icon="" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <!-- 筛选：状态 chips；发票只查本人名下（customerId 由服务端解析），不接受前端传客户 -->
    <view class="filter-bar">
      <AppTabBar label="发票状态" :items="statusTabItems" :current="statusKey" @change="switchStatus" />
    </view>

    <!-- 列表三态统一由 StatusBlock 提供，失败带可诊断文案与重试 -->
    <StatusBlock
      :state="listState"
      :message="errorMsg"
      empty-text="暂无发票，可在对账单详情申请开票"
      @retry="reload"
    >
      <view class="invoice-list">
        <view
          v-for="item in list"
          :key="item.id"
          class="card invoice-card card-press"
          hover-class="card-hover"
          @click="goDetail(item.id)"
        >
          <view class="inv-head">
            <view class="inv-no">{{ item.invoiceNo || ('发票#' + item.id) }}</view>
            <u-tag :text="statusLabel(item.status).text" :type="statusLabel(item.status).type" :plain="false" />
          </view>
          <view class="inv-meta t-aux">
            {{ typeLabel(item.type) }}<template v-if="item.invoiceKind === 2"> · 红字</template>
          </view>
          <view class="inv-foot">
            <text class="amount">¥{{ money(item.amount) }}</text>
            <text class="time t-tip">{{ fmtTime(item.createTime) }}</text>
          </view>
        </view>
        <u-loadmore :status="loadStatus" />
      </view>
    </StatusBlock>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onShow, onPullDownRefresh, onReachBottom } from '@dcloudio/uni-app';
import { page } from '../../../common/api/invoice.js';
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

// 状态口径与后端 Invoice 常量一致：1待申请 / 2已申请 / 3已开具 / 4已邮寄 / 5已作废 / 6已红冲
// 标签色遵循 DESIGN.md §2.3：待处理=warning、进行中=primary、已完成=success、异常=error
const STATUS_TABS = [
  { key: 'all', label: '全部', status: null },
  { key: 'applied', label: '待申请', status: 1 },
  { key: 'requested', label: '已申请', status: 2 },
  { key: 'issued', label: '已开具', status: 3 },
  { key: 'red', label: '已红冲', status: 6 },
];
const statusKey = ref('all');
const statusTabItems = STATUS_TABS.map((t) => ({ key: t.key, text: t.label }));

const STATUS_META = {
  1: { text: '待申请', type: 'warning' },
  2: { text: '已申请', type: 'primary' },
  3: { text: '已开具', type: 'success' },
  4: { text: '已邮寄', type: 'success' },
  5: { text: '已作废', type: 'info' },
  6: { text: '已红冲', type: 'error' },
};
const statusLabel = (s) => STATUS_META[s] || { text: '未知', type: 'info' };

// 票种口径：1普票 2专票（Invoice.TYPE_GENERAL / TYPE_SPECIAL）
const typeLabel = (t) => (Number(t) === 2 ? '增值税专票' : '增值税普票');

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
// 申请时间是 LocalDateTime，后端输出 ISO 串，截到分钟；红冲/作废原因属长文本，不在列表出现
const fmtTime = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : '-');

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
  const result = await inFlight('invoice-list', () =>
    requestSafe(page(params), { fallback: '发票加载失败，请检查网络后重试' })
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
const goDetail = (id) => uni.navigateTo({ url: `/pages/customer/invoice/detail?id=${id}` });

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
.invoice-list {
  padding: 0;
}
.invoice-card {
  padding: var(--s-4);
}
.inv-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.inv-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.inv-head .u-tag { flex-shrink: 0; }
.inv-meta {
  margin-top: var(--s-2);
}
.inv-foot {
  margin-top: var(--s-4);
  padding-top: var(--s-3);
  border-top: 1rpx solid var(--c-border);
  display: flex;
  justify-content: space-between;
  align-items: baseline;
}
.amount {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  font-variant-numeric: tabular-nums;
}
.time {
  flex-shrink: 0;
}
</style>
