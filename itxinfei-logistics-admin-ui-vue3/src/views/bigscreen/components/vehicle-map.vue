<template>
  <div class="bs-map">
    <ECharts :options="option" width="100%" height="100%" />
    <div v-if="!hasAnyData" class="bs-map__empty">暂无车辆与网点定位数据</div>
    <!-- 图例放面板内左下角：地图上的点太密，靠标签解释会互相压，图例一眼就能对的 -->
    <div v-else class="bs-map__legend">
      <span v-for="l in LEGEND" :key="l.name" class="bs-map__lg">
        <i class="bs-map__lg-dot" :class="`bs-map__lg-dot--${l.key}`" />
        {{ l.name }}
      </span>
    </div>
  </div>
</template>

<script setup lang="ts">
// echarts/core 是模块单例：此处 registerMap 与全局 ECharts 组件共享同一份注册表，
// 必须在组件模块求值阶段（早于子组件 mounted）完成注册。
import * as echarts from "echarts/core";
import { HeatmapChart, ScatterChart } from "echarts/charts";
import chinaGeoJSON from "../assets/chinaGeoJSON.json";
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import type { EChartsOption } from "echarts";
import ECharts from "@/components/ECharts/index.vue";
import type { LocationRecordItem } from "@/api/trace";
import DensityAPI from "@/api/density";

echarts.registerMap("china", chinaGeoJSON as never);
// 热力图（在途车辆密度）+ 网点散点需按需注册，复用 echarts/core 单例
echarts.use([HeatmapChart, ScatterChart]);

defineOptions({ name: "VehicleMap" });

export interface OrgPoint {
  name: string;
  /** [经度, 纬度] */
  value: [number, number];
  /** 组织类型：1分公司 2一级转运 3二级转运 4网点 */
  orgType: number;
  /** 上级机构坐标（用于绘制机构网络流向线） */
  parent?: [number, number];
}

const props = defineProps<{
  locations: LocationRecordItem[];
  orgs?: OrgPoint[];
}>();

interface VehiclePoint {
  name: string;
  value: [number, number];
  driver?: string;
  time?: string;
}

// 后端按入库时间倒序，同一车辆首次出现即最新一条；坐标为 BD09，城市级展示不做纠偏
const vehiclePoints = computed<VehiclePoint[]>(() => {
  const seen = new Set<string>();
  const result: VehiclePoint[] = [];
  for (const item of props.locations) {
    if (!item.businessId || seen.has(item.businessId)) {
      continue;
    }
    const lng = Number(item.longitude);
    const lat = Number(item.latitude);
    if (!Number.isFinite(lng) || !Number.isFinite(lat)) {
      continue;
    }
    seen.add(item.businessId);
    result.push({
      name: item.licensePlate || `车辆${item.businessId}`,
      value: [lng, lat],
      driver: item.name,
      time: item.reportTime || item.createTime,
    });
  }
  return result;
});

/**
 * 在途车辆密度热力：调后端聚合（卡 A-4 /《92》§SPEC-4.1），不再前端分桶。
 *
 * TRUCK 维度取「每辆车最新一条定位」按网格计数，gridSize=1.0° 与改造前的
 * 前端分桶视觉口径一致；全国视角不传 bbox。服务端缓存 TTL 60s，
 * 这里按大屏刷新节奏轮询，失败静默保留上一次结果（无人值守）。
 */
const HEAT_TYPE = "TRUCK" as const;
const HEAT_GRID_SIZE = 1.0;
const HEAT_REFRESH_MS = Number(import.meta.env.VITE_BIGSCREEN_REFRESH_INTERVAL_MS || 30_000);

const heatPoints = ref<[number, number, number][]>([]);
const heatLoading = ref(false);

const loadHeat = async () => {
  // 上一轮还没回来就跳过，避免轮询堆积
  if (heatLoading.value) return;
  heatLoading.value = true;
  try {
    const rows = await DensityAPI.heatmap({ type: HEAT_TYPE, gridSize: HEAT_GRID_SIZE });
    heatPoints.value = (rows ?? [])
      .map((p) => [Number(p.lng), Number(p.lat), Number(p.count ?? 0)] as [number, number, number])
      .filter((p) => Number.isFinite(p[0]) && Number.isFinite(p[1]));
  } catch {
    // 大屏无人值守：保持上一次成功的热力
  } finally {
    heatLoading.value = false;
  }
};

