<template>
  <view class="page home-page">
    <ErrorBar :message="errorMsg" />
    <!-- 中性标题区：品牌 + 问候；不再用整屏红渐变承载白字（对比度 3.07:1） -->
    <view class="home-head">
      <text class="head-brand t-aux">心飞物流</text>
      <text class="t-title head-greeting">{{ greeting }}</text>
      <text class="t-aux head-sub">寄件、查件，从这里开始</text>
    </view>

    <!-- 整页唯一视觉主操作：品牌红只占这一小块 -->
    <view class="card primary-cta card-press">
      <u-button
        type="primary"
        text="我要寄件"
        shape="circle"
        :customStyle="ctaStyle"
        @click="goMailing"
      />
      <text class="t-tip cta-hint">在线下单 · 运费即时试算</text>
    </view>

    <!-- 查单输入：关键词通过一次性本地存储带到运单列表（switchTab 不支持 query） -->
    <view class="card search-card">
      <text class="t-sub search-label">查询运单</text>
      <view class="search-row">
        <u-input v-model="waybillNo" placeholder="输入运单号" border="surround" clearable />
        <u-button type="primary" plain text="查询" @click="goSearch" />
      </view>
    </view>

    <!-- 进行中订单：整卡可点进运单列表；加载/成功/失败三态，失败重试按钮阻止冒泡 -->
    <view
      class="card count-card"
      hover-class="count-card-hover"
      :hover-stay-time="80"
      role="button"
      aria-label="查看进行中的订单"
      @click="goMailingList"
    >
      <view class="count-main">
        <text class="t-aux">进行中的订单</text>
        <text class="t-display count-num">{{ countText }}</text>
      </view>
      <view class="count-side">
        <template v-if="countFailed">
          <text class="t-tip is-error">{{ countState }}</text>
          <u-button type="primary" plain size="mini" text="重试" @click.stop="loadCount" />
        </template>
        <text v-else-if="countLoading" class="t-tip">{{ countState }}</text>
        <view v-else class="count-link">
          <text class="count-link-text">查看全部</text>
          <u-icon name="arrow-right" size="13" color="var(--c-primary)"></u-icon>
        </view>
      </view>
    </view>

    <!-- 离线队列（DRV-04）：有积压才出现；补传失败保留记录，不静默丢弃 -->
    <view v-if="queueCount > 0" class="offline-bar">
      <text class="t-tip">{{ queueCount }} 条操作待补传（断网时已存本地）</text>
      <u-button type="primary" plain size="mini" text="立即补传" :loading="flushing" @click="manualFlush" />
    </view>

    <!-- 次要入口：图标宫格卡，不做下划线文字链 -->
    <view class="quick-grid">
      <view
        v-for="q in quickLinks"
        :key="q.text"
        class="quick-item"
        hover-class="quick-item-hover"
        @click="q.click"
      >
        <view class="quick-icon">
          <u-icon :name="q.icon" color="var(--c-primary)" size="24" />
        </view>
        <text class="t-sub quick-text">{{ q.text }}</text>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import ErrorBar from '@shared/ui/ErrorBar.vue';
import { onShow } from '@dcloudio/uni-app';
import { count } from '../../../common/api/mailing.js';
import { getOfflineQueue } from '../../../common/utils/offline';
import { flushQueue } from '../../../common/utils/flushQueue';
import { useUserStore } from '../../../stores/user.js';
import { safeReLaunch } from '../../../common/nav.js';

const userStore = useUserStore();
const waybillNo = ref('');
const countNum = ref(0);
const countLoading = ref(true);
const countFailed = ref(false);
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('');

// 主按钮高度用令牌，不写死 rpx；--s-13 = 96rpx，满足单手触控热区下限
const ctaStyle = { height: 'var(--s-13)', fontSize: 'var(--f-sub)' };

const greeting = computed(() => {
  const h = new Date().getHours();
  const part = h < 6 ? '凌晨好' : h < 9 ? '早上好' : h < 12 ? '上午好' : h < 14 ? '中午好' : h < 18 ? '下午好' : h < 22 ? '晚上好' : '夜深了';
  const info = userStore.userInfo;
  const name = info && (info.name || info.nickname);
  return name ? `${part}，${name}` : part;
});

const countText = computed(() =>
  countLoading.value ? '…' : countFailed.value ? '—' : String(countNum.value)
);
const countState = computed(() =>
  countLoading.value ? '正在获取' : countFailed.value ? '暂不可用' : '实时更新'
);

// 离线队列计数（DRV-04）：进入页面即刷新，让用户看到积压量
const queueCount = ref(0);
const flushing = ref(false);
const refreshQueue = () => { queueCount.value = getOfflineQueue().length; };

// 静默补传：onShow 自动尝试一次，失败不打扰（仅更新计数）
// 401 时队列无法清完，会话内只提示一次，避免每次 onShow 重复弹
let offlineAuthNotified = false;
const silentFlush = async () => {
  // 与手动补传共用 flushing 锁，避免 onShow 与点击并发导致同 id 重复发送
  if (flushing.value) return;
  if (!getOfflineQueue().length) return;
  const r = await flushQueue();
  refreshQueue();
  if (r.unauthorized > 0) {
    if (!offlineAuthNotified) {
      offlineAuthNotified = true;
      uni.showToast({ title: '登录已过期，请重新登录后补传', icon: 'none' });
    }
  } else if (r.ok > 0) {
    uni.showToast({ title: `已补传 ${r.ok} 条`, icon: 'none' });
  }
};

