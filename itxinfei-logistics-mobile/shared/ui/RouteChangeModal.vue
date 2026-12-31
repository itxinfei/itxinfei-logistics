<template>
  <!-- 改道弹窗（M3《113》§SPEC-3.2.1）：司机端断线补发与到达提醒共用同一组件 -->
  <view v-if="visible" class="rc-mask" @click="onMask">
    <view class="rc-panel" role="dialog" aria-modal="true" @click.stop>
      <view class="rc-head">
        <text class="rc-title t-sub">路线已自动优化</text>
        <text class="rc-plan t-aux">排线 {{ planLabel }}</text>
      </view>

      <view class="rc-body">
        <view v-if="hasDistance || hasTime" class="rc-stats">
          <view v-if="hasDistance" class="rc-stat">
            <view class="rc-num-wrap">
              <text class="rc-num">{{ distanceText }}</text>
              <text class="rc-unit t-aux">km</text>
            </view>
            <text class="rc-label t-tip">节省距离</text>
          </view>
          <view v-if="hasTime" class="rc-stat">
            <view class="rc-num-wrap">
              <text class="rc-num">{{ timeText }}</text>
              <text class="rc-unit t-aux">min</text>
            </view>
            <text class="rc-label t-tip">节省时间</text>
          </view>
        </view>
        <text v-else class="rc-fallback t-body">已按更优顺序调整，请按新路线执行</text>
        <text v-if="notice && notice.effectiveTime" class="rc-time t-tip">生效时间 {{ notice.effectiveTime }}</text>
      </view>

      <view class="rc-actions">
        <u-button type="primary" text="查看新路线" @click="onView" />
        <u-button :plain="true" text="稍后处理" @click="onLater" />
      </view>
    </view>
  </view>
</template>

<script setup>
import { computed } from 'vue'

/**
 * 改道摘要弹窗（M3《113》§SPEC-3.2.1）。
 *
 * 数据来自后端 Redis 待推箱 lastRouteUpdate:{driverId}（7 天），
 * 由首页 onShow 与消息中心按需拉取；这里只负责渲染与两个动作派发：
 *   - 查看新路线：父级跳转在途任务/最新顺序；
 *   - 稍后处理：父级记本地已展示标记，本次不再自动弹出（未读站内信仍在消息中心）。
 * 「防重复弹出」由父级的 routeChangeShown 标记负责，本组件不持久化。
 */
const props = defineProps({
  visible: { type: Boolean, default: false },
  notice: { type: Object, default: null },
})
const emit = defineEmits(['view', 'later'])

function num(v) {
  const n = Number(v)
  return Number.isFinite(n) ? n : null
}

const planLabel = computed(() => {
  const n = props.notice
  if (!n) return '—'
  return n.planNo || n.routePlanId || '—'
})

const distance = computed(() => {
  const n = num(props.notice?.distanceReductionKm)
  // 只有正数才有展示意义：后端约定 null/负数表示新路线不更短
  return n != null && n > 0 ? Math.round(n * 100) / 100 : null
})
const minutes = computed(() => {
  const n = num(props.notice?.timeReductionMinutes)
  return n != null && n > 0 ? Math.round(n * 100) / 100 : null
})
const hasDistance = computed(() => distance.value != null)
const hasTime = computed(() => minutes.value != null)
const distanceText = computed(() => (distance.value == null ? '' : String(distance.value)))
const timeText = computed(() => (minutes.value == null ? '' : String(minutes.value)))

function onView() {
  emit('view')
}
function onLater() {
  emit('later')
}
// 点遮罩等同「稍后处理」：不强制司机立刻看，但消息仍留在消息中心
function onMask() {
  emit('later')
}
</script>

<style lang="scss" scoped>
.rc-mask {
  position: fixed;
  inset: 0;
  z-index: var(--z-modal);
  background: var(--c-mask);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--s-8);
  box-sizing: border-box;
}
.rc-panel {
  width: 100%;
  max-width: 640rpx;
  background: var(--c-surface);
  border-radius: var(--r-lg);
  box-shadow: var(--shadow-float);
  padding: var(--s-6);
  box-sizing: border-box;
  animation: rc-rise var(--dur-slow) var(--ease-out);
}
@keyframes rc-rise {
  from { opacity: 0; transform: translateY(var(--s-8)); }
  to { opacity: 1; transform: translateY(0); }
}
@media (prefers-reduced-motion: reduce) {
  .rc-panel { animation: none; }
}

.rc-head {
  display: flex;
  flex-direction: column;
  gap: var(--s-1);
}
.rc-title { color: var(--c-text-1); }

.rc-body {
  margin-top: var(--s-5);
  display: flex;
  flex-direction: column;
  gap: var(--s-3);
}
.rc-stats {
  display: flex;
  gap: var(--s-3);
}
.rc-stat {
  flex: 1 1 0;
  min-width: 0;
  background: var(--c-fill-1);
  border-radius: var(--r-md);
  padding: var(--s-4);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--s-1);
}
.rc-num-wrap {
  display: flex;
  align-items: baseline;
  gap: var(--s-1);
}
.rc-num {
  font-size: var(--f-hero);
  font-weight: var(--fw-semibold);
  line-height: var(--lh-tight);
  color: var(--c-primary);
  font-variant-numeric: tabular-nums;
}
.rc-unit { color: var(--c-text-3); }
.rc-label { text-align: center; }
.rc-fallback { color: var(--c-text-2); }
.rc-time { text-align: center; }

.rc-actions {
  margin-top: var(--s-6);
  display: flex;
  gap: var(--s-3);
}
.rc-actions .u-button {
  flex: 1 1 0;
  min-width: 0;
}
</style>
