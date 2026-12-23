<template>
  <ECharts :options="option" width="100%" height="100%" />
</template>

<script setup lang="ts">
import { computed } from "vue";
import type { EChartsOption } from "echarts";
import ECharts from "@/components/ECharts/index.vue";
import type { NameValue } from "@/api/dashboard";

defineOptions({ name: "TaskStatusBar" });

const props = defineProps<{
  items: NameValue[];
}>();

/**
 * 五态配色：前四态是同一条色相带上的进度感（青→蓝→绿→钢灰），
 * 「异常」单独用红——只有它需要被一眼挑出来，其余不该抢注意力。
 */
const COLORS = ["#3ee0f2", "#5b86f5", "#35d39a", "#7d9fc7", "#ff6b78"];
const AXIS_TEXT = "rgba(160, 196, 232, 0.72)";
const FONT = "'Noto Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif";

const option = computed<EChartsOption>(() => {
  const data = props.items ?? [];
  // 横向柱状：yAxis 取类目，反转使首项在顶部
  const names = data.map((d) => d.name);
  const values = data.map((d) => d.value);
  return {
    grid: { top: 12, right: 42, bottom: 4, left: 8, containLabel: true },
    tooltip: {
      trigger: "axis",
      axisPointer: { type: "shadow", shadowStyle: { color: "rgba(122, 180, 255, 0.08)" } },
      backgroundColor: "rgba(8, 20, 44, 0.94)",
      borderColor: "rgba(122, 180, 255, 0.22)",
      borderWidth: 1,
      textStyle: { color: "#e8f2ff", fontSize: 12, fontFamily: FONT },
      formatter: "{b}：{c} 单",
    },
    xAxis: {
      type: "value",
      minInterval: 1,
      splitLine: { lineStyle: { color: "rgba(122, 180, 255, 0.08)" } },
      axisLabel: { color: AXIS_TEXT, fontSize: 11, fontFamily: FONT },
      axisLine: { show: false },
      axisTick: { show: false },
    },
    yAxis: {
      type: "category",
      inverse: true,
      data: names,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: "#c2d8f2", fontSize: 13, margin: 12 },
    },
    series: [
      {
        type: "bar",
        data: values.map((v, i) => ({
          value: v,
          itemStyle: {
            borderRadius: [0, 3, 3, 0],
            color: COLORS[i % COLORS.length],
          },
        })),
        // 轨道底衬：让短柱也有长度参照，不至于只剩一个色点
        showBackground: true,
        backgroundStyle: { color: "rgba(122, 180, 255, 0.06)", borderRadius: 3 },
        barWidth: "42%",
        label: {
          show: true,
          position: "right",
          distance: 8,
          color: "#a8c2de",
          fontSize: 12,
          fontFamily: FONT,
        },
      },
    ],
  };
});
</script>
