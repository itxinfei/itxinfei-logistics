<template>
  <div :class="['layout-toolbar', toolbarToneClass]">
    <template v-if="isDesktop">
      <div class="layout-toolbar__item layout-toolbar__item--search layout-toolbar__item--hide-narrow">
        <CommandPalette />
      </div>

      <div class="layout-toolbar__item">
        <Fullscreen />
      </div>

      <div class="layout-toolbar__item layout-toolbar__item--hide-medium">
        <SizeSelect />
      </div>

      <div class="layout-toolbar__item layout-toolbar__item--hide-medium">
        <LangSelect />
      </div>

      <!-- 消息铃铛：站内信（业务节点通知，60s 轮询）+ 公告（我的通知，SSE）合并为一个入口 -->
      <div class="layout-toolbar__item">
        <NotifyBell />
      </div>

      <div v-if="showTenantSwitcher" class="layout-toolbar__item">
        <TenantSwitcher @change="handleTenantChange" />
      </div>
    </template>

    <div class="layout-toolbar__item layout-toolbar__item--profile">
      <el-dropdown trigger="click">
        <div class="layout-user">
          <div class="layout-user__avatar">
            <img v-if="userStore.userInfo.avatar" :src="userStore.userInfo.avatar" class="layout-user__avatar-img" />
            <el-icon v-else :size="20"><User /></el-icon>
          </div>
          <span class="layout-user__name">{{ greetings }}</span>
        </div>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item @click="handleProfileClick">
              {{ t("navbar.profile") }}
            </el-dropdown-item>
            <el-dropdown-item divided @click="logout">
              {{ t("navbar.logout") }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>

    <div v-if="defaults.showSettings" class="layout-toolbar__item" @click="handleSettingsClick">
      <div class="i-svg:setting" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { useI18n } from "vue-i18n";
import { useRoute, useRouter } from "vue-router";
import { defaults } from "@/settings";
import { DeviceEnum, SidebarColor, ThemeMode, LayoutMode } from "@/enums/settings";
import { useAppStore, useSettingsStore, useUserStore } from "@/stores";
import { User } from "@element-plus/icons-vue";

import { useTenantStoreHook } from "@/stores/tenant";
import NotifyBell from "@/components/NotifyBell/index.vue";

const { t } = useI18n();
const appStore = useAppStore();
const settingStore = useSettingsStore();
const userStore = useUserStore();
const tenantStore = useTenantStoreHook();

const route = useRoute();
const router = useRouter();

const isDesktop = computed(() => appStore.device === DeviceEnum.DESKTOP);

// 顶栏问候语（原仪表盘头部问候卡拆分上移，全局生效）
const greetings = computed(() => {
  const h = new Date().getHours();
  const n = userStore.userInfo.nickname || "管理员";
  if (h < 6) return `夜深了，${n}`;
  if (h < 8) return `早安，${n}`;
  if (h < 12) return `上午好，${n}`;
  if (h < 18) return `下午好，${n}`;
  return `晚上好，${n}`;
});

const canSwitchTenant = computed(() => userStore.userInfo?.canSwitchTenant === true);

const showTenantSwitcher = computed(() => {
  if (!canSwitchTenant.value) {
    return false;
  }
  return tenantStore.tenantList.length > 1;
});

/**
 * 切换租户，成功后刷新页面
 */
function handleTenantChange(tenantId: number) {
  tenantStore.switchTenant(tenantId).then(
    () => {
      ElMessage.success("切换租户成功");
      window.location.href = "/";
    },
    (error: unknown) => {
      const message = error instanceof Error ? error.message : "切换租户失败";
      ElMessage.error(message);
    }
  );
}

/**
 * 打开个人中心页面
 */
function handleProfileClick() {
  router.push({ name: "Profile" });
}

const toolbarToneClass = computed(() => {
  const { resolvedTheme, sidebarColorScheme, layout } = settingStore;

  if (resolvedTheme === ThemeMode.DARK) {
    return "layout-toolbar--light";
  }

  const isHeaderMenuLayout = layout === LayoutMode.TOP || layout === LayoutMode.MIX;
  if (isHeaderMenuLayout && sidebarColorScheme === SidebarColor.CLASSIC_BLUE) {
    return "layout-toolbar--light";
  }

  return "layout-toolbar--dark";
});

/**
 * 退出登录
 */
function logout() {
  ElMessageBox.confirm("确定注销并退出系统吗？", "提示", {
    confirmButtonText: "确定",
    cancelButtonText: "取消",
    type: "warning",
    lockScroll: false,
  }).then(() => {
    // 取消/关闭确认框不产生未处理拒绝；注销请求失败由请求拦截器统一提示
    userStore.logout()
      .then(() => {
        const redirect = ["/404", "/401"].includes(route.path) ? "/" : route.fullPath;
        router.push(`/login?redirect=${encodeURIComponent(redirect)}`);
      })
      .catch(() => {});
  }, () => {});
}

/**
 * 打开系统设置页面
 */
function handleSettingsClick() {
  settingStore.settingsVisible = true;
}
</script>

<style lang="scss" scoped>
.layout-toolbar {
  --layout-toolbar-color: var(--el-text-color-secondary);
  --layout-toolbar-hover-color: var(--el-color-primary);
  --layout-toolbar-hover-bg: var(--el-fill-color-light);

  display: flex;
  gap: var(--space-1);
  align-items: center;
  min-height: 32px;

  &__item {
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    min-width: 32px;
    height: 32px;
    padding: 0 var(--space-1);
    color: var(--layout-toolbar-color);
    text-align: center;
    cursor: pointer;
    border-radius: var(--radius-xs);
    transition:
      background-color 0.16s,
      color 0.16s;

    > [class*="i-svg:"] {
      display: flex;
      align-items: center;
      justify-content: center;
    }

    :deep(.el-dropdown),
    :deep(.el-tooltip) {
      display: flex;
      align-items: center;
      justify-content: center;
      width: 100%;
      height: 32px;
      color: inherit;
    }

    :deep(.el-tooltip__trigger),
    :deep(.fullscreen-trigger),
    :deep(.size-trigger),
    :deep(.notice__trigger) {
      color: inherit;
    }

    :deep(.i-svg\:language) {
      flex-shrink: 0;
      width: 16px;
      height: 16px;
      font-size: var(--font-sub);
      line-height: 16px;
      background-size: 16px 16px;
    }

    :deep([class*="i-svg:"]),
    :deep(.el-icon) {
      --color: currentColor;

      font-size: var(--font-sub);
      line-height: 1;
      color: currentColor;
      transition: color 0.16s;
    }

    :deep([class*="i-svg:"]) {
      background-color: currentColor;
    }

    &:hover {
      color: var(--layout-toolbar-hover-color);
      background: var(--layout-toolbar-hover-bg);
    }
  }

  &__item--search {
    color: var(--el-text-color-secondary);

    &:hover {
      background: transparent;
    }
  }

  &__item--profile {
    padding-right: var(--space-1);
    padding-left: var(--space-1);

    &:hover {
      background: transparent;
    }
  }
}

/* 平板/窄窗精简右侧操作区，给顶部面包屑让出宽度（桌面 ≥1280 不受影响）：
   ≤1100 隐藏低频的尺寸/语言切换与问候文字（只留头像）；≤900 再隐藏最宽的菜单搜索框。 */
@media (max-width: 1100px) {
  .layout-toolbar__item--hide-medium {
    display: none;
  }

  .layout-user__name {
    display: none;
  }
}

@media (max-width: 900px) {
  .layout-toolbar__item--hide-narrow {
    display: none;
  }
}

.layout-user {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 32px;
  padding: 0 var(--space-1) 0 var(--space-1);

  &__avatar {
    flex-shrink: 0;
    width: 28px;
    height: 28px;
    overflow: hidden;
    border-radius: 50%;
  }

  &__avatar-img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    object-position: center;
  }

  &__name {
    margin-left: var(--space-2);
    font-size: var(--font-aux);
    color: currentColor;
    white-space: nowrap;
    transition: color 0.3s;
  }
}

