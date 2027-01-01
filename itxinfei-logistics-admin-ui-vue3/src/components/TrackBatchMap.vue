<script setup lang="ts">
/**
 * 多车批量轨迹回放地图组件（C15 MON-01）
 *
 * 基于 ECharts geo 架构改造自 trajectory-replay.vue，支持多车同时回放：
 * - 每辆车独立颜色 + 独立 lines/scatter/effectScatter series 组
 * - 统一时间轴（所有车辆共享 playback index，按各自点数独立推进）
 * - 车辆图例显示车牌号 + 当前位置高亮
 *
 * 坐标：用后端返回的 bd09Lng/bd09Lat（百度坐标系），geo 组件直接吃。
 */
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import * as echarts from "echarts";
import chinaGeo from "@/views/bigscreen/assets/chinaGeoJSON.json";
import type { LocationRecordItem } from "@/api/trace";
import { loadFences } from "@/components/FenceLayer/fence-data";
import { fencePaint } from "@/utils/map/tokens";
import { wgs84ToBd09 } from "@/utils/baidu-map";

/** 轨迹点（与 LocationRecordItem 子集对齐） */
export interface TrailPoint {
  lng: number;
  lat: number;
  time?: string;
  speed?: number;
  bizId?: string;
}

/** 多车轨迹输入：businessId → 轨迹点数组 */
interface Props {
  trails: Record<string, LocationRecordItem[]>;
  /** businessId → 显示标签（车牌号/车辆简称），缺省用 businessId 前 8 位 */
  vehicleLabels?: Record<string, string>;
}
const props = withDefaults(defineProps<Props>(), { vehicleLabels: () => ({}) });

const echartsEl = ref<HTMLDivElement | null>(null);
let chart: echarts.ECharts | null = null;
const playing = ref(false);
const currentIndex = ref(0);
const speed = ref(3);
const timer = ref<number | null>(null);

/** 机构电子围栏（M5）：ECharts geo 无覆盖物概念，围栏以闭合折线系列表达 */
const fenceCount = ref(0);
const fences = ref<Awaited<ReturnType<typeof loadFences>>>([]);

onMounted(async () => {
  try {
    // 回放页固定全国视角，直接全量拉取；失败静默降级为「不显示围栏」，不影响轨迹主流程
    const items = await loadFences("agency", {});
    fences.value = items;
    fenceCount.value = items.length;
  } catch {
    fences.value = [];
    fenceCount.value = 0;
  }
});

const SPEEDS = [1, 2, 3, 5, 8] as const;
const STEP_BASE = 220; // ms

/** 固定 10 色色板，超过循环复用 */
const PALETTE = [
  "#3b82f6", "#10b981", "#f59e0b", "#ef4444", "#8b5cf6",
  "#06b6d4", "#84cc16", "#f43f5e", "#6366f1", "#14b8a6",
];

// 组件实例级颜色缓存（每个 TrackBatchMap 独立分配）
const colorCache = new Map<string, string>();

/** businessId → 颜色（按插入顺序循环） */
function colorOf(id: string): string {
  if (colorCache.has(id)) return colorCache.get(id)!;
  const i = colorCache.size;
  const c = PALETTE[i % PALETTE.length];
  colorCache.set(id, c);
  return c;
}

/** 将 LocationRecordItem 转为 TrailPoint（统一取 bd09Lng/bd09Lat） */
function toTrailPoint(r: LocationRecordItem): TrailPoint {
  const lng = Number(r.bd09Lng ?? r.longitude);
  const lat = Number(r.bd09Lat ?? r.latitude);
  return { lng, lat, time: r.reportTime, speed: undefined, bizId: r.businessId };
}

/** 对坐标数组按时间升序（后端 replay 已升序，防御性排序） */
function toPoints(arr: LocationRecordItem[]): TrailPoint[] {
  return arr
    .map(toTrailPoint)
    .filter((p) => Number.isFinite(p.lng) && Number.isFinite(p.lat))
    .sort((a, b) => (a.time ?? "").localeCompare(b.time ?? ""));
}

