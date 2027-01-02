<template>
  <view class="page">
    <u-navbar title="我的到件" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <!-- 取件口径：《108》§3.2.1 双因子（取件码 + 收件人手机号后 4 位），缺一不可 -->
    <view class="pickup-tip">
      <u-icon name="info-circle" color="var(--c-primary)" size="16" />
      <text class="tip-text">到自提点取件需同时提供「取件码」与「收件人手机号后 4 位」，两者都对才能核销。</text>
    </view>

    <view class="filter-bar">
      <AppTabBar label="到件状态" :items="statusTabItems" :current="statusKey" @change="switchStatus" />
    </view>

    <StatusBlock
      :state="listState"
      :message="errorMsg"
      empty-text="暂无到站包裹，包裹到达自提点后会在这里出现"
      @retry="reload"
    >
      <view class="arrival-list">
        <view
          v-for="item in list"
          :key="item.orderId"
          class="card arrival-card card-press"
          hover-class="card-hover"
          @click="goDetail(item.orderId)"
        >
          <view class="arrival-head">
            <view class="arrival-no">单号 {{ item.orderNo || item.tranOrderId || '-' }}</view>
            <u-tag :text="tagOf(item).label" :type="tagOf(item).type" :plain="false" />
          </view>

          <view class="arrival-info">
            <view class="info-row">
              <text class="info-label">收件人</text>
              <text class="info-value">{{ maskName(item.receiverName) }} {{ maskPhone(item.receiverPhone) }}</text>
            </view>
            <view class="info-row">
              <text class="info-label">到件时间</text>
              <text class="info-value">{{ fmtTime(item.pickupArriveTime) }}</text>
            </view>
            <view v-if="exceptionText(item)" class="info-row">
              <text class="info-label">网点异常</text>
              <text class="info-value is-warn">{{ exceptionText(item) }}</text>
            </view>
          </view>

          <!-- 待取件突出取件码；已取件改显核销时间，不重复暴露已失效的码 -->
          <view class="arrival-foot">
            <view v-if="!item.pickupVerifyTime && item.pickupCode" class="code-box">
              <text class="code-label">取件码</text>
              <text class="code-value">{{ item.pickupCode }}</text>
            </view>
            <text v-else-if="item.pickupVerifyTime" class="foot-time">已于 {{ fmtTime(item.pickupVerifyTime) }} 取件</text>
            <text v-else class="foot-time">等待网点入库</text>
            <text class="foot-link">查看运单 ›</text>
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
import { arrivals } from '../../../common/api/outlet.js';
import { fmtTime } from '../../../common/utils/order.js';
import { maskName, maskPhone } from '../../../common/utils/mask.js';
import { useUserStore } from '../../../stores/user.js';
import { createInFlight, requestSafe, RequestState, pageParams, pagePayload, debounce } from '../../../common/request/safe.js';
import StatusBlock from '../../../components/StatusBlock.vue';
import AppTabBar from '../../../components/AppTabBar.vue';
import { safeReLaunch } from '../../../common/nav.js';

/** 网点异常码（oms_order.outlet_exception）：0=无 1=拒收 2=退回 3=改址 4=破损 */
const EXCEPTION_TEXT = { 1: '拒收', 2: '退回', 3: '改址', 4: '破损' };

const userStore = useUserStore();
const list = ref([]);
const loading = ref(false);
const error = ref(false);
const errorMsg = ref('');
const pageNum = ref(1);
const pageSize = 20;
const total = ref(0);
const loadStatus = ref('loadmore');
const inFlight = createInFlight();

const listState = computed(() =>
  loading.value && list.value.length === 0 ? 'loading'
    : error.value ? 'fail'
      : list.value.length === 0 ? 'empty' : 'success'
);

/**
 * 到件状态档：待取件 = 订单仍在 8/9（自提点入库不推进订单状态，见 oms markPickupArrive），
 * 已取件 = 核销后推进到 10。statusList 是后端口径，前端不硬编码数字到模板。
 */
