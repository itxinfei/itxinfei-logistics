<template>
  <!-- Element Plus 图标：el-icon-xxx（先校验图标确实存在于 @element-plus/icons-vue） -->
  <el-icon v-if="isElementIcon" class="layout-menu-icon layout-menu-icon--element menu-icon">
    <component :is="elementIconName" />
  </el-icon>
  <!-- 空图标 / 名字写错的 el-icon / 无法识别的自定义名：一律回退默认图标，不出现空白方块 -->
  <el-icon v-else-if="!isSvgIcon" class="layout-menu-icon layout-menu-icon--element menu-icon">
    <Document />
  </el-icon>
  <!-- 自定义 SVG 图标 -->
  <div v-else :class="['layout-menu-icon', 'layout-menu-icon--svg', 'menu-icon', svgIconClass]" />
</template>

<script setup lang="ts">
import * as ElementPlusIconsVue from "@element-plus/icons-vue";
import { Document } from "@element-plus/icons-vue";

const props = withDefaults(
  defineProps<{
    icon?: string;
  }>(),
  {
    icon: "",
  }
);

const isElementIcon = computed(() => {
  if (!(props.icon || "").startsWith("el-icon")) return false;
  const name = (props.icon || "").replace("el-icon-", "");
  return Object.prototype.hasOwnProperty.call(ElementPlusIconsVue, name);
});
const elementIconName = computed(() => (props.icon || "").replace("el-icon-", ""));

// 本地 src/assets/icons 下真实存在的 SVG 名（unocss 的 i-svg: 集合只认这些）
const localIconFiles = import.meta.glob("@/assets/icons/*.svg");
const localIconNames = new Set(
  Object.keys(localIconFiles).map((p) => p.slice(p.lastIndexOf("/") + 1).replace(/\.svg$/, ""))
);

// 只有本地确实存在同名 SVG 才走 i-svg 分支；菜单里填了不存在的名字会渲染成空块（黑方块），
// 这里统一回退到默认图标
const isSvgIcon = computed(() => {
  const name = props.icon || "";
  return Boolean(name) && !name.startsWith("el-icon") && localIconNames.has(name);
});
const svgIconClass = computed(() => `i-svg:${props.icon || "menu"}`);
</script>