let heatTimer: ReturnType<typeof setInterval> | null = null;

onMounted(() => {
  loadHeat();
  heatTimer = setInterval(loadHeat, HEAT_REFRESH_MS);
});

onBeforeUnmount(() => {
  if (heatTimer) clearInterval(heatTimer);
});

const heatMax = computed(() => Math.max(1, ...heatPoints.value.map((p) => p[2])));

const ORG_COLORS: Record<number, string> = {
  1: "#3ee0f2",
  2: "#5b86f5",
  3: "#35d39a",
  4: "#8ba6c4",
};
const ORG_SIZE: Record<number, number> = { 1: 15, 2: 11, 3: 8, 4: 6 };

/** 与 ORG_COLORS 同源，只在这里声明一份给人看的文案 */
const LEGEND = [
  { key: "org1", name: "分公司" },
  { key: "org2", name: "一级转运" },
  { key: "org3", name: "二级转运" },
  { key: "org4", name: "末端网点" },
  { key: "vehicle", name: "在途车辆" },
];

const orgPoints = computed(() =>
  (props.orgs ?? [])
    .filter((o) => Number.isFinite(o.value[0]) && Number.isFinite(o.value[1]))
    .map((o) => ({
      name: o.name,
      value: o.value,
      symbolSize: ORG_SIZE[o.orgType] ?? 7,
      itemStyle: { color: ORG_COLORS[o.orgType] ?? "#9fdfff" },
      // 点太密，直接在图上写机构名会压成一团，改为面板内图例说明
      label: { show: false },
    })),
);

const orgLines = computed(() =>
  (props.orgs ?? [])
    .filter(
      (o) =>
        o.parent &&
        Number.isFinite(o.parent[0]) &&
        Number.isFinite(o.parent[1]) &&
        Number.isFinite(o.value[0]) &&
        Number.isFinite(o.value[1]),
    )
    .map((o) => ({ coords: [o.parent as [number, number], o.value] })),
);

const hasAnyData = computed(() => vehiclePoints.value.length > 0 || orgPoints.value.length > 0);