// 手动补传：Loading 态可见，结果明确反馈
const manualFlush = async () => {
  if (flushing.value) return;
  flushing.value = true;
  try {
    const r = await flushQueue();
    refreshQueue();
    uni.showToast({
      title:
        r.unauthorized > 0
          ? '登录已过期，请重新登录后补传'
          : r.fail > 0
            ? `补传 ${r.ok} 条，${r.fail} 条仍待补传`
            : `已补传 ${r.ok} 条`,
      icon: 'none',
    });
  } finally {
    flushing.value = false;
  }
};

const loadCount = async () => {
  countLoading.value = true;
  countFailed.value = false;
  errorMsg.value = '';
  try {
    const data = await count();
    countNum.value = data && data.count !== undefined ? Number(data.count) || 0 : 0;
  } catch (e) {
    // 失败已由请求层统一提示；页面用 countFailed + errorMsg 渲染内联态与重试入口
    countFailed.value = true;
    errorMsg.value = '订单数暂不可用';
  } finally {
    countLoading.value = false;
  }
};

const goMailing = () => uni.navigateTo({ url: '/pages/customer/mailing/create' });
const goAddress = () => uni.navigateTo({ url: '/pages/customer/address/list' });
const goAgency = () => uni.navigateTo({ url: '/pages/customer/agency/list' });
const goPriceQuery = () => uni.navigateTo({ url: '/pages/customer/price/query' });
const goStatement = () => uni.navigateTo({ url: '/pages/customer/statement/list' });
// FEAT-001：货主工作台入口页（订单/轨迹/账单对账三入口 + 待办汇总）
const goPortal = () => uni.navigateTo({ url: '/pages/customer/portal/index' });
// 运单列表是 tabBar 页，必须 switchTab
const goMailingList = () => uni.switchTab({ url: '/pages/customer/mailing/list' });

const quickLinks = [
  { text: '货主工作台', icon: 'grid', click: goPortal },
  { text: '我的运单', icon: 'list', click: goMailingList },
  { text: '地址簿', icon: 'map', click: goAddress },
  { text: '网点查询', icon: 'home', click: goAgency },
  { text: '运费查询', icon: 'rmb', click: goPriceQuery },
  { text: '我的账单', icon: 'order', click: goStatement },
];

const goSearch = () => {
  const kw = waybillNo.value.trim();
  if (!kw) {
    uni.showToast({ title: '请输入运单号', icon: 'none' });
    return;
  }
  uni.setStorageSync('home_search_keyword', kw);
  uni.switchTab({ url: '/pages/customer/mailing/list' });
};

onShow(() => {
  if (!userStore.isLogin) {
    // reLaunch 与并发导航竞态时会被取消并 reject，由 safeReLaunch 静默处理
    safeReLaunch('/pages/customer/login/index');
    return;
  }
  loadCount();
  refreshQueue();
  silentFlush();
});
</script>

<style lang="scss" scoped>
/* 首页是 tabBar 根页：.page 默认只留 fixed-bottom-h(160rpx)，不够避开原生 tabBar(100rpx)+安全区，
   末尾三宫格会被压住且滚不出来，这里补足 */
.home-page {
  padding: 0 var(--s-4) calc(var(--tabbar-h) + var(--s-6) + env(safe-area-inset-bottom));
}
.home-head {
  display: flex;
  flex-direction: column;
  padding: calc(var(--s-8) + env(safe-area-inset-top)) 0 var(--s-6);
}
.head-brand { letter-spacing: var(--s-1); }
.head-greeting { margin-top: var(--s-3); }
.head-sub { margin-top: var(--s-2); }
.primary-cta { margin: 0 0 var(--s-5); }
.cta-hint { display: block; text-align: center; margin-top: var(--s-3); }
.search-card { padding: var(--s-4); }
.search-label { display: block; margin-bottom: var(--s-3); }
.search-row { display: flex; align-items: center; }
.search-row .u-input { flex: 1; margin-right: var(--s-2); }
.search-row .u-button { flex-shrink: 0; }
.count-card { display: flex; justify-content: space-between; align-items: center; }
.count-card-hover { background: var(--c-primary-light); }
.count-main { display: flex; flex-direction: column; }
.count-num { margin-top: var(--s-1); }
.count-side { display: flex; flex-direction: column; align-items: flex-end; }
.count-side .u-button { margin-top: var(--s-2); }
.count-link { display: inline-flex; align-items: center; }
.count-link-text {
  font-size: var(--f-aux);
  color: var(--c-primary);
  margin-right: var(--s-1);
}
.is-error { color: var(--c-error); }
.offline-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--s-3) var(--s-4);
  margin-top: var(--s-4);
  background: var(--c-primary-light);
  border-radius: var(--r-sm);
}
.offline-bar .u-button { margin-left: var(--s-3); }
/* 6 个入口挤一行时每格仅约 50px，4 字标签必然折行，改 3 列 2 行。
   用 flex + 负边距而非 grid/gap：小程序端 grid 支持不稳定，gap 不计入 flex-basis 百分比基准会算错列宽 */
.quick-grid {
  display: flex;
  flex-wrap: wrap;
  margin: calc(var(--s-3) / -2);
  margin-top: var(--s-3);
}
.quick-item {
  /* 33% 而非 33.3333%：百分比基准含负边距与亚像素取整，正好 1/3 会把第三格挤到下一行 */
  flex: 0 0 calc(33% - var(--s-3));
  margin: calc(var(--s-3) / 2);
  min-width: 0;
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-md);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: var(--s-5) 0;
  transition: transform 100ms var(--ease-out), background-color 150ms ease;
}
.quick-item-hover {
  transform: scale(var(--tap-scale));
  background: var(--c-primary-light);
}
.quick-icon {
  width: var(--s-13);
  height: var(--s-13);
  border-radius: var(--r-md);
  background: var(--c-primary-light);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: var(--s-2);
}
.quick-text { margin-top: var(--s-2); }
</style>
