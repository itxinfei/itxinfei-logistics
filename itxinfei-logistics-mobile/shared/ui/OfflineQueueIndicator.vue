<template>
  <!-- 待同步指示器：有积压才出现；点击进入离线中心页。热区 ≥88rpx -->
  <view v-if="count > 0" class="oq-indicator" @click="emit('open-detail')">
    <text class="oq-dot"></text>
    <text class="oq-text">待同步 {{ count }}</text>
  </view>
</template>

<script setup lang="ts">
// 《110》§2.4 队列指示器：数字用 tabular-nums 对齐，红点仅作提醒不承载正文
defineProps<{ count: number }>()
const emit = defineEmits<{ (e: 'open-detail'): void }>()
</script>

<style lang="scss" scoped>
.oq-indicator {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  min-height: var(--sz-88);
  padding: 0 var(--s-5);
  border-radius: var(--r-round);
  background-color: var(--c-surface);
  border: 1rpx solid var(--c-border);
}
.oq-dot {
  width: var(--sz-18);
  height: var(--sz-18);
  border-radius: var(--r-round);
  background-color: var(--c-warning);
  flex-shrink: 0;
}
.oq-text {
  font-size: var(--f-tip);
  color: var(--c-text-2);
  font-variant-numeric: tabular-nums;
}
</style>
