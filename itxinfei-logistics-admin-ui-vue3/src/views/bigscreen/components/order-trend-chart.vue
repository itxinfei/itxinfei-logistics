<template>
  <ECharts :options="option" width="100%" height="100%" />
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { EChartsOption } from "echarts";
import ECharts from "@/components/ECharts/index.vue";
import type { OrderTrendPoint } from "@/api/dashboard";

defineOptions({ name: "OrderTrendChart" });

const props = defineProps<{
  points: OrderTrendPoint[];
}>();

/** canvas 里不认 CSS 变量，颜色与字体必须在 option 里写实值 */
const COLOR_ORDER = "#3ee0f2";
const COLOR_DONE = "#35d39a";
const AXIS_TEXT = "rgba(160, 196, 232, 0.72)";
const SPLIT_LINE = "rgba(122, 180, 255, 0.08)";
const FONT = "'Noto Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif";

const gradient = (from: string, to: string) => ({
  type: "linear" as const,
  x: 0,
  y: 0,
  x2: 0,
  y2: 1,
  colorStops: [
    { offset: 0, color: from },
    { offset: 1, color: to },
  ],
});

const option = computed<EChartsOption>(() => {
  const dates = props.points.map((p) => p.date.slice(5));
  const orders = props.points.map((p) => p.orderCount ?? 0);
  const completed = props.points.map((p) => p.completedCount ?? 0);

  return {
    grid: { top: 36, right: 16, bottom: 24, left: 34 },
    tooltip: {
      trigger: "axis",
      backgroundColor: "rgba(8, 20, 44, 0.94)",
      borderColor: "rgba(122, 180, 255, 0.22)",
      borderWidth: 1,
      padding: [8, 12],
      textStyle: { color: "#e8f2ff", fontSize: 12, fontFamily: FONT },
      axisPointer: { type: "line", lineStyle: { color: "rgba(62, 224, 242, 0.4)" } },
    },
    legend: {
      top: 2,
      right: 4,
      itemWidth: 8,
      itemHeight: 8,
      itemGap: 16,
      icon: "circle",
      textStyle: { color: "#8ba6c4", fontSize: 12 },
      data: ["下单量", "签收量"],
    },
    xAxis: {
      type: "category",
      boundaryGap: false,
      data: dates,
      axisLine: { lineStyle: { color: "rgba(122, 180, 255, 0.16)" } },
      axisTick: { show: false },
      axisLabel: { color: AXIS_TEXT, fontSize: 12, fontFamily: FONT, margin: 10 },
    },
    yAxis: {
      type: "value",
      minInterval: 1,
      splitNumber: 3,
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: { lineStyle: { color: SPLIT_LINE } },
      axisLabel: { color: AXIS_TEXT, fontSize: 12, fontFamily: FONT, margin: 10 },
    },
    series: [
      {
        name: "下单量",
        type: "line",
        smooth: 0.32,
        showSymbol: false,
        symbol: "circle",
        symbolSize: 5,
        // 悬停才出现点，静止时不铺一串圆点
        emphasis: { scale: 1.4, itemStyle: { color: COLOR_ORDER, borderColor: "#08142c", borderWidth: 2 } },
        data: orders,
        lineStyle: { width: 2, color: COLOR_ORDER, shadowColor: "rgba(62, 224, 242, 0.35)", shadowBlur: 8, shadowOffsetY: 3 },
        itemStyle: { color: COLOR_ORDER },
        areaStyle: { color: gradient("rgba(62, 224, 242, 0.22)", "rgba(62, 224, 242, 0.01)") },
      },
      {
        name: "签收量",
        type: "line",
        smooth: 0.32,
        showSymbol: false,
        symbol: "circle",
        symbolSize: 5,
        emphasis: { scale: 1.4, itemStyle: { color: COLOR_DONE, borderColor: "#08142c", borderWidth: 2 } },
        data: completed,
        lineStyle: { width: 2, color: COLOR_DONE },
        itemStyle: { color: COLOR_DONE },
        areaStyle: { color: gradient("rgba(53, 211, 154, 0.16)", "rgba(53, 211, 154, 0.01)") },
      },
    ],
  };
});
</script>
