<template>
  <div v-if="showTip" class="layout-mobile-tip">
    <span class="layout-mobile-tip__icon">!</span>
    <span class="layout-mobile-tip__text">
      后台管理为桌面端设计，手机操作体验受限；完整功能建议在电脑上查看。
    </span>
    <button
      class="layout-mobile-tip__close"
      type="button"
      aria-label="关闭提示"
      @click="dismiss"
    >
      ×
    </button>
  </div>
</template>

<script setup lang="ts">
import { useLocalStorage, useWindowSize } from "@vueuse/core";

/** 与 useLayoutDevice.ts 的 MOBILE_BREAKPOINT 对齐 */
const MOBILE_BREAKPOINT = 768;
const STORAGE_KEY = "layout-mobile-tip-dismissed-v1";

const { width } = useWindowSize();
const dismissed = useLocalStorage<boolean>(STORAGE_KEY, false);

const isMobile = computed(() => width.value < MOBILE_BREAKPOINT);
const showTip = computed(() => isMobile.value && !dismissed.value);

function dismiss() {
  dismissed.value = true;
}
</script>

<style lang="scss" scoped>
.layout-mobile-tip {
  display: flex;
  gap: var(--space-2);
  align-items: flex-start;
  padding: var(--space-2) var(--space-3);
  font-size: var(--font-tip);
  line-height: 1.5;
  color: var(--text-body);
  background: var(--surface-page);
  border-bottom: 1px solid var(--line);

  &__icon {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 16px;
    height: 16px;
    font-size: var(--font-tip);
    font-weight: 600;
    line-height: 1;
    color: var(--surface-card);
    background: var(--state-warning);
    border-radius: var(--radius-round);
  }

  &__text {
    flex: 1 1 0;
    min-width: 0;
  }

  &__close {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 20px;
    height: 20px;
    padding: 0;
    color: var(--text-caption);
    cursor: pointer;
    background: transparent;
    border: 0;

    &:hover {
      color: var(--text-body);
    }
  }
}
</style>
