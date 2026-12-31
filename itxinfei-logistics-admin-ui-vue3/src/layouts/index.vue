<template>
  <div class="layout-wrapper">
    <component :is="currentLayoutComponent" />
    <Settings v-if="showSettings" />
  </div>
</template>

<script setup lang="ts">
import { useRoute } from "vue-router";
import { useLayout } from "./composables/useLayout";
import { useLayoutDevice } from "./composables/useLayoutDevice";
import { LayoutMode } from "@/enums/settings";
import LeftLayout from "./modes/LeftLayout.vue";
import TopLayout from "./modes/TopLayout.vue";
import MixLayout from "./modes/MixLayout.vue";
import DoubleLayout from "./modes/DoubleLayout.vue";
import Settings from "./components/LayoutSettings.vue";
import { useRouteUpdatedNotice } from "./composables/useRouteUpdatedNotice";

const route = useRoute();
const { currentLayout, showSettings } = useLayout();

useLayoutDevice();

// 路线改道实时提示（M3《113》§SPEC-3.2.1）：登录后全局接入 route_updated 帧
useRouteUpdatedNotice();

const currentLayoutComponent = computed(() => {
  const override = route.meta?.layout as LayoutMode | undefined;
  const layout = override ?? currentLayout.value;

  switch (layout) {
    case LayoutMode.TOP:
      return TopLayout;
    case LayoutMode.MIX:
      return MixLayout;
    case LayoutMode.DOUBLE:
      return DoubleLayout;
    default:
      return LeftLayout;
  }
});
</script>

<style lang="scss" scoped>
.layout-wrapper {
  width: 100%;
  height: 100%;
}
</style>
