<template>
  <ul class="bs-legend">
    <li v-for="it in items" :key="it.name" class="bs-legend__row">
      <i class="bs-legend__dot" :class="`bs-legend__dot--${it.tone}`" />
      <span class="bs-legend__name">{{ it.name }}</span>
      <span class="bs-legend__value">{{ it.count }}<em>{{ it.unit }}</em></span>
      <span class="bs-legend__pct">{{ it.pct }}</span>
    </li>
  </ul>
</template>

<script setup lang="ts">
/**
 * 环形图右侧的自绘图例。
 * 不用 ECharts 自带 legend：canvas 里无法给"名称/数值/占比"分别设定字号与对齐，
 * 数值永远对不齐，看起来像没排过版。
 */
export interface PieLegendItem {
  name: string;
  count: number;
  unit: string;
  /** 百分比文本，含 % */
  pct: string;
  /** 与饼图扇区同色的语义档位（cyan / blue / green / warn / gray），色值只在 token 里定义 */
  tone: "cyan" | "blue" | "green" | "warn" | "gray";
}

defineOptions({ name: "PieLegend" });

defineProps<{
  items: PieLegendItem[];
}>();
</script>

<style scoped lang="scss">
.bs-legend {
  position: absolute;
  top: 50%;
  right: 4px;
  display: flex;
  flex-direction: column;
  gap: var(--bs-s7);
  padding: 0;
  margin: 0;
  list-style: none;
  transform: translateY(-50%);

  &__row {
    display: grid;
    grid-template-columns: 6px 62px 54px 46px;
    gap: var(--bs-s4);
    align-items: center;
  }

  &__dot {
    width: var(--bs-s3);
    height: var(--bs-s3);
    border-radius: 50%;

    &--cyan { background: var(--bs-cyan); }
    &--blue { background: var(--bs-blue); }
    &--green { background: var(--bs-green); }
    &--warn { background: var(--bs-yellow); }
    &--gray { background: var(--bs-text-dim); }
  }

  &__name {
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);
    white-space: nowrap;
  }

  &__value {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-15);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    color: var(--bs-text);
    text-align: right;
    white-space: nowrap;

    em {
      margin-left: var(--bs-s1);
      font-size: var(--bs-fs-11);
      font-style: normal;
      font-weight: 400;
      color: var(--bs-text-mute);
    }
  }

  &__pct {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    font-variant-numeric: tabular-nums;
    color: var(--bs-text-mute);
    text-align: right;
  }
}
</style>
