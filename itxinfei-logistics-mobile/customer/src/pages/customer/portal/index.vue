<template>
  <view class="page portal-page">
    <ErrorBar :message="errorMsg" />
    <!-- FEAT-001 货主自助门户：工作台入口页。四页（订单/轨迹/账单/对账）在此汇聚；
         拍板口径 opt_statement_only：账单与对账同页，故服务入口为三项 -->
    <view class="portal-head">
      <text class="head-brand t-aux">心飞物流</text>
      <text class="t-title head-greeting">{{ greeting }}</text>
      <text class="t-aux head-sub">订单、轨迹、账单，都在这里</text>
    </view>

    <!-- 整页唯一主操作：品牌红只占这一小块（60/30/10 口径） -->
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

    <!-- 待办汇总：进行中订单。加载 / 失败可重试 / 成功可点进列表三态 -->
    <view class="card count-card card-press" @click="onCountClick">
      <view class="count-main">
        <text class="t-aux">进行中的订单</text>
        <text class="t-display count-num">{{ countText }}</text>
      </view>
      <view class="count-side">
        <text class="t-tip" :class="{ 'is-error': countFailed }">{{ countState }}</text>
        <u-button
          v-if="countFailed"
          type="primary"
          plain
          size="mini"
          text="重试"
          @click.stop="loadCount"
        />
      </view>
    </view>

    <view class="section-title">
      <text class="t-sub">常用服务</text>
      <text class="t-tip">数据按当前登录客户隔离，越权访问一律拒绝</text>
    </view>

    <view class="entry-grid">
      <view
        v-for="e in entries"
        :key="e.text"
        class="entry-item"
        hover-class="entry-item-hover"
        @click="e.click()"
      >
        <view class="entry-icon">
          <u-icon :name="e.icon" color="var(--c-primary)" size="26" />
        </view>
        <text class="t-sub entry-text">{{ e.text }}</text>
        <text class="t-tip entry-tip">{{ e.tip }}</text>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onShow } from '@dcloudio/uni-app';
import ErrorBar from '@shared/ui/ErrorBar.vue';
import { count } from '../../../common/api/mailing.js';
import { useUserStore } from '../../../stores/user.js';
import { safeReLaunch } from '../../../common/nav.js';

const userStore = useUserStore();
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
  countLoading.value ? '正在获取' : countFailed.value ? '暂不可用' : '点击进入'
);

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
// 运单列表是 tabBar 页，必须 switchTab；其余为普通页 navigateTo
const goOrders = () => uni.switchTab({ url: '/pages/customer/mailing/list' });
const goTrack = () => uni.navigateTo({ url: '/pages/customer/mailing/track' });
const goStatement = () => uni.navigateTo({ url: '/pages/customer/statement/list' });

// 待办卡：正常态点进订单列表；失败态点击等同重试，不跳走
const onCountClick = () => {
  if (countFailed.value) {
    loadCount();
    return;
  }
  goOrders();
};

// 账单与对账同页（拍板 opt_statement_only）：账单即对账单，含确认/异议/导出
const entries = [
  { text: '我的订单', tip: '寄件与收件 · 状态跟踪', icon: 'list', click: goOrders },
  { text: '实时轨迹', tip: '车辆位置 · 最新进度', icon: 'map', click: goTrack },
  { text: '账单与对账', tip: '在线确认 · 异议 · 导出', icon: 'order', click: goStatement },
];

onShow(() => {
  if (!userStore.isLogin) {
    safeReLaunch('/pages/customer/login/index');
    return;
  }
  loadCount();
});
</script>

<style lang="scss" scoped>
.portal-page {
  /* 非 tabBar 页：.page 默认底部留白 --fixed-bottom-h 已够，无需再加 tabBar 高度 */
  padding-bottom: calc(var(--fixed-bottom-h) + env(safe-area-inset-bottom));
}
.portal-head {
  display: flex;
  flex-direction: column;
  padding: calc(var(--s-6) + env(safe-area-inset-top)) 0 var(--s-5);
}
.head-brand { letter-spacing: var(--s-1); }
.head-greeting { margin-top: var(--s-3); }
.head-sub { margin-top: var(--s-2); }
.primary-cta { margin: 0 0 var(--s-4); }
.cta-hint { display: block; text-align: center; margin-top: var(--s-3); }
.count-card { display: flex; justify-content: space-between; align-items: center; }
.count-main { display: flex; flex-direction: column; }
.count-num { margin-top: var(--s-1); }
.count-side { display: flex; flex-direction: column; align-items: flex-end; }
.count-side .u-button { margin-top: var(--s-2); }
.is-error { color: var(--c-error); }

.section-title {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin: var(--s-4) 0 var(--s-3);
}

/* 入口卡：整卡可点，高度由内边距撑到 88rpx 以上热区；图标底色用主色浅底作点缀 */
.entry-grid {
  display: flex;
  gap: var(--s-3);
}
.entry-item {
  flex: 1 1 0;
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
.entry-item-hover {
  transform: scale(var(--tap-scale));
  background: var(--c-primary-light);
}
.entry-icon {
  width: var(--s-13);
  height: var(--s-13);
  border-radius: var(--r-md);
  background: var(--c-primary-light);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: var(--s-2);
}
.entry-text { margin-top: var(--s-2); }
.entry-tip {
  margin-top: var(--s-1);
  text-align: center;
  padding: 0 var(--s-2);
}
</style>
