<template>
  <div class="bs-risk">
    <!-- 风险等级汇总：一行读完，不做三张彩色卡片 -->
    <div class="bs-risk__summary">
      <div class="bs-risk__chip" :class="`bs-risk__chip--${lv.key}`" v-for="lv in levels" :key="lv.key">
        <i class="bs-risk__level" />
        <span class="bs-risk__chip-num">{{ lv.count }}</span>
        <span class="bs-risk__chip-label">{{ lv.label }}</span>
      </div>
      <div class="bs-risk__total">
        在险事件 <b>{{ items.length }}</b> 起
      </div>
    </div>

    <!-- 风险清单 -->
    <div v-if="!items.length" class="bs-risk__empty">暂无在险事件</div>
    <div v-else class="bs-risk__viewport bs-scroll">
      <div
        v-for="item in topItems"
        :key="item.id"
        class="bs-risk__item"
        :class="`bs-risk__item--${item.level}`"
      >
        <i class="bs-risk__dot" />
        <span class="bs-risk__tag">{{ item.category }}</span>
        <span class="bs-risk__title">{{ item.title }}</span>
        <span class="bs-risk__detail">{{ item.detail }}</span>
        <span class="bs-risk__time">{{ item.time ? item.time.slice(5, 16) : "" }}</span>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";

export interface RiskItem {
  id: string;
  /** 风险等级：高危/中危/低危 */
  level: "high" | "mid" | "low";
  /** 风险类别（偏航/离线/超时/超速…） */
  category: string;
  /** 主体（车辆/任务/订单） */
  title: string;
  /** 详情描述 */
  detail: string;
  /** 时间 yyyy-MM-dd HH:mm:ss */
  time?: string;
}

defineOptions({ name: "RiskWarning" });

const props = defineProps<{
  items: RiskItem[];
}>();

const counts = computed(() => {
  const c = { high: 0, mid: 0, low: 0 };
  for (const i of props.items) c[i.level] += 1;
  return c;
});

const levels = computed(() => [
  { key: "high", label: "高危", count: counts.value.high },
  { key: "mid", label: "中危", count: counts.value.mid },
  { key: "low", label: "低危", count: counts.value.low },
]);

// 面板高度只放得下 5 行，第 6 行会被裁掉半截；总数仍按全量统计展示
const topItems = computed(() => props.items.slice(0, 5));
</script>

<style scoped lang="scss">
.bs-risk {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  --risk-high: var(--bs-red);
  --risk-mid: var(--bs-orange);
  --risk-low: var(--bs-blue);

  &__summary {
    display: flex;
    gap: var(--bs-s4);
    align-items: center;
    margin-bottom: var(--bs-s4);
  }

  /* 等级用一个小圆点表达，不给整块描彩边：三块彩框并排会盖过下面的清单 */
  &__chip {
    display: flex;
    gap: var(--bs-s3);
    align-items: center;
    padding: var(--bs-s2) var(--bs-s5) var(--bs-s2) var(--bs-s4);
    background: var(--bs-tint-6);
    border-radius: var(--bs-radius-sm);

    &--high { --risk-c: var(--risk-high); }
    &--mid { --risk-c: var(--risk-mid); }
    &--low { --risk-c: var(--risk-low); }
  }

  &__level {
    flex: none;
    width: 6px;
    height: 6px;
    background: var(--risk-c);
    border-radius: 50%;
  }

  &__chip-num {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-17);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    line-height: 1.2;
    color: var(--bs-text);
  }

  &__chip-label {
    font-size: var(--bs-fs-11);
    color: var(--bs-text-dim);
  }

  &__total {
    margin-left: auto;
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);

    b {
      margin: 0 var(--bs-s1);
      font-family: var(--bs-font-num);
      font-size: var(--bs-fs-15);
      font-weight: 600;
      font-variant-numeric: tabular-nums;
      color: var(--bs-text);
    }
  }

  &__empty {
    display: flex;
    flex: 1;
    align-items: center;
    justify-content: center;
    font-size: var(--bs-fs-13);
    color: var(--bs-text-dim);
    letter-spacing: 0.08em;
  }

  &__viewport {
    flex: 1;
    min-height: 0;
    overflow: hidden;
  }

  &__item {
    display: grid;
    grid-template-columns: 6px 78px minmax(0, 1fr) minmax(0, 1.25fr) 68px;
    gap: var(--bs-s5);
    align-items: center;
    height: 30px;
    padding: 0 var(--bs-s3);
    font-size: var(--bs-fs-13);
    border-bottom: 1px solid var(--bs-hairline);
    border-radius: var(--bs-radius-sm);

    &:last-child { border-bottom: 0; }

    /* 行级染色只给高危，且极淡——提醒存在，不制造焦虑 */
    &--high { background: var(--bs-red-6); }
    &--mid { background: var(--bs-orange-4); }
  }

  &__dot {
    width: 6px;
    height: 6px;
    background: var(--risk-low);
    border-radius: 50%;
  }

  &__item--high &__dot { background: var(--risk-high); }
  &__item--mid &__dot { background: var(--risk-mid); }

  &__tag {
    padding: var(--bs-s1) var(--bs-s3);
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--bs-fs-11);
    line-height: 1.5;
    color: var(--bs-text-chip);
    text-align: center;
    white-space: nowrap;
    background: var(--bs-tint-10);
    border-radius: var(--bs-radius-sm);
  }

  &__title {
    overflow: hidden;
    text-overflow: ellipsis;
    font-family: var(--bs-font-num);
    font-variant-numeric: tabular-nums;
    color: var(--bs-text);
    white-space: nowrap;
  }

  &__detail {
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);
    white-space: nowrap;
  }

  &__time {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    font-variant-numeric: tabular-nums;
    color: var(--bs-text-mute);
    text-align: right;
    white-space: nowrap;
  }
}
</style>
