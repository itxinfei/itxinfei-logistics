<template>
  <div class="bs-pie">
    <ECharts :options="option" width="100%" height="100%" />
    <div class="bs-pie__center">
      <div class="bs-pie__total">{{ total }}</div>
      <div class="bs-pie__hint">订单总数</div>
    </div>
    <PieLegend :items="legend" />
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { EChartsOption } from "echarts";
import ECharts from "@/components/ECharts/index.vue";
import PieLegend from "./pie-legend.vue";

defineOptions({ name: "OrderStatusPie" });

const props = defineProps<{
  /** 待处理订单数（状态 1-5） */
  pending: number;
  /** 运输中订单数（状态 6-9） */
  inTransit: number;
  /** 已签收订单数（状态 10） */
  completed: number;
}>();

const total = computed(() => props.pending + props.inTransit + props.completed);

const pct = (v: number) => (total.value ? `${((v / total.value) * 100).toFixed(1)}%` : "0.0%");

const legend = computed(() => [
  { name: "待处理", count: props.pending, unit: "单", pct: pct(props.pending), tone: "warn" as const },
  { name: "运输中", count: props.inTransit, unit: "单", pct: pct(props.inTransit), tone: "cyan" as const },
  { name: "已签收", count: props.completed, unit: "单", pct: pct(props.completed), tone: "green" as const },
]);

const option = computed<EChartsOption>(() => ({
  tooltip: {
    trigger: "item",
    backgroundColor: "rgba(8, 20, 44, 0.94)",
    borderColor: "rgba(122, 180, 255, 0.22)",
    borderWidth: 1,
    padding: [8, 12],
    textStyle: { color: "#e8f2ff", fontSize: 12 },
    formatter: "{b}：{c} 单（{d}%）",
  },
  series: [
    {
      type: "pie",
      radius: ["46%", "70%"],
      center: ["30%", "50%"],
      avoidLabelOverlap: true,
      padAngle: 2,
      itemStyle: {
        // 环与环之间留一道背景色缝，形成克制的分隔而不是发光描边
        borderColor: "rgba(8, 20, 44, 0.9)",
        borderWidth: 2,
        borderRadius: 4,
      },
      label: { show: false },
      labelLine: { show: false },
      emphasis: {
        scale: true,
        scaleSize: 4,
        label: { show: false },
      },
      data: [
        { value: props.pending, name: "待处理", itemStyle: { color: "#f2bf5c" } },
        { value: props.inTransit, name: "运输中", itemStyle: { color: "#3ee0f2" } },
        { value: props.completed, name: "已签收", itemStyle: { color: "#35d39a" } },
      ],
    },
  ],
}));
</script>

<style scoped lang="scss">
.bs-pie {
  position: relative;
  width: 100%;
  height: 100%;

  &__center {
    position: absolute;
    top: 50%;
    left: 30%;
    width: 96px;
    text-align: center;
    pointer-events: none;
    transform: translate(-50%, -50%);
  }

  &__total {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-25);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    line-height: 1.1;
    color: var(--bs-text-num);
  }

  &__hint {
    margin-top: var(--bs-s2);
    font-size: var(--bs-fs-11);
    color: var(--bs-text-mute);
    letter-spacing: 0.1em;
  }
}
</style>