/** businessId → 标签 */
function labelOf(id: string): string {
  return props.vehicleLabels[id] ?? id.slice(0, 8);
}

/** 所有车辆的最大点数 → playback 上限 */
const maxIndex = computed(() => {
  let m = 0;
  for (const id of Object.keys(props.trails)) {
    const arr = toPoints(props.trails[id]);
    if (arr.length > m) m = arr.length;
  }
  return m;
});

/** 某辆车在当前 index 下已走过的点（min(currentIndex, 该车点数)） */
function traveledOf(id: string, idx: number): TrailPoint[] {
  const arr = toPoints(props.trails[id]);
  return arr.slice(0, Math.min(idx + 1, arr.length));
}

function currentPointOf(id: string, idx: number): TrailPoint | null {
  const arr = toPoints(props.trails[id]);
  const i = Math.min(idx, arr.length - 1);
  if (i < 0) return null;
  return arr[i];
}

/** ECharts option — 每次播放时整体重建 */
const option = computed<echarts.EChartsCoreOption>(() => {
  const series: any[] = [];
  const ids = Object.keys(props.trails);

  for (const id of ids) {
    const color = colorOf(id);
    const points = toPoints(props.trails[id]);
    if (points.length < 2) continue;

    // 完整路径（虚线，背景）
    series.push({
      name: `${labelOf(id)} 完整路径`,
      type: "lines",
      coordinateSystem: "geo",
      polyline: true,
      silent: true,
      zlevel: 1,
      lineStyle: { width: 1, opacity: 0.25, color, type: "dashed" },
      data: [{ coords: points.map((p) => [p.lng, p.lat]) }],
    });

    // 已走过路径（实线，进度随 currentIndex 截断）
    const traveled = traveledOf(id, currentIndex.value);
    if (traveled.length >= 2) {
      series.push({
        name: `${labelOf(id)} 已走`,
        type: "lines",
        coordinateSystem: "geo",
        polyline: true,
        zlevel: 3,
        lineStyle: { width: 2.2, opacity: 0.9, color, cap: "round", join: "round" },
        data: [{ coords: traveled.map((p) => [p.lng, p.lat]) }],
      });
    }

    // 起点
    series.push({
      name: `${labelOf(id)} 起点`,
      type: "scatter",
      coordinateSystem: "geo",
      symbolSize: 5,
      silent: true,
      itemStyle: { color, borderColor: "#fff", borderWidth: 1 },
      data: [{ name: `${labelOf(id)} 起点`, value: [points[0].lng, points[0].lat] }],
    });

    // 当前位置（effectScatter 高亮）
    const cur = currentPointOf(id, currentIndex.value);
    if (cur) {
      series.push({
        name: `${labelOf(id)} 当前`,
        type: "effectScatter",
        coordinateSystem: "geo",
        zlevel: 6,
        symbolSize: 8,
        showEffectOn: "render",
        rippleEffect: { brushType: "stroke", scale: 2.6, period: 4 },
        itemStyle: { color, borderColor: "rgba(255,255,255,0.9)", borderWidth: 1.2 },
        data: [{ name: `${labelOf(id)} 当前`, value: [cur.lng, cur.lat], bizId: id }],
      });
    }
  }

  // 机构电子围栏：闭合折线（geo 坐标系为 BD09，围栏点位 WGS84 需转换）
  fences.value.forEach((fence, index) => {
    const paint = fencePaint(index);
    for (const ring of fence.rings) {
      const coords = ring.map((p) => {
        const bd = wgs84ToBd09(p.lng, p.lat);
        return [bd.lng, bd.lat];
      });
      if (coords.length < 3) continue;
      // 首尾闭合，避免渲染成缺口的折线
      coords.push(coords[0]);
      series.push({
        name: fence.name,
        type: "lines",
        coordinateSystem: "geo",
        polyline: true,
        zlevel: 2,
        lineStyle: { width: 1.5, opacity: 0.9, color: paint.stroke },
        emphasis: { lineStyle: { width: 3, opacity: 1 } },
        data: [{ name: fence.name, fenceName: fence.name, coords }],
      });
    }
  });

  // 图例：每辆车一个
  const legendData = ids.map((id) => ({
    name: labelOf(id),
    itemStyle: { color: colorOf(id) },
  }));

  return {
    geo: {
      map: "china",
      roam: true,
      zoom: 1.2,
      center: [104, 35],
      label: { show: false },
      itemStyle: {
        areaColor: "#f7f8fa",
        borderColor: "#d0d3d8",
        borderWidth: 0.8,
      },
      emphasis: {
        itemStyle: { areaColor: "#eef0f3" },
      },
    },
    tooltip: {
      trigger: "item",
      formatter: (p: any) => {
        if (p.data?.fenceName) {
          return `<div class="map-info__title">${p.data.fenceName}</div>` +
            `<div class="map-info__desc">机构电子围栏</div>`;
        }
        if (!p.data?.bizId && !p.name) return "";
        const id = p.data?.bizId ?? ids.find((k) => labelOf(k) === p.name);
        const label = id ? labelOf(id) : p.name;
        // ECharts tooltip 内容同样是注入 DOM，用 page.scss 的全局类，不写内联 style
        return `<div class="map-info__title">${label}</div>` +
          `<div class="map-info__desc">${p.name ?? "轨迹点"}</div>`;
      },
    },
    legend: {
      data: legendData,
      top: 8,
      right: 16,
      orient: "vertical",
      itemWidth: 14,
      itemHeight: 3,
      itemGap: 8,
      textStyle: { color: "#333", fontSize: 12 },
    },
    series,
  };
});

