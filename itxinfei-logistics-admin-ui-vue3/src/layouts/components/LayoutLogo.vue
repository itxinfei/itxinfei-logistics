<template>
  <div class="layout-logo">
    <transition enter-active-class="animate__animated animate__fadeInLeft">
      <router-link :key="+collapse" class="wh-full flex-center" to="/">
        <img v-if="!collapse" :src="logoSrc" class="layout-logo__full" :alt="siteStore.brand.name" />
        <img v-else :src="logoMarkSrc" class="layout-logo__mark" :alt="siteStore.brand.name" />
      </router-link>
    </transition>
  </div>
</template>

<script lang="ts" setup>
import logoMark from "@/assets/images/logo-mark.png";
import logoFull from "@/assets/images/logo-full.png";
import { useSiteStore } from "@/stores/site";

defineProps({
  collapse: {
    type: Boolean,
    required: true,
  },
});

// logo 优先用后台「站点设置」上传的图片（sys_config site.brand.logoFull/logoMark），
// 未配置时回落打包内置资源，保证换品牌不需要改代码重新构建
const siteStore = useSiteStore();
const logoSrc = computed(() => siteStore.brand.logoFull || logoFull);
const logoMarkSrc = computed(() => siteStore.brand.logoMark || logoMark);
</script>

<style lang="scss" scoped>
.layout-logo {
  width: 100%;
  height: $navbar-height;
  background-color: $sidebar-logo-background;

  &__full {
    display: block;
    width: auto;
    max-width: $layout-logo-max-width;
    height: $layout-logo-height;
    // 图片本体已裁掉右侧透明空白（原 320x96 内容只占左侧 240px，导致视觉偏左），
    // contain 兜底避免替换新图后变形
    object-fit: contain;
  }

  &__mark {
    display: block;
    width: 28px;
    height: 28px;
  }
}
</style>

<style lang="scss">
.layout-root.layout--top,
.layout-root.layout--mix {
  .layout-logo {
    background-color: transparent;
  }
}

.layout-root.is-sidebar-open {
  &.layout--top .layout-header__left .layout-logo,
  &.layout--mix .layout-header__logo .layout-logo {
    width: $sidebar-width;
  }
}

.layout-root.is-sidebar-collapsed {
  &.layout--top .layout-header__left .layout-logo,
  &.layout--mix .layout-header__logo .layout-logo {
    width: $sidebar-width-collapsed;
  }
}
</style>