.layout-toolbar--light {
  --layout-toolbar-color: var(--menu-text);
  --layout-toolbar-hover-color: var(--menu-active-text);
  --layout-toolbar-hover-bg: var(--menu-hover);

  .layout-user__name {
    color: currentColor;
  }

  ::v-deep(.tenant-switcher__trigger) {
    color: currentColor;
    background: transparent;
  }
  ::v-deep(.tenant-switcher__trigger .tenant-switcher__icon) {
    color: currentColor;
  }
  ::v-deep(.tenant-switcher__trigger:hover) {
    color: var(--layout-toolbar-hover-color);
    background: var(--layout-toolbar-hover-bg);
  }
  ::v-deep(.tenant-switcher__trigger:hover .tenant-switcher__icon) {
    color: currentColor;
  }
}

.layout-toolbar--dark {
  --layout-toolbar-color: var(--el-text-color-secondary);
  --layout-toolbar-hover-color: var(--el-color-primary);
  --layout-toolbar-hover-bg: var(--el-fill-color-light);

  .layout-user__name {
    color: var(--el-text-color-regular);
  }

  ::v-deep(.tenant-switcher__trigger) {
    color: var(--el-text-color-regular);
    background: transparent;
  }
  ::v-deep(.tenant-switcher__trigger .tenant-switcher__icon) {
    color: currentColor;
  }
  ::v-deep(.tenant-switcher__trigger:hover) {
    color: var(--layout-toolbar-hover-color);
    background: var(--layout-toolbar-hover-bg);
  }
  ::v-deep(.tenant-switcher__trigger:hover .tenant-switcher__icon) {
    color: currentColor;
  }
}

::v-deep(.el-dropdown-menu) {
  [class*="i-svg:"] {
    color: var(--el-text-color-regular);

    &:hover {
      color: var(--el-color-primary);
    }
  }
}
</style>
