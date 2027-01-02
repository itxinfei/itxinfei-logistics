<template>
  <view class="page">
    <!-- tabBar 根页：不显示返回图标（uview-plus 3.8.130 无 back prop） -->
    <u-navbar :title="'我的'" left-icon="" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <!-- 用户信息 -->
    <view class="profile-hero">
      <view class="avatar">
        <image v-if="profile && profile.avatar" :src="profile.avatar" mode="aspectFill" class="avatar-img" />
        <view v-else class="avatar-default">{{ avatarText }}</view>
      </view>
      <view class="profile-info">
        <view class="profile-name">{{ profile ? (maskName(profile.name) || '心飞用户') : '心飞用户' }}</view>
        <view class="profile-phone">{{ profile ? maskPhone(profile.phone) : '加载中...' }}</view>
      </view>
    </view>

    <ErrorBar :message="errorMsg" />
    <view v-if="errorMsg" class="profile-retry">
      <u-button type="primary" plain size="mini" text="重试" shape="circle" @click="load"></u-button>
    </view>

    <!-- 功能入口：分组卡片（《70》§3.1） -->
    <view v-for="(group, gi) in menuGroups" :key="group.title" class="menu-group">
      <view class="group-title">{{ group.title }}</view>
      <view class="card menu-card" :class="{ 'menu-card-first': gi === 0 }">
        <view
          v-for="item in group.items"
          :key="item.text"
          class="menu-row"
          hover-class="menu-hover"
          @click="item.click"
        >
          <view class="menu-icon">
            <u-icon :name="item.icon" color="var(--c-text-2)" size="20" />
          </view>
          <text class="menu-text">{{ item.text }}</text>
          <u-icon name="arrow-right" color="var(--c-text-4)" size="18" />
        </view>
      </view>
    </view>

    <!-- 退出登录回到内容流，不再与原生 tabBar 争夺底部固定层 -->
    <view class="logout-wrap">
      <u-button type="error" shape="circle" plain text="退出登录" class="logout-btn" @click="handleLogout" />
    </view>
    <!-- 底部导航由 pages.json 原生 tabBar 提供 -->
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import ErrorBar from '@shared/ui/ErrorBar.vue';
import { onShow } from '@dcloudio/uni-app';
import { useUserStore } from '../../../stores/user.js';
import { maskPhone, maskName } from '../../../common/utils/mask.js';
import { safeReLaunch } from '../../../common/nav.js';

const userStore = useUserStore();
const profile = ref(null);
const errorMsg = ref('');

// 三端同一口径：头像取红底 + 姓名首字；姓名统一走 maskName
const displayName = computed(() => (profile.value && profile.value.name) || (userStore.userInfo && userStore.userInfo.name) || '');
const avatarText = computed(() => displayName.value.slice(0, 1) || '客');

const load = async () => {
  if (!userStore.isLogin) {
    // reLaunch 与并发导航竞态时会被取消并 reject，由 safeReLaunch 静默处理
    safeReLaunch('/pages/customer/login/index');
    return;
  }
  try {
    profile.value = await userStore.fetchProfile();
    errorMsg.value = '';
  } catch (e) {
    errorMsg.value = '个人信息加载失败，请重试';
    profile.value = null;
  }
};

const goAddress = () => uni.navigateTo({ url: '/pages/customer/address/list' });
// 标签页用 switchTab，保留页面栈与筛选状态；其余页面用 navigateTo
const goMailingList = () => uni.switchTab({ url: '/pages/customer/mailing/list' });
// 账单页是普通页面（非 tab），用 navigateTo 保留「我的」页面栈
const goStatement = () => uni.navigateTo({ url: '/pages/customer/statement/list' });
// 发票列表同为普通页面；入口放「我的」菜单，避免改动 portal 三宫格布局
const goInvoice = () => uni.navigateTo({ url: '/pages/customer/invoice/list' });
const goAgency = () => uni.navigateTo({ url: '/pages/customer/agency/list' });
// 「我的到件」：《108》§4.2 A-6，自提点到件 + 取件码核销入口（BFF /web-customer/outlet/arrivals）
const goArrivals = () => uni.navigateTo({ url: '/pages/customer/outlet/arrivals' });
// 「附近自提点」：《55》§6.20 VLG-02，按定位半径查可用自提点（BFF /web-customer/outlet/nearby）
const goNearbyOutlet = () => uni.navigateTo({ url: '/pages/customer/outlet/nearby' });
const goAbout = () => uni.showToast({ title: '心飞物流 v1.0', icon: 'none' });
const goService = () => uni.navigateTo({ url: '/pages/customer/complaint/list' });

