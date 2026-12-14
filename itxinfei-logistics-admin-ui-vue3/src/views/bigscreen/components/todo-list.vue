<template>
  <div class="bs-todo">
    <div v-if="!items.length" class="bs-todo__empty">暂无待处理订单</div>
    <template v-else>
      <div class="bs-todo__head">
        <span>运单号</span>
        <span>发货方</span>
        <span>状态</span>
        <span>下单时间</span>
      </div>
      <div class="bs-todo__viewport bs-scroll">
        <div class="bs-todo__track" :class="{ 'is-scrolling': items.length >= 6 }">
          <div v-for="(item, key) in doubled" :key="`${item.id}-${key}`" class="bs-todo__item">
            <span class="bs-todo__no">{{ item.orderNo }}</span>
            <span class="bs-todo__sender">{{ item.senderName || "未知发货方" }}</span>
            <span
              class="bs-todo__status"
              :class="`bs-todo__status--${statusTone(item.statusText)}`"
            >{{ item.statusText }}</span>
            <span class="bs-todo__time">{{ item.createTime ? item.createTime.slice(5, 16) : "" }}</span>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { PendingOrder } from "@/api/dashboard";

defineOptions({ name: "TodoList" });

const props = defineProps<{
  items: PendingOrder[];
}>();

// 复制一份用于无缝滚动
const doubled = computed(() => [...props.items, ...props.items]);

/** 状态色按语义分组：同一种"在跑"用青色，等待用琥珀，已收用蓝，别全都一个黄 */
const statusTone = (text: string) => {
  if (/运输|派送中|在途/.test(text)) return "run";
  if (/揽收|已揽件|已收货/.test(text)) return "done";
  if (/异常|取消/.test(text)) return "bad";
  return "wait";
};
</script>

<style scoped lang="scss">
.bs-todo {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  &__empty {
    display: flex;
    align-items: center;
    justify-content: center;
    height: 100%;
    font-size: var(--bs-fs-13);
    color: var(--bs-text-dim);
    letter-spacing: 0.08em;
  }

  /* 表头不是装饰：一列数字配一行灰字标签，读起来才像真实台账 */
  &__head {
    display: grid;
    grid-template-columns: 1.4fr 1fr 0.9fr 0.9fr;
    gap: var(--bs-s4);
    padding: 0 var(--bs-s3) var(--bs-s3);
    font-size: var(--bs-fs-11);
    color: var(--bs-text-mute);
    letter-spacing: 0.08em;
    border-bottom: 1px solid var(--bs-hairline);

    > :last-child { text-align: right; }
  }

  &__viewport {
    flex: 1;
    min-height: 0;
    overflow: hidden;
    /* 滚动列表上下切半行时用渐隐收边，视觉上像"还有更多" */
    mask-image: linear-gradient(180deg, transparent 0, #000 var(--bs-s7), #000 calc(100% - var(--bs-s7)), transparent 100%);
  }

  &__track.is-scrolling {
    animation: bs-scroll-up 20s linear infinite;

    &:hover {
      animation-play-state: paused;
    }
  }

  &__item {
    display: grid;
    grid-template-columns: 1.4fr 1fr 0.9fr 0.9fr;
    gap: var(--bs-s4);
    align-items: center;
    height: 33px;
    padding: 0 var(--bs-s3);
    font-size: var(--bs-fs-13);
    border-bottom: 1px solid var(--bs-hairline);
    border-radius: var(--bs-radius-sm);

    &:hover { background: var(--bs-tint-6); }
  }

  &__no {
    overflow: hidden;
    text-overflow: ellipsis;
    font-family: var(--bs-font-num);
    font-variant-numeric: tabular-nums;
    color: var(--bs-text);
    white-space: nowrap;
  }

  &__sender {
    overflow: hidden;
    text-overflow: ellipsis;
    color: var(--bs-text-body);
    white-space: nowrap;
  }

  &__status {
    justify-self: start;
    padding: var(--bs-s1) var(--bs-s4);
    font-size: var(--bs-fs-11);
    line-height: 18px;
    color: var(--bs-text-warn);
    white-space: nowrap;
    background: var(--bs-warn-13);
    border-radius: var(--bs-radius-sm);

    &--run {
      color: var(--bs-text-run);
      background: var(--bs-cyan-12);
    }

    &--done {
      color: var(--bs-text-done);
      background: var(--bs-blue-16);
    }

    &--bad {
      color: var(--bs-text-bad);
      background: var(--bs-red-14);
    }
  }

  &__time {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    font-variant-numeric: tabular-nums;
    color: var(--bs-text-mute);
    text-align: right;
  }
}
</style>