// ============ 播放控制 ============
const stop = () => {
  playing.value = false;
  if (timer.value) {
    clearInterval(timer.value);
    timer.value = null;
  }
};

const startTimer = () => {
  stop();
  if (maxIndex.value <= 1) return;
  playing.value = true;
  timer.value = window.setInterval(() => {
    if (currentIndex.value >= maxIndex.value - 1) {
      stop();
      return;
    }
    currentIndex.value += 1;
  }, STEP_BASE / speed.value);
};

const toggle = () => {
  if (Object.keys(props.trails).length === 0) return;
  if (playing.value) {
    stop();
    return;
  }
  if (currentIndex.value >= maxIndex.value - 1) currentIndex.value = 0;
  startTimer();
};

const reset = () => {
  stop();
  currentIndex.value = 0;
};

watch(speed, () => {
  if (playing.value) startTimer();
});

const onSeek = (e: Event) => {
  stop();
  currentIndex.value = Number((e.target as HTMLInputElement).value);
};

// ============ ECharts 生命周期 ============
const initChart = () => {
  if (!echartsEl.value) return;
  chart = echarts.init(echartsEl.value);
  echarts.registerMap("china", chinaGeo as any);
  chart.setOption(option.value as any);
};

watch(option, (o) => {
  if (chart) chart.setOption(o as any, true);
}, { deep: false });

watch(() => echartsEl.value, (el) => {
  if (el) {
    // 等 v-if=True 后初始化
    setTimeout(() => initChart(), 0);
  } else {
    if (chart) { chart.dispose(); chart = null; }
  }
});

// 外层监听 resize
onBeforeUnmount(() => {
  stop();
  if (chart) { chart.dispose(); chart = null; }
});

/** 显式触发 resize（父组件调用） */
defineExpose({ resize: () => chart?.resize() });
</script>

