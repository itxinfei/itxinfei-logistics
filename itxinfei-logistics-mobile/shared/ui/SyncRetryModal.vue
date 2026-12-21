<template>
  <!-- 同步失败人工上报弹层：第 4 次自动重试仍失败时弹出，由页面决定 visible -->
  <view v-if="visible" class="sr-mask">
    <view class="sr-card" role="dialog" aria-modal="true">
      <text class="sr-title">同步失败需人工上报</text>
      <text class="sr-body">
        有 {{ count }} 条离线操作多次同步未成功，数据仍保留在本机。请检查网络后重试，或联系管理员协助上报。
      </text>
      <!-- 不用 uview 的 u-button：shared 目录在各端 easycom 作用域之外，统一自绘 -->
      <view class="sr-actions">
        <view class="sr-btn sr-btn--primary" @click="emit('manual-report')">手动上报</view>
        <view class="sr-btn sr-btn--plain" @click="emit('close')">稍后</view>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
// 《110》§2.4.2：第 4 次失败停止自动重试，转站内信 + 本弹窗；站内信由调用方负责
withDefaults(defineProps<{ visible?: boolean; count?: number }>(), { visible: false, count: 0 })
const emit = defineEmits<{ (e: 'close'): void; (e: 'manual-report'): void }>()
</script>

<style lang="scss" scoped>
.sr-mask {
  position: fixed;
  inset: 0;
  z-index: var(--z-modal);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--s-8);
  background-color: var(--c-mask);
}
.sr-card {
  width: 100%;
  max-width: var(--sz-620);
  padding: var(--s-6);
  border-radius: var(--r-lg);
  background-color: var(--c-surface);
  box-shadow: var(--shadow-float);
  display: flex;
  flex-direction: column;
  gap: var(--s-4);
}
.sr-title {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
  line-height: var(--lh-tight);
}
.sr-body {
  font-size: var(--f-body);
  color: var(--c-text-2);
  line-height: var(--lh-body);
}
.sr-actions {
  display: flex;
  gap: var(--s-3);
  margin-top: var(--s-2);
}
/* 自绘按钮：热区高度 88rpx（=44px），按压下沉走令牌 */
.sr-btn {
  flex: 1;
  min-height: var(--sz-88);
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: var(--r-md);
  font-size: var(--f-sub);
  transition: transform 100ms var(--ease-out);
}
.sr-btn:active { transform: scale(var(--tap-scale)); }
.sr-btn--primary {
  background-color: var(--c-primary);
  color: var(--c-on-primary);
}
.sr-btn--plain {
  background-color: var(--c-fill-1);
  color: var(--c-text-2);
}
</style>
