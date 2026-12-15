<template>
  <view class="page">
    <!-- 个人信息 -->
    <view class="card profile-card">
      <view class="profile-avatar">{{ avatarText }}</view>
      <view class="profile-info">
        <text class="profile-name">{{ maskName(profile?.name) || '快递员' }}</text>
        <text class="profile-role">{{ roleText }}</text>
      </view>
    </view>

    <ErrorBar :message="errorMsg" />
    <view v-if="errorMsg" class="profile-retry">
      <u-button type="primary" plain size="mini" text="重试" shape="circle" @click="loadProfile"></u-button>
    </view>

    <!-- 首次进入用骨架占位，避免字段先闪一帧「—」 -->
    <StatusBlock v-if="loading" state="loading" loading-text="正在加载个人信息…" />
    <view v-else class="card">
      <view class="row"><text class="row-key">手机号</text><text class="row-val">{{ maskPhone(profile?.phoneNumber || profile?.phone) }}</text></view>
      <view class="row"><text class="row-key">角色</text><text class="row-val">{{ roleText }}</text></view>
      <view class="row"><text class="row-key">账号</text><text class="row-val">{{ profile?.account || '—' }}</text></view>
    </view>

    <view class="gap-sm"></view>
    <u-button type="error" plain text="退出登录" shape="circle" @click="onLogout"></u-button>
    <view class="version">心飞物流 v{{ appVersion }}</view>
  </view>
</template>

<script setup lang="ts">
// 个人中心：调 userProfile 展示资料，退出登录后 reLaunch 到登录页
import { ref, computed } from 'vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import StatusBlock from '@/components/StatusBlock.vue'
import { userProfile } from '@/common/api/courier'
import { useUserStore } from '@/common/store/user'
import { maskPhone, maskName } from '@/common/utils/desensitive'
import { LOGIN_PAGE } from '@/common/config'
import { onShow } from '@dcloudio/uni-app'
import { safeReLaunch } from '@/common/nav.js'
import { version as appVersion } from '../../../../package.json'

const profile = ref<any>(null)
const userStore = useUserStore()
const roleText = computed(() => '快递员')
// 头像三端同一口径：红底 + 姓名首字
const avatarText = computed(() => (profile.value?.name || '').slice(0, 1) || '递')
const errorMsg = ref('')
// 仅首次拉取显示骨架；后续 onShow 静默刷新
const loading = ref(true)
const loaded = ref(false)

async function loadProfile() {
  if (!loaded.value) loading.value = true
  try {
    profile.value = await userProfile()
    loaded.value = true
    errorMsg.value = ''
  } catch (e) {
    errorMsg.value = '个人信息加载失败，请重试'
    profile.value = null
  } finally {
    loading.value = false
  }
}

function onLogout() {
  uni.showModal({
    title: '提示',
    content: '确定退出登录？',
    success: (res) => {
      if (res.confirm) {
        userStore.logout()
        safeReLaunch(LOGIN_PAGE)
      }
    },
  })
}

onShow(() => loadProfile())
</script>

<style lang="scss" scoped>
.profile-card {
  display: flex;
  align-items: center;
}
/* 头像三端同尺寸同底色（DESIGN.md §2.1） */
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
.profile-info {
  margin-left: var(--s-4);
  display: flex;
  flex-direction: column;
}
.profile-name {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.profile-role {
  font-size: var(--f-aux);
  color: var(--c-text-3);
  margin-top: var(--s-1);
}
.row {
  display: flex;
  font-size: var(--f-aux);
  margin-top: var(--s-2);
}
.row-key {
  width: var(--sz-140);
  color: var(--c-text-3);
}
.row-val {
  flex: 1;
  color: var(--c-text-2);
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