<template>
  <div class="batch-map">
    <div class="batch-map__bar">
      <div class="batch-map__legend">
        <span v-if="fenceCount" class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--fence"></span>机构围栏 {{ fenceCount }}</span>
        <span class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--plan"></span>完整路径</span>
        <span class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--done"></span>已走过</span>
        <span class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--cur"></span>当前位置</span>
      </div>

      <button class="batch-map__play" :disabled="playing && maxIndex <= 1" @click="toggle">
        {{ playing ? "⏸ 暂停" : "▶ 播放" }}
      </button>

      <div class="batch-map__speeds">
        <button
          v-for="s in SPEEDS"
          :key="s"
          :class="['batch-map__speed', { 'is-active': speed === s }]"
          @click="speed = s"
        >{{ s }}×</button>
      </div>

      <button class="batch-map__reset" :disabled="!Object.keys(trails).length" @click="reset">↺ 重置</button>
    </div>

    <div class="batch-map__map" ref="echartsEl"></div>

    <div class="batch-map__ctrl">
      <span class="batch-map__time">
        {{ Object.keys(trails).length > 0
          ? `第 ${currentIndex + 1} / ${maxIndex} 帧 · ${Object.keys(trails).length} 辆车`
          : "暂无轨迹数据" }}
      </span>
      <input
        class="batch-map__range"
        type="range"
        :min="0"
        :max="Math.max(0, maxIndex - 1)"
        :value="currentIndex"
        :disabled="maxIndex <= 1"
        @input="onSeek"
      />
      <span class="batch-map__idx">{{ speed }}×</span>
    </div>
  </div>
</template>

<style scoped lang="scss">
.batch-map {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  background: var(--bs-panel-bg, #fff);

  &__bar {
    display: flex;
    gap: var(--space-3);
    align-items: center;
    padding: var(--space-2) var(--space-3);
    border-bottom: 1px solid var(--bs-panel-border, #eef0f3);
  }

  // 地图占满除上下两条工具栏外的剩余高度
  &__map {
    flex: 1;
    height: calc(100% - 80px);
    min-height: 0;
  }

  &__legend {
    display: flex;
    gap: calc(var(--space-3) + 2px);
    align-items: center;
    margin-right: auto;
    font-size: var(--font-tip);
    color: var(--bs-text-dim, #86909c);
  }

  &__lg-item { display: flex; gap: calc(var(--space-1) + 2px); align-items: center; }

  &__lg {
    width: 16px; height: 0; border-top-width: 2px;
    &--plan { border-top-color: rgba(140,190,245,0.7); border-top-style: dashed; }
    &--fence { border-top-color: var(--brand); border-top-style: dashed; }
    &--done { border-top-color: var(--bs-cyan, #14b8a6); border-top-style: solid; }
    &--cur { border-top-color: var(--state-warning); border-top-style: solid; }
  }

  &__play, &__reset {
    padding: var(--space-1) var(--space-3);
    font-size: var(--font-aux);
    cursor: pointer;
    background: var(--surface-card);
    border: 1px solid var(--bs-panel-border, #d0d3d8);
    border-radius: calc(var(--radius-sm) / 2);
    transition: all 0.15s;
    &:hover:not(:disabled) { color: var(--chart-6); border-color: var(--chart-6); }
    &:disabled { cursor: not-allowed; opacity: 0.4; }
  }

  &__speeds { display: flex; gap: calc(var(--space-1) / 2); }

  &__speed {
    padding: var(--space-1) var(--space-2);
    font-family: ui-monospace, monospace;
    font-size: var(--font-tip);
    cursor: pointer;
    background: var(--surface-card);
    border: 1px solid var(--bs-panel-border, #d0d3d8);
    border-radius: calc(var(--radius-sm) / 2);
    transition: all 0.15s;
    &.is-active { color: var(--text-inverse); background: var(--chart-6); border-color: var(--chart-6); }
    &:hover:not(.is-active) { color: var(--chart-6); border-color: var(--chart-6); }
  }

  &__map { flex: 1; min-height: 0; }

  &__ctrl {
    display: flex;
    gap: var(--space-3);
    align-items: center;
    padding: calc(var(--space-1) * 1.5) var(--space-3);
  }

  &__time, &__idx {
    font-family: ui-monospace, monospace;
    font-size: var(--font-tip);
    color: var(--bs-text-dim, #86909c);
  }

  &__range {
    flex: 1;
    height: var(--space-1);
    accent-color: var(--chart-6);
  }
}
</style>
