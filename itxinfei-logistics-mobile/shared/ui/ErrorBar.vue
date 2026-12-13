<template>
  <!-- 内联错误条：承载请求层已统一提示之外的页面级失败文案，避免重复 toast -->
  <view v-if="message" class="error-bar" role="alert">
    <text class="error-text">{{ message }}</text>
  </view>
</template>

<script setup lang="ts">
withDefaults(defineProps<{ message?: string }>(), { message: '' });
</script>

<style lang="scss" scoped>
.error-bar {
  padding: var(--s-3) var(--s-4);
  background-color: var(--c-error-light);
  color: var(--c-error);
  font-size: var(--f-tip);
}
</style>