const statusTabs = [
  { key: 'all', text: '全部', statusList: '' },
  { key: 'waiting', text: '待取件', statusList: '8,9' },
  { key: 'done', text: '已取件', statusList: '10' },
];
const statusKey = ref('all');
const statusTabItems = computed(() => statusTabs.map((t) => ({ key: t.key, text: t.text })));

// 切换档位会立即触发 reload，防抖避免连点重复请求（R10）
const switchStatus = debounce((key) => {
  if (statusKey.value === key) return;
  statusKey.value = key;
  reload();
}, 300);

/** 状态标签：颜色跟随 §2.1 状态—颜色固定映射（待处理=warning / 已完成=success） */
const tagOf = (item) => (item.pickupVerifyTime || item.status === 10)
  ? { label: '已取件', type: 'success' }
  : { label: '待取件', type: 'warning' };

const exceptionText = (item) => EXCEPTION_TEXT[item.outletException] || '';

const loadList = async (reset = false) => {
  if (reset) {
    pageNum.value = 1;
    list.value = [];
  }
  loading.value = true;
  error.value = false;
  errorMsg.value = '';
  const tab = statusTabs.find((t) => t.key === statusKey.value);
  const params = { ...pageParams(pageNum.value, pageSize, 'lower') };
  if (tab && tab.statusList) params.statusList = tab.statusList;
  const result = await inFlight('outlet-arrivals', () =>
    requestSafe(arrivals(params), { fallback: '到件列表加载失败，请检查网络后重试' })
  );
  if (result.state === RequestState.FAIL) {
    loadStatus.value = 'loadmore';
    if (list.value.length === 0) {
      error.value = true;
      errorMsg.value = result.message;
    } else {
      // 续页失败回滚页码并提示，避免静默丢一页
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

const goDetail = (orderId) => uni.navigateTo({ url: `/pages/customer/mailing/detail?id=${orderId}` });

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
    safeReLaunch('/pages/customer/login/index');
    return;
  }
  loadList(true);
});
</script>

<style lang="scss" scoped>
.pickup-tip {
  display: flex;
  align-items: flex-start;
  margin-bottom: var(--s-4);
  padding: var(--s-3) var(--s-4);
  border-radius: var(--r-md);
  background: var(--c-primary-light);
}
.tip-text {
  flex: 1;
  margin-left: var(--s-2);
  font-size: var(--f-tip);
  color: var(--c-text-2);
  line-height: var(--lh-body);
}
.filter-bar { padding-bottom: var(--s-2); }
.card-hover { background-color: var(--c-primary-light); }
.arrival-list { padding: 0; }
.arrival-card { padding: var(--s-4); }
.arrival-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.arrival-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.arrival-head .u-tag { flex-shrink: 0; }
.arrival-info { margin-top: var(--s-4); }
.info-row {
  display: flex;
  align-items: flex-start;
  margin-bottom: var(--s-2);
}
.info-row:last-child { margin-bottom: 0; }
.info-label {
  flex-shrink: 0;
  width: var(--sz-120);
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.info-value {
  flex: 1;
  min-width: 0;
  font-size: var(--f-aux);
  color: var(--c-text-2);
  line-height: var(--lh-body);
}
.info-value.is-warn { color: var(--c-warning); }
.arrival-foot {
  margin-top: var(--s-4);
  padding-top: var(--s-4);
  border-top: 1rpx solid var(--c-border);
  display: flex;
  justify-content: space-between;
  align-items: center;
}
/* 取件码是到件页唯一操作凭据，等宽数字 + 品牌红底白字，与其他卡片金额位同层级 */
.code-box {
  display: flex;
  align-items: baseline;
}
.code-label {
  margin-right: var(--s-2);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.code-value {
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
  color: var(--c-primary);
  font-variant-numeric: tabular-nums;
  letter-spacing: 1rpx;
}
.foot-time {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.foot-link {
  flex-shrink: 0;
  margin-left: var(--s-3);
  font-size: var(--f-tip);
  color: var(--c-primary);
}
</style>