const option = computed<EChartsOption>(() => ({
  tooltip: {
    trigger: "item",
    backgroundColor: "rgba(8, 20, 44, 0.94)",
    borderColor: "rgba(122, 180, 255, 0.22)",
    borderWidth: 1,
    padding: [8, 12],
    textStyle: { color: "#e8f2ff", fontSize: 12 },
    formatter: (params: unknown) => {
      const p = params as { seriesType?: string; data?: { name?: string; value?: unknown; driver?: string; time?: string } };
      if (p.seriesType === "lines") {
        return "机构网络流向";
      }
      const d = p.data;
      if (!d) return "";
      if (p.seriesType === "effectScatter") {
        const lines = [
          `<b>${d.name ?? ""}</b>`,
          d.driver ? `司机：${d.driver}` : "",
          d.time ? `上报：${d.time}` : "",
          d.value && Array.isArray(d.value)
            ? `坐标：${(d.value as number[])[0].toFixed(4)}, ${(d.value as number[])[1].toFixed(4)}`
            : "",
        ];
        return lines.filter(Boolean).join("<br/>");
      }
      return `<b>${d.name ?? ""}</b>`;
    },
  },
  visualMap: {
    show: false,
    min: 0,
    max: heatMax.value,
    seriesIndex: 0,
    inRange: {
      // 热力只做薄底，不能盖住网点与车辆：最高档也要留出可读的透明度
      color: ["rgba(36, 96, 200, 0.04)", "rgba(62, 224, 242, 0.13)", "rgba(255, 154, 92, 0.22)"],
    },
    calculable: false,
  },
  geo: {
    map: "china",
    aspectScale: 0.85,
    layoutCenter: ["50%", "54%"],
    // 地图要撑满面板，98% 会四周留一大圈空，联调口径按 130% 收敛
    layoutSize: "130%",
    roam: true,
    label: { show: false },
    itemStyle: {
      // 省域用低饱和深蓝石板，边界一道细冷光：地图是「底」不是图形主角
      areaColor: {
        type: "linear",
        x: 0,
        y: 0,
        x2: 0,
        y2: 1,
        colorStops: [
          { offset: 0, color: "rgba(18, 40, 82, 0.82)" },
          { offset: 1, color: "rgba(8, 22, 50, 0.88)" },
        ],
      },
      borderColor: "rgba(104, 158, 232, 0.42)",
      borderWidth: 1,
      shadowColor: "rgba(20, 64, 130, 0.35)",
      shadowBlur: 14,
      shadowOffsetY: 4,
    },
    emphasis: {
      label: { show: false },
      itemStyle: { areaColor: "rgba(42, 96, 176, 0.62)" },
    },
  },
  series: [
    {
      name: "在途密度",
      type: "heatmap",
      coordinateSystem: "geo",
      zlevel: 0,
      pointSize: 10,
      blurSize: 15,
      data: heatPoints.value,
    },
    {
      name: "机构网络",
      type: "lines",
      coordinateSystem: "geo",
      zlevel: 1,
      effect: {
        show: true,
        period: 6,
        trailLength: 0.3,
        symbol: "arrow",
        symbolSize: 4,
        color: "rgba(140, 210, 255, 0.75)",
      },
      lineStyle: {
        color: "rgba(62, 224, 242, 0.3)",
        width: 1,
        opacity: 0.5,
        curveness: 0.28,
      },
      data: orgLines.value,
    },
    {
      name: "机构网点",
      type: "scatter",
      coordinateSystem: "geo",
      zlevel: 2,
      symbol: "circle",
      itemStyle: { borderColor: "rgba(4, 14, 34, 0.9)", borderWidth: 1.5 },
      label: {
        show: false,
        position: "top",
        distance: 5,
        color: "#dff3ff",
        fontSize: 11,
        fontWeight: 600,
        textBorderColor: "rgba(2,12,38,0.9)",
        textBorderWidth: 3,
        formatter: "{b}",
      },
      emphasis: { label: { show: true } },
      data: orgPoints.value,
    },
    {
      name: "在途车辆",
      type: "effectScatter",
      coordinateSystem: "geo",
      zlevel: 3,
      showEffectOn: "render",
      // 波纹只做极轻的呼吸，周期拉长、圈数减少，避免整张图像在闪
      rippleEffect: { period: 5, brushType: "stroke", scale: 1.8, number: 2 },
      symbolSize: 6.5,
      itemStyle: {
        color: "#ff9a5c",
        borderColor: "rgba(255, 246, 236, 0.9)",
        borderWidth: 1,
      },
      emphasis: {
        label: {
          show: true,
          position: "right",
          color: "#fff",
          fontSize: 12,
          formatter: "{b}",
        },
      },
      data: vehiclePoints.value,
    },
  ],
}));
</script>

<style scoped lang="scss">
.bs-map {
  position: relative;
  width: 100%;
  height: 100%;

  &__empty {
    position: absolute;
    top: 50%;
    left: 50%;
    font-size: var(--bs-fs-14);
    color: var(--bs-text-dim);
    letter-spacing: 0.06em;
    pointer-events: none;
    transform: translate(-50%, -50%);
  }

  &__legend {
    position: absolute;
    bottom: 2px;
    left: 4px;
    display: flex;
    gap: var(--bs-s8);
    align-items: center;
    pointer-events: none;
  }

  &__lg {
    display: flex;
    gap: var(--bs-s3);
    align-items: center;
    font-size: var(--bs-fs-11);
    color: var(--bs-text-mute);
    white-space: nowrap;
  }

  &__lg-dot {
    flex: none;
    border-radius: 50%;

    &--org1 {
      width: var(--bs-s5);
      height: var(--bs-s5);
      background: var(--bs-cyan);
    }

    &--org2 {
      width: var(--bs-s4);
      height: var(--bs-s4);
      background: var(--bs-blue);
    }

    &--org3 {
      width: var(--bs-s3);
      height: var(--bs-s3);
      background: var(--bs-green);
    }

    &--org4 {
      width: var(--bs-s3);
      height: var(--bs-s3);
      background: var(--bs-text-dim);
    }

    &--vehicle {
      width: var(--bs-s3);
      height: var(--bs-s3);
      background: var(--bs-orange);
    }
  }
}
</style>
