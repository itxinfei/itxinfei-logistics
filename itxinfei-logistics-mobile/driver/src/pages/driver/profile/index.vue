<template>
  <view class="page">
    <view class="hero">
      <view class="profile-avatar">{{ avatarText }}</view>
      <view class="hero-info">
        <text class="hero-name">{{ maskName(displayName) || '司机' }}</text>
        <text class="hero-phone">{{ maskPhone(userInfo?.phone) }}</text>
      </view>
    </view>

    <ErrorBar :message="errorMsg" />
    <view v-if="errorMsg" class="profile-retry">
      <u-button type="primary" plain size="mini" text="重试" shape="circle" @click="loadProfile"></u-button>
    </view>

    <!-- 首次进入用骨架占位，避免字段先闪一帧「—」（DESIGN.md §6.2） -->
    <StatusBlock v-if="loading" state="loading" loading-text="正在加载个人信息…" />
    <view v-else class="card">
      <view class="row">
        <text class="label">账号</text>
        <text class="value">{{ profile.account || userInfo?.account || '—' }}</text>
      </view>
      <u-line></u-line>
      <view class="row">
        <text class="label">姓名</text>
        <text class="value">{{ maskName(profile.name || userInfo?.name) || '—' }}</text>
      </view>
      <u-line></u-line>
      <view class="row">
        <text class="label">手机号</text>
        <text class="value">{{ maskPhone(profile.phone || userInfo?.phone) }}</text>
      </view>
      <u-line></u-line>
      <view class="row">
        <text class="label">所属车队</text>
        <text class="value">{{ profile.team || userInfo?.team || '—' }}</text>
      </view>
    </view>

    <view class="gap-sm"></view>
    <view class="card">
      <view class="row menu-row" hover-class="row-hover" @click="goCarInfo">
        <text class="label">我的车辆</text>
        <view class="menu-right">
          <u-icon name="arrow-right" color="var(--c-text-4)" size="16" />
        </view>
      </view>
      <u-line></u-line>
      <view class="row menu-row" hover-class="row-hover" @click="goKpi">
        <text class="label">我的绩效</text>
        <view class="menu-right">
          <u-icon name="arrow-right" color="var(--c-text-4)" size="16" />
        </view>
      </view>
      <u-line></u-line>
      <view class="row menu-row" hover-class="row-hover" @click="goSettlement">
        <text class="label">我的结算</text>
        <view class="menu-right">
          <u-icon name="arrow-right" color="var(--c-text-4)" size="16" />
        </view>
      </view>
      <u-line></u-line>
      <view class="row menu-row" hover-class="row-hover" @click="goCashReceipt">
        <text class="label">线下收款上报</text>
        <view class="menu-right">
          <u-icon name="arrow-right" color="var(--c-text-4)" size="16" />
        </view>
      </view>
    </view>

    <view class="gap-sm"></view>
    <u-button
      type="error"
      text="退出登录"
      shape="circle"
      plain
      @click="onLogout"
    ></u-button>

    <view class="version">心飞物流 v{{ appVersion }}</view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import StatusBlock from '@/components/StatusBlock.vue'
import { userProfile } from '@/common/api/driver'
import { useUserStore } from '@/common/store/user'
import { LOGIN_PAGE } from '@/common/config'
import { maskName, maskPhone } from '@/common/utils/desensitive'
import { onShow } from '@dcloudio/uni-app'
import { safeReLaunch } from '@/common/nav.js'
const appVersion = __APP_VERSION__

const userStore = useUserStore()
const userInfo = computed(() => userStore.userInfo)
const profile = ref<any>({})
const errorMsg = ref('')
// 仅首次拉取显示骨架；后续 onShow 静默刷新，避免返回页面时闪骨架
const loading = ref(true)
const loaded = ref(false)
// 三端同一口径：头像取红底 + 姓名首字；姓名统一走 maskName（含兜底字）
const displayName = computed(() => profile.value?.name || userInfo.value?.name || '')
const avatarText = computed(() => displayName.value.slice(0, 1) || '司')

async function loadProfile() {
  if (!loaded.value) loading.value = true
  try {
    profile.value = await userProfile()
    loaded.value = true
    errorMsg.value = ''
  } catch (e) {
    errorMsg.value = '个人信息加载失败，请重试'
    profile.value = {}
  } finally {
    loading.value = false
  }
}

// 我的车辆：带在途任务关联的车辆 id；无在途任务也跳，由信息页空态承接
async function goCarInfo() {
  let id = profile.value?.truckId || ''
  if (!id) {
    // 兜底：onShow 预取失败时点击再取一次
    try {
      const p = await userProfile()
      profile.value = p || {}
      id = p?.truckId || ''
    } catch (e) {
      errorMsg.value = '个人信息加载失败，请重试'
      id = ''
    }
  }
  uni.navigateTo({ url: '/pages/driver/car/info' + (id ? '?id=' + id : '') })
}

// 我的绩效（《79》卡 F ④）：只读本人月度记分卡，不带任何参数，后端按登录态取人
function goKpi() {
  uni.navigateTo({ url: '/pages/driver/kpi/index' })
}

// 我的结算：只查本人结算单，driverId 由 BFF 按登录态取，前端不传
function goSettlement() {
  uni.navigateTo({ url: '/pages/driver/settlement/index' })
}

// 线下现金收款上报（C18）：司机现场收现金后上报并上传凭证，财务在管理端核对
function goCashReceipt() {
  uni.navigateTo({ url: '/pages/driver/cash-receipt/report' })
}

function onLogout() {
  uni.showModal({
    title: '提示',
    content: '确认退出登录？',
    success: (res) => {
      if (res.confirm) {
        // 清除登录态后跳登录页
        userStore.logout()
        safeReLaunch(LOGIN_PAGE)
      }
    },
  })
}

onShow(() => loadProfile())
</script>

<style lang="scss" scoped>
.hero {
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
  border-radius: var(--r-md);
  margin: 0 var(--s-4) var(--s-4);
  padding: var(--s-6) var(--s-5);
  display: flex;
  align-items: center;
}
/* 头像三端同尺寸同底色（DESIGN.md §2.1）：品牌红圆 + 白首字 */
.profile-avatar {
  width: var(--sz-72);
  height: var(--sz-72);
  flex-shrink: 0;
  border-radius: var(--r-round);
  background: var(--c-primary);
  color: var(--c-primary-on);
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  display: flex;
  align-items: center;
  justify-content: center;
}
.hero-info {
  margin-left: var(--s-4);
  display: flex;
  flex-direction: column;
}
.hero-name {
  color: var(--c-text-1);
  font-size: var(--f-title);
  font-weight: var(--fw-semibold);
}
.hero-phone {
  color: var(--c-text-3);
  font-size: var(--f-aux);
  margin-top: var(--s-1);
}
/* 个人中心行（含登出等可点项）命中区统一 44px */
.row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  min-height: var(--sz-88);
  padding: var(--s-3) 0;
}
.label {
  flex: 0 0 auto;
  margin-right: var(--s-2);
  font-size: var(--f-body);
  color: var(--c-text-3);
}
/* 值字段允许收缩并省略，长手机号/姓名不撑破整行 */
.value {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: right;
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.menu-right {
  display: flex;
  align-items: center;
}
.row-hover {
  background-color: var(--c-fill-1);
}
.profile-retry {
  display: flex;
  justify-content: center;
  padding: var(--s-2) var(--s-4) 0;
}
.version {
  margin-top: var(--s-4);
  text-align: center;
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
</style>
