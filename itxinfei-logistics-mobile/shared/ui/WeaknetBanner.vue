<template>
  <!-- 弱网横幅：仅在弱网时出现；承载「暂存本地」与容量告警两种语义，不叠加装饰动效 -->
  <view v-if="weaknet" class="wn-banner" :class="{ 'wn-banner--over': overCapacity }" role="status">
    <text class="wn-text">{{ text }}</text>
    <text v-if="syncing" class="wn-sub">正在同步…</text>
  </view>
</template>

<script setup lang="ts">
// 《110》§2.4 弱网提示：常驻展示而非 toast，避免操作员在弱网下误以为操作丢失
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    /** 是否处于弱网/断网 */
    weaknet?: boolean
    /** 待同步条数 */
    pendingCount?: number
    /** 磁盘占用超 50MB 阈值 */
    overCapacity?: boolean
    /** 正在同步 */
    syncing?: boolean
  }>(),
  { weaknet: false, pendingCount: 0, overCapacity: false, syncing: false },
)

const text = computed(() => {
  if (props.overCapacity) return '离线数据已到容量上限，请尽快连接网络同步'
  return `网络不稳定，操作暂存本地（待同步 ${props.pendingCount} 条）`
})
</script>

<style lang="scss" scoped>
.wn-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--s-3);
  padding: var(--s-3) var(--s-4);
  background-color: var(--c-warning-light);
  color: var(--c-text-2);
}
.wn-banner--over {
  background-color: var(--c-error-light);
  color: var(--c-error);
}
.wn-text { font-size: var(--f-tip); line-height: var(--lh-body); }
.wn-sub { font-size: var(--f-tip); color: var(--c-text-3); flex-shrink: 0; }
</style>
