<template>
  <div class="layout-navbar">
    <div class="flex-y-center layout-navbar__left">
      <Hamburger :is-active="sidebarState.opened" @toggle-click="sidebarState.toggle" />
      <div class="layout-navbar__crumb">
        <Breadcrumb />
      </div>
    </div>

    <div class="layout-navbar__actions">
      <el-button :icon="Monitor" plain type="primary" @click="openBigScreen">运营大屏</el-button>
      <LayoutToolbar />
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted } from "vue";
import { useAppStore } from "@/stores";
import { Monitor } from "@element-plus/icons-vue";
import { resolveExternalUrl } from "@/utils/route";
import { maybeShowLicenseTip } from "@/utils/licenseTip";

const props = withDefaults(
  defineProps<{
    toggleTarget?: "primary" | "secondary";
  }>(),
  {
    toggleTarget: "primary",
  }
);

const appStore = useAppStore();

const sidebarState = computed(() =>
  props.toggleTarget === "secondary"
    ? {
        opened: appStore.secondarySidebar?.opened ?? true,
        toggle: () => appStore.toggleSecondarySidebar(),
      }
    : { opened: appStore.sidebar.opened, toggle: () => appStore.toggleSidebar() }
);

// 运营大屏：独立全屏路由，新标签页打开
function openBigScreen() {
  window.open(resolveExternalUrl("/dashboard/bigscreen"), "_blank");
}

// 未授权时偶尔提示一次（频率限制在 util 内控制，默认每 3 天一次）
onMounted(() => {
  maybeShowLicenseTip();
});
</script>

<style lang="scss" scoped>
.layout-navbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: $navbar-height;
  padding: 0 var(--space-3) 0 var(--space-1);
  background-color: var(--content-bg);
  border-bottom: 1px solid var(--card-border);

  &__left {
    flex: 1 1 auto;
    min-width: 0;
  }

  &__crumb {
    flex: 1 1 auto;
    min-width: 0;
    overflow: hidden;
  }

  &__actions {
    flex-shrink: 0;
    display: flex;
    gap: var(--space-2);
    align-items: center;
    height: 100%;
  }
}

/*
 * 窄屏（≤767px）：390px 宽下「汉堡 + 面包屑 + 运营大屏 + 账号」挤不下会互相重叠。
 * 隐藏面包屑、收紧间距与按钮内边距，操作入口全部保留；当前页位置由页签栏表达。
 */
@media (max-width: 767px) {
  .layout-navbar {
    padding: 0 var(--space-2);

    &__crumb {
      display: none;
    }

    &__actions {
      gap: var(--space-1);
      min-width: 0;

      .el-button {
        padding: 0 var(--space-2);
      }
    }
  }
}
</style>
