<template>
  <view class="status-block" role="status" aria-live="polite">
    <view v-if="state === 'loading'" class="sb-row">
      <u-loading-icon mode="circle" size="22" :text="loadingText" />
    </view>
    <view v-else-if="state === 'fail'" class="sb-col">
      <text class="sb-msg t-body" role="alert">{{ message || '数据暂不可用' }}</text>
      <u-button size="mini" :plain="true" text="重试" @click="emit('retry')" />
    </view>
    <!-- 空态只给插画 + 文案；"重试"是失败态语义，空数据不挂（DESIGN.md §11 五态） -->
    <view v-else-if="state === 'empty'" class="sb-col">
      <u-empty
        icon="/static/brand/empty.png"
        :width="240"
        :height="240"
        :text="emptyText || '暂无数据'"
        text-color="var(--c-text-3)"
        text-size="24"
      />
    </view>
    <view v-else-if="state === 'nomore'" class="sb-row">
      <text class="t-tip">没有更多了</text>
    </view>
    <slot v-else />
  </view>
</template>

<script setup>
// 三态统一出口：加载中 / 失败（带重试与可诊断文案）/ 空 / 加载更多 / 正常。
// state 来自 shared/request/safe.js 的 requestSafe，页面不再把失败伪装成 0 / null / --。
defineProps({
  state: { type: String, default: 'success' },
  message: { type: String, default: '' },
  loadingText: { type: String, default: '加载中…' },
  emptyText: { type: String, default: '暂无数据' },
})
const emit = defineEmits(['retry'])
</script>

<style lang="scss" scoped>
/* 正常态（default slot 放列表/卡片）不再被内缩：padding 只给状态提示，
   否则卡片会被 .page 的 16rpx + 这里的 16rpx 叠成 32rpx，与全站卡片边距不一致 */
.status-block { padding: 0; }
.sb-row { display: flex; justify-content: center; align-items: center; padding: var(--s-8) var(--s-4); }
.sb-col { display: flex; flex-direction: column; align-items: center; gap: var(--s-4); padding: var(--s-8) var(--s-4); }
.sb-msg { color: var(--c-text-3); }
</style>
