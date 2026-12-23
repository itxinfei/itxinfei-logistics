<template>
  <ECharts :options="option" width="100%" height="100%" />
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { EChartsOption } from "echarts";
import ECharts from "@/components/ECharts/index.vue";
import type { LineVolume } from "@/api/dashboard";

defineOptions({ name: "LineVolumeChart" });

const props = defineProps<{
  items: LineVolume[];
}>();

const AXIS_TEXT = "rgba(160, 196, 232, 0.72)";
const FONT = "'Noto Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif";

const option = computed<EChartsOption>(() => {
  // y 轴类目倒序，使任务量第 1 名显示在最上方
  const names = props.items.map((i) => i.name).reverse();
  const values = props.items.map((i) => i.taskCount ?? 0).reverse();

  return {
    grid: { top: 6, right: 44, bottom: 4, left: 4, containLabel: true },
    tooltip: {
      trigger: "axis",
      axisPointer: { type: "shadow", shadowStyle: { color: "rgba(122, 180, 255, 0.08)" } },
      backgroundColor: "rgba(8, 20, 44, 0.94)",
      borderColor: "rgba(122, 180, 255, 0.22)",
      borderWidth: 1,
      textStyle: { color: "#e8f2ff", fontSize: 12, fontFamily: FONT },
      formatter: (params: unknown) => {
        const p = (params as Array<{ name: string; value: number }>)[0];
        return `${p.name}<br/>运输任务：<b>${p.value}</b> 个`;
      },
    },
    xAxis: {
      type: "value",
      minInterval: 1,
      splitLine: { lineStyle: { color: "rgba(122, 180, 255, 0.08)" } },
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: AXIS_TEXT, fontSize: 11, fontFamily: FONT },
    },
    yAxis: {
      type: "category",
      data: names,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: {
        // TOP8 八行必须全显示：默认 interval:auto 会隔项抽标签，看起来像只剩三条
        interval: 0,
        color: "#a8c2de",
        fontSize: 11,
        lineHeight: 13,
        margin: 10,
        width: 148,
        overflow: "truncate",
      },
    },
    series: [
      {
        type: "bar",
        data: values,
        barMaxWidth: 8,
        itemStyle: {
          borderRadius: [0, 3, 3, 0],
          // 单向渐变：靠近轴原点是低饱和，末端才亮，读方向也读大小
          color: {
            type: "linear",
            x: 0, y: 0, x2: 1, y2: 0,
            colorStops: [
              { offset: 0, color: "rgba(62, 224, 242, 0.32)" },
              { offset: 1, color: "#3ee0f2" },
            ],
          },
        },
        showBackground: true,
        backgroundStyle: { color: "rgba(122, 180, 255, 0.05)", borderRadius: 3 },
        label: {
          show: true,
          position: "right",
          distance: 8,
          color: "#c2d8f2",
          fontSize: 12,
          fontFamily: FONT,
        },
      },
    ],
  };
});
</script>
