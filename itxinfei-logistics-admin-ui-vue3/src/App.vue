<template>
  <el-config-provider :locale="locale" :size="size">
    <el-watermark
      :font="{ color: fontColor }"
      :content="watermarkContent"
      :z-index="9999"
      class="wh-full"
    >
      <router-view />
    </el-watermark>
  </el-config-provider>
</template>

<script setup lang="ts">
import { useRoute } from "vue-router";
import { useAppStore, useSettingsStore, useLicenseStore, useSiteStore, useDictStore } from "@/stores";
import { appConfig } from "@/settings";
import { ThemeMode, ComponentSize } from "@/enums";
import { AuthStorage } from "@/utils/auth";
import { useVersionCheck } from "@/composables/useVersionCheck";
import { ElMessage } from "element-plus";
import { ScanGunMonitor } from "@/utils/scan-gun";
import { dispatchGlobalScan } from "@/utils/scan-bus";

const appStore = useAppStore();
const settingsStore = useSettingsStore();
// 系统标题取「站点设置」的品牌标题，未配置时回落构建期 VITE_APP_TITLE
const siteStore = useSiteStore();

const locale = computed(() => appStore.locale);
const size = computed(() => appStore.size as ComponentSize);
const licenseStore = useLicenseStore();
// 应用启动即从后端拉取授权状态（真伪只由后端判定），失败不影响渲染。
// 仅本地已登录时才发：登录页无 token，/license/status 必被网关 401，
// 虽已标记 silentAuth 不会误弹登录过期，但无意义的请求不必发出。
if (AuthStorage.getAccessToken()) {
  void licenseStore.fetchStatus();
}

// 展示类业务字典（订单状态、告警类型等）登录后回源预载：后台「字典管理」改词条，刷新即生效
const dictStore = useDictStore();
if (AuthStorage.getAccessToken()) {
  void dictStore.preloadBusinessDicts();
}

// 水印内容：仅在「购买商业授权」通知弹出期间对未激活实例显示「体验版」，通知关闭即消失；
// 正常试用期不显示；已激活则回落到用户水印设置
const watermarkContent = computed(() => {
  if (!licenseStore.activated && licenseStore.purchaseTipVisible) return "心飞TMS · 体验版";
  return settingsStore.showWatermark ? siteStore.brand.title : "";
});

// 浏览器标签标题：「译名 · 应用名」；meta.title 为菜单原文，route.<原文> 命中语言包则翻译，
// 依赖 locale 与路由，切换语言/页面即时刷新
const route = useRoute();
const { t, te } = useI18n();
const translatedTitle = computed(() => {
  const raw = route.meta?.title as string | undefined;
  if (!raw) return "";
  const key = `route.${raw}`;
  return te(key) ? t(key) : raw;
});
const brandTitle = computed(() => siteStore.brand.title || appConfig.title);
watchEffect(() => {
  document.title = translatedTitle.value
    ? `${translatedTitle.value} · ${brandTitle.value}`
    : brandTitle.value;
});

// 明亮/暗黑主题水印字体颜色适配
const fontColor = computed(() => {
  return settingsStore.resolvedTheme === ThemeMode.DARK
    ? "rgba(255, 255, 255, .15)"
    : "rgba(0, 0, 0, .15)";
});

// 初始化版本检查
if (!import.meta.env.DEV) {
  useVersionCheck(5 * 60_000);
}

// PC 全局扫码枪监听（S7）：全站唯一实例，登录页不启用，页面处理器优先、全局订单定位兜底
const scanGun = new ScanGunMonitor({
  getScanInput: () =>
    (document.querySelector('[data-scan-input="true"] input') ??
      document.querySelector('[data-scan-input="true"]')) as HTMLElement | null,
  onScan: (code) => dispatchGlobalScan(code),
  onDuplicate: () => ElMessage.warning("已扫过，未重复提交"),
  onInvalid: () => ElMessage.warning("未识别到有效单号"),
});

watch(
  () => [route.path, AuthStorage.getAccessToken()] as const,
  ([path, token]) => {
    if (path === "/login" || !token) scanGun.dispose();
    else scanGun.attach();
  },
  { immediate: true }
);

onBeforeUnmount(() => scanGun.dispose());
</script>