// 菜单分组（《70》§3.1：寄件服务 / 设置 / 关于）
const menuGroups = [
  {
    title: '寄件服务',
    items: [
      { text: '我的运单', icon: 'order', click: goMailingList },
      { text: '我的到件', icon: 'shopping-cart', click: goArrivals },
      { text: '附近自提点', icon: 'map', click: goNearbyOutlet },
      { text: '我的账单', icon: 'rmb', click: goStatement },
      { text: '我的发票', icon: 'file-text', click: goInvoice },
      { text: '网点查询', icon: 'map', click: goAgency },
    ],
  },
  {
    title: '设置',
    items: [
      { text: '地址簿', icon: 'list-dot', click: goAddress },
      { text: '联系客服', icon: 'chat', click: goService },
    ],
  },
  {
    title: '关于',
    items: [{ text: '关于心飞', icon: 'info-circle', click: goAbout }],
  },
];

const handleLogout = () => {
  uni.showModal({
    title: '退出登录',
    content: '确定要退出当前账号吗？',
    success: (res) => {
      if (res.confirm) {
        userStore.logout();
      }
    },
  });
};

onShow(() => {
  load();
});
</script>

<style lang="scss" scoped>
.profile-hero {
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-md);
  padding: var(--s-6) var(--s-5);
  display: flex;
  align-items: center;
}
.avatar {
  width: var(--sz-72);
  height: var(--sz-72);
  border-radius: var(--r-round);
  overflow: hidden;
  margin-right: var(--s-4);
  background: var(--c-fill-1);
  flex-shrink: 0;
}
.avatar-img { width: 100%; height: 100%; }
/* 无头像时品牌红圆 + 白首字，与 driver/courier 同尺寸同底色（DESIGN.md §2.1） */
.avatar-default {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--c-primary);
  color: var(--c-primary-on);
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
}
.profile-name {
  color: var(--c-text-1);
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
}
.profile-phone {
  margin-top: var(--s-2);
  color: var(--c-text-3);
  font-size: var(--f-aux);
}
.menu-group {
  margin-top: var(--s-2);
}
.group-title {
  margin: 0 0 var(--s-3);
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
/* 菜单卡与页面其他卡片同边距（页面内边距 16）、同内边距（16）；
   原左右各 24rpx 缩进使三张卡比上方用户卡明显靠内，属同屏边距不一致 */
.menu-card {
  margin: 0 0 var(--s-5);
  padding: var(--s-2) var(--s-4);
}
.menu-card-first {
  margin-top: calc(var(--s-6) * -1);
}
.menu-row {
  display: flex;
  align-items: center;
  padding: var(--s-5) 0;
  border-bottom: 1rpx solid var(--c-border);
  transition: background-color 150ms ease, transform 100ms var(--ease-out);
}
.menu-row:last-child { border-bottom: none; }
.menu-hover {
  background-color: var(--c-fill-1);
  transform: scale(var(--tap-scale));
}
.menu-icon {
  width: var(--sz-72);
  height: var(--sz-72);
  border-radius: var(--r-sm);
  background: var(--c-fill-1);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.menu-text {
  flex: 1;
  margin-left: var(--s-4);
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.logout-wrap { margin: var(--s-8) var(--s-4); }
.logout-btn { height: var(--s-13); }
.profile-retry {
  display: flex;
  justify-content: center;
  padding: var(--s-2) var(--s-4) 0;
}
</style>
