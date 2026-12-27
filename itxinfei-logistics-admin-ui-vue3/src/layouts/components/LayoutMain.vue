<template>
  <section class="layout-content" :style="{ height: appMainHeight }">
    <!-- 窄屏降级提示：后台管理面向桌面，手机上给出说明（可关闭，只提示一次） -->
    <LayoutMobileTip />

    <router-view>
      <template #default="{ Component, route }">
        <!-- 不要用 transition 包裹 keep-alive：CSS 过渡与缓存叠加时状态会卡死——
             离场节点删不掉、进场节点 opacity 停在 0（表现为「路由已变、内容不换或白屏」）。
             页面切换改为即时生效，缓存能力不受影响。 -->
        <keep-alive :include="cachedViews">
          <component :is="currentComponent(Component, route)" :key="route.fullPath" />
        </keep-alive>
      </template>
    </router-view>

    <el-backtop v-if="showBacktop" target=".layout-content" :bottom="backtopBottom">
      <div class="i-svg:backtop w-6 h-6" />
    </el-backtop>
  </section>
</template>

<script setup lang="ts">
import { useRoute, type RouteLocationNormalized } from "vue-router";
import { useSettingsStore, useTagsViewStore } from "@/stores";
import variables from "@/styles/variables.module.scss";
import Error404 from "@/views/error/404.vue";
import LayoutMobileTip from "./LayoutMobileTip.vue";

const { cachedViews } = toRefs(useTagsViewStore());

const route = useRoute();
// 窄屏（≤640）仪表盘：演示重置胶囊已由 demo 脚本隐藏，回到顶部钮悬浮会压住 Top5 条形数值，
// 首页卡片流回顶需求弱，直接隐藏；其余页面及桌面/平板保留
const isNarrow = ref(false);
let narrowMq: MediaQueryList | null = null;
const onNarrowChange = (event: MediaQueryListEvent) => {
  isNarrow.value = event.matches;
};
onMounted(() => {
  narrowMq = window.matchMedia("(max-width: 640px)");
  isNarrow.value = narrowMq.matches;
  narrowMq.addEventListener("change", onNarrowChange);
});
onBeforeUnmount(() => narrowMq?.removeEventListener("change", onNarrowChange));
// 仪表盘首页右下角有 demo「重置演示数据」胶囊，回到顶部钮上移到其上方避免两钮重叠；其余页用 EP 默认 40
const backtopBottom = computed(() => (route.path.startsWith("/dashboard") ? 64 : 40));
const showBacktop = computed(() => !(isNarrow.value && route.path.startsWith("/dashboard")));

const settingsStore = useSettingsStore();

const wrapperMap = new Map<string, Component>();
/**
 * 解析当前路由要渲染的组件
 */
const currentComponent = (component: Component, route: RouteLocationNormalized) => {
  if (!component) return;

  const { fullPath: componentName } = route;
  let wrapper = wrapperMap.get(componentName);

  if (!wrapper) {
    wrapper = {
      name: componentName,
      render: () => {
        try {
          return h(component);
        } catch (error) {
          console.error(`Error rendering component for route: ${componentName}`, error);
          return h(Error404);
        }
      },
    };
    wrapperMap.set(componentName, wrapper);
  }

  if (wrapperMap.size > 100) {
    const firstKey = wrapperMap.keys().next().value;
    if (firstKey) {
      wrapperMap.delete(firstKey);
    }
  }

  return h(wrapper);
};

const appMainHeight = computed(() => {
  if (settingsStore.showTagsView) {
    return `calc(100vh - ${variables["navbar-height"]} - ${variables["tags-view-height"]})`;
  } else {
    return `calc(100vh - ${variables["navbar-height"]})`;
  }
});
</script>

<style lang="scss" scoped>
.layout-content {
  position: relative;
  overflow-y: auto;
  background-color: var(--page-bg);
}
</style>
