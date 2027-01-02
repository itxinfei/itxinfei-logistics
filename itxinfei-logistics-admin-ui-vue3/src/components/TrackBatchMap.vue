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
import { ElMessage } from "element-plus";
import chinaGeo from "@/views/bigscreen/assets/chinaGeoJSON.json";
import TraceAPI, {
  type LocationRecordItem,
  type StayPointItem,
  type StayType,
  type TrackSegment,
} from "@/api/trace";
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
  /**
   * 沿道路分段（M7）：businessId → 段列表（BD09）。
   * 缺省或该车无数据时退回原始点折线，不阻断回放。
   */
  segments?: Record<string, TrackSegment[]>;
  /** 停留点（M7）：businessId → 停留点列表（中心坐标 WGS84） */
  stays?: Record<string, StayPointItem[]>;
  /** 数据装载中（父组件查询/纠偏进行中），地图上盖一层轻提示 */
  loading?: boolean;
}
const props = withDefaults(defineProps<Props>(), {
  vehicleLabels: () => ({}),
  segments: () => ({}),
  stays: () => ({}),
  loading: false,
});

/**
 * 停留类型元数据：颜色一律取设计令牌（ECharts 不吃 var()，运行时解析成真实色值），
 * 禁止在图表配置里写裸 hex。
 */
const STAY_TYPE_META: Record<StayType, { label: string; token: string }> = {
  LOADING: { label: "装货", token: "--chart-1" },
  UNLOADING: { label: "卸货", token: "--chart-6" },
  REST: { label: "夜间休息", token: "--chart-8" },
  SHORT_REST: { label: "短休", token: "--chart-7" },
  FAULT: { label: "故障停", token: "--chart-4" },
  POSSIBLE_LOAD: { label: "疑似等装货", token: "--chart-3" },
  UNKNOWN: { label: "未识别", token: "--chart-8" },
};

/** 命中规则码 → 人话（《93》§SPEC-3.6） */
const RULE_LABEL: Record<string, string> = {
  R1_LOAD: "任务相位 + 地址 500m 内",
  R2_FAULT: "停留区间内有车辆故障上报",
  R3_REST: "夜间长休（≥2h）",
  R3_SHORT_REST: "夜间短休（≥1h）",
  R4_POSSIBLE_LOAD: "白天长停留 + 站点覆盖",
  R9_UNKNOWN: "无匹配规则",
};

/** 单辆车最多绘制的停留点数：超出截断，避免 marker 糊成一片 */
const MAX_STAYS_PER_VEHICLE = 200;

/** 读取设计令牌的真实值（ECharts 需要 hex，不能直接吃 var()）；令牌缺失时返回 undefined，由 ECharts 走默认配色 */
function tokenValue(name: string): string | undefined {
  const v = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return v || undefined;
}

/** 停留类型 → 颜色 */
function stayColor(type?: string): string | undefined {
  const meta = STAY_TYPE_META[(type as StayType) ?? "UNKNOWN"] ?? STAY_TYPE_META.UNKNOWN;
  return tokenValue(meta.token);
}

/** 秒 → 「1小时23分」/「45分钟」/「30秒」 */
function formatDuration(seconds?: number): string {
  if (seconds == null || seconds < 0) return "-";
  if (seconds < 60) return `${seconds}秒`;
  const h = Math.floor(seconds / 3600);
  const m = Math.floor((seconds % 3600) / 60);
  if (h > 0) return m > 0 ? `${h}小时${m}分` : `${h}小时`;
  return `${m}分钟`;
}

/** 停留点原始条目（含业务字段，挂到 series data 上供 tooltip/click 用） */
interface StayMarker {
  stayId: string;
  truckId: string;
  lng: number;
  lat: number;
  stay: StayPointItem;
  truncated: boolean;
}

/** 汇总所有车的停留点并转 BD09；单辆超上限截断（保持时间升序后取前 N） */
const stayMarkers = computed<StayMarker[]>(() => {
  const out: StayMarker[] = [];
  for (const id of Object.keys(props.trails)) {
    const list = props.stays[id] ?? [];
    const sorted = [...list].sort((a, b) =>
      (a.startTime ?? "").localeCompare(b.startTime ?? ""));
    const kept = sorted.slice(0, MAX_STAYS_PER_VEHICLE);
    for (const stay of kept) {
      const lng = Number(stay.centerLng);
      const lat = Number(stay.centerLat);
      if (!Number.isFinite(lng) || !Number.isFinite(lat)) continue;
      const bd = wgs84ToBd09(lng, lat);
      out.push({ stayId: String(stay.id), truckId: id, lng: bd.lng, lat: bd.lat, stay, truncated: false });
    }
    if (sorted.length > kept.length) {
      out.push({
        stayId: "",
        truckId: id,
        lng: NaN,
        lat: NaN,
        stay: sorted[kept.length],
        truncated: true,
      });
    }
  }
  return out.filter((m) => Number.isFinite(m.lng) && Number.isFinite(m.lat));
});

/** 当前数据里实际出现的停留类型（决定图例内容，避免空图例占位） */
const presentStayTypes = computed<StayType[]>(() => {
  const seen = new Set<StayType>();
  for (const m of stayMarkers.value) {
    const t = (m.stay.stayType as StayType) ?? "UNKNOWN";
    seen.add(STAY_TYPE_META[t] ? t : "UNKNOWN");
  }
  return Object.keys(STAY_TYPE_META).filter((k) => seen.has(k as StayType)) as StayType[];
});

const echartsEl = ref<HTMLDivElement | null>(null);
let chart: echarts.ECharts | null = null;
const playing = ref(false);
const currentIndex = ref(0);
const speed = ref(3);
const timer = ref<number | null>(null);

/** M7：true=沿道路纠偏线（含降级段虚线）；false=原始点折线（旧行为） */
const roadMode = ref(true);

// ============ M7 停留点详情 ============
const stayDialogVisible = ref(false);
const stayDetailLoading = ref(false);
const stayDetail = ref<StayPointItem | null>(null);

async function openStayDetail(stay: StayPointItem) {
  stayDetail.value = stay;
  stayDialogVisible.value = true;
  stayDetailLoading.value = true;
  try {
    const detail = await TraceAPI.stayDetail(String(stay.id));
    if (detail) stayDetail.value = { ...stay, ...detail };
  } catch {
    // 详情失败不关弹窗：列表摘要仍然可用，仅提示（api 层已 silent，不会重复弹）
    ElMessage.error("停留点详情加载失败，已显示列表摘要");
  } finally {
    stayDetailLoading.value = false;
  }
}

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
  // M7 停留点：单 series，颜色按 stayType 逐点取设计令牌
  const stayData: any[] = [];

  for (const id of ids) {
    const color = colorOf(id);
    const points = toPoints(props.trails[id]);
    if (points.length < 2) continue;

    // 背景路径：沿道路模式用后端纠偏分段（M7），否则退回原始点虚线
    const segs = props.segments?.[id] ?? [];
    if (roadMode.value && segs.length > 0) {
      const normalCoords: number[][][] = [];
      const fallbackCoords: number[][][] = [];
      for (const seg of segs) {
        const coords = (seg.points ?? [])
          .map((pt) => [Number(pt[0]), Number(pt[1])])
          .filter((c) => Number.isFinite(c[0]) && Number.isFinite(c[1]));
        if (coords.length < 2) continue;
        (seg.fallback ? fallbackCoords : normalCoords).push(coords);
      }
      // 正常段：实线，与车辆同色；多段各为独立 data 元素，段间不硬连
      if (normalCoords.length > 0) {
        series.push({
          name: `${labelOf(id)} 沿道路`,
          type: "lines",
          coordinateSystem: "geo",
          polyline: true,
          silent: true,
          zlevel: 1,
          lineStyle: { width: 1.6, opacity: 0.45, color },
          data: normalCoords.map((coords) => ({ name: labelOf(id), coords, bizId: id, roadSegment: "normal" })),
        });
      }
      // 降级段：直线近似，必须虚线且 tooltip 明示不可计费
      if (fallbackCoords.length > 0) {
        series.push({
          name: `${labelOf(id)} 降级段`,
          type: "lines",
          coordinateSystem: "geo",
          polyline: true,
          silent: true,
          zlevel: 1,
          lineStyle: { width: 1.6, opacity: 0.5, color, type: "dashed" },
          data: fallbackCoords.map((coords) => ({ name: labelOf(id), coords, bizId: id, roadSegment: "fallback" })),
        });
      }
    } else {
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
    }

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

  // M7 停留点：可点 marker，颜色逐点按类型取设计令牌
  for (const m of stayMarkers.value) {
    stayData.push({
      name: STAY_TYPE_META[(m.stay.stayType as StayType) ?? "UNKNOWN"]?.label ?? "停留",
      value: [m.lng, m.lat],
      truckId: m.truckId,
      stay: m.stay,
      itemStyle: { color: stayColor(m.stay.stayType), borderColor: tokenValue("--c-surface") },
    });
  }
  if (stayData.length > 0) {
    series.push({
      name: "停留点",
      type: "scatter",
      coordinateSystem: "geo",
      zlevel: 5,
      symbolSize: 9,
      data: stayData,
    });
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
        if (p.data?.stay) {
          const stay = p.data.stay as StayPointItem;
          const meta = STAY_TYPE_META[(stay.stayType as StayType) ?? "UNKNOWN"] ?? STAY_TYPE_META.UNKNOWN;
          const label = p.data.truckId ? labelOf(String(p.data.truckId)) : "";
          const rule = RULE_LABEL[stay.inferenceRule ?? ""] ?? stay.inferenceRule ?? "-";
          const timeRange = `${stay.startTime ?? "-"} ~ ${stay.endTime ?? "-"}`;
          return `<div class="map-info__title">${meta.label} · ${label}</div>` +
            `<div class="map-info__desc">时长 ${formatDuration(stay.durationSeconds)} · ${timeRange}</div>` +
            `<div class="map-info__desc">依据：${rule}${stay.manualOverride === 1 ? "（人工标注）" : ""}</div>`;
        }
        if (p.data?.roadSegment === "fallback") {
          const fbLabel = p.data.bizId ? labelOf(String(p.data.bizId)) : p.name;
          return `<div class="map-info__title">${fbLabel}</div>` +
            `<div class="map-info__desc">路径规划降级：直线近似（不计入里程考核）</div>`;
        }
        if (p.data?.fenceName) {
          return `<div class="map-info__title">${p.data.fenceName}</div>` +
            `<div class="map-info__desc">机构电子围栏</div>`;
        }
        if (p.data?.roadSegment === "normal") {
          const nLabel = p.data.bizId ? labelOf(String(p.data.bizId)) : p.name;
          return `<div class="map-info__title">${nLabel}</div>` +
            `<div class="map-info__desc">沿道路轨迹（已纠偏）</div>`;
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
  // 点击停留点 marker → 详情弹窗（围栏/轨迹线不响应）
  chart.off("click");
  chart.on("click", (p: any) => {
    const stay = p?.data?.stay as StayPointItem | undefined;
    if (stay && stay.id != null) openStayDetail(stay);
  });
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
        <span class="batch-map__lg-item">
          <span class="batch-map__lg" :class="roadMode ? 'batch-map__lg--road' : 'batch-map__lg--plan'"></span>{{ roadMode ? "沿道路" : "完整路径" }}
        </span>
        <span v-if="roadMode" class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--fallback"></span>降级段</span>
        <span class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--done"></span>已走过</span>
        <span class="batch-map__lg-item"><span class="batch-map__lg batch-map__lg--cur"></span>当前位置</span>
        <span class="batch-map__lg-caption">停留点</span>
        <span v-for="t in presentStayTypes" :key="t" class="batch-map__lg-item">
          <span class="batch-map__dot" :class="'batch-map__dot--' + t"></span>{{ STAY_TYPE_META[t].label }}
        </span>
      </div>

      <div class="batch-map__mode" role="group" aria-label="轨迹渲染模式">
        <button class="batch-map__mode-btn" :class="{ 'is-active': roadMode }" @click="roadMode = true">沿道路</button>
        <button class="batch-map__mode-btn" :class="{ 'is-active': !roadMode }" @click="roadMode = false">原始</button>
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

    <div class="batch-map__canvas-wrap">
      <div class="batch-map__map" ref="echartsEl"></div>
      <div v-if="loading" class="batch-map__loading">轨迹与停留点加载中…</div>
    </div>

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

    <el-dialog v-model="stayDialogVisible" title="停留点详情" width="420px" append-to-body>
      <div v-loading="stayDetailLoading" class="batch-map__detail">
        <template v-if="stayDetail">
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">类型</span>
            <span class="batch-map__detail-value">
              {{ STAY_TYPE_META[stayDetail.stayType ?? "UNKNOWN"]?.label ?? stayDetail.stayType }}
              <span v-if="stayDetail.manualOverride === 1" class="batch-map__detail-tag">人工标注</span>
            </span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">车牌</span>
            <span class="batch-map__detail-value">{{ stayDetail.plate || "-" }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">时长</span>
            <span class="batch-map__detail-value">{{ formatDuration(stayDetail.durationSeconds) }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">开始时间</span>
            <span class="batch-map__detail-value">{{ stayDetail.startTime || "-" }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">结束时间</span>
            <span class="batch-map__detail-value">{{ stayDetail.endTime || "-" }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">命中依据</span>
            <span class="batch-map__detail-value">{{ RULE_LABEL[stayDetail.inferenceRule ?? ""] ?? stayDetail.inferenceRule ?? "-" }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">关联订单</span>
            <span class="batch-map__detail-value">{{ stayDetail.relatedOrderId || "-" }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">关联站点</span>
            <span class="batch-map__detail-value">{{ stayDetail.relatedStationId != null ? String(stayDetail.relatedStationId) : "-" }}</span>
          </div>
          <div class="batch-map__detail-row">
            <span class="batch-map__detail-label">中心坐标</span>
            <span class="batch-map__detail-value">{{ stayDetail.centerLng }}, {{ stayDetail.centerLat }}</span>
          </div>
        </template>
        <div v-else class="batch-map__detail-empty">暂无停留点数据</div>
      </div>
    </el-dialog>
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

    /* 手机窄屏（375/390）：工具条换行，图例不再被挤出横向滚动 */
    @media (max-width: 767px) {
      flex-wrap: wrap;
      row-gap: var(--space-2);
    }
  }

  // 地图占满除上下两条工具栏外的剩余高度
  &__canvas-wrap {
    position: relative;
    display: flex;
    flex: 1;
    min-height: 0;
  }

  &__map {
    flex: 1;
    min-height: 0;
  }

  &__loading {
    position: absolute;
    inset: 0;
    z-index: 10;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: var(--font-body);
    color: var(--text-body);
    background: var(--surface-page);
  }

  &__legend {
    display: flex;
    gap: calc(var(--space-3) + 2px);
    align-items: center;
    margin-right: auto;
    font-size: var(--font-tip);
    color: var(--bs-text-dim, #86909c);

    @media (max-width: 767px) {
      flex-wrap: wrap;
      row-gap: var(--space-1);
      margin-right: 0;
    }
  }

  &__lg-item { display: flex; gap: calc(var(--space-1) + 2px); align-items: center; }

  &__lg {
    width: 16px; height: 0; border-top-width: 2px;
    &--plan { border-top-color: rgba(140,190,245,0.7); border-top-style: dashed; }
    &--fence { border-top-color: var(--brand); border-top-style: dashed; }
    &--done { border-top-color: var(--bs-cyan, #14b8a6); border-top-style: solid; }
    &--cur { border-top-color: var(--state-warning); border-top-style: solid; }
    &--road { border-top-color: var(--text-caption); border-top-style: solid; }
    &--fallback { border-top-color: var(--c-warning, #ff7d00); border-top-style: dashed; }
  }

  &__lg-caption {
    padding-left: var(--space-2);
    margin-left: var(--space-2);
    color: var(--text-caption);
    border-left: 1px solid var(--line, #e5e6eb);
  }

  &__dot {
    width: var(--space-2);
    height: var(--space-2);
    background: var(--chart-8);
    border-radius: var(--radius-round, 50%);

    &--LOADING { background: var(--chart-1); }
    &--UNLOADING { background: var(--chart-6); }
    &--REST { background: var(--chart-8); }
    &--SHORT_REST { background: var(--chart-7); }
    &--FAULT { background: var(--chart-4); }
    &--POSSIBLE_LOAD { background: var(--chart-3); }
    &--UNKNOWN { background: var(--chart-8); }
  }

  &__mode { display: flex; gap: calc(var(--space-1) / 2); }

  &__mode-btn {
    display: inline-flex;
    align-items: center;
    min-height: var(--hit-min);
    padding: var(--space-1) var(--space-2);
    font-size: var(--font-aux);
    cursor: pointer;
    background: var(--surface-card);
    border: 1px solid var(--bs-panel-border, #d0d3d8);
    border-radius: calc(var(--radius-sm) / 2);
    transition: all 0.15s;

    &.is-active {
      color: var(--text-inverse);
      background: var(--brand);
      border-color: var(--brand);
    }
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
    display: inline-flex;
    align-items: center;
    min-height: var(--hit-min);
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

  &__ctrl {
    display: flex;
    gap: var(--space-3);
    align-items: center;
    padding: calc(var(--space-1) * 1.5) var(--space-3);

    @media (max-width: 767px) {
      flex-wrap: wrap;
      row-gap: var(--space-2);
    }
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

  &__detail {
    display: flex;
    flex-direction: column;
    gap: var(--space-2);
    min-height: var(--space-8);
  }

  &__detail-row {
    display: flex;
    gap: var(--space-3);
    font-size: var(--font-body);
  }

  &__detail-label {
    flex: 0 0 auto;
    width: 5.5em;
    color: var(--text-caption);
  }

  &__detail-value {
    flex: 1;
    min-width: 0;
    color: var(--text-title);
    word-break: break-all;
  }

  &__detail-tag {
    padding: 0 var(--space-1);
    margin-left: var(--space-1);
    font-size: var(--font-tip);
    color: var(--state-warning);
    background: var(--fill-hover);
    border-radius: var(--radius-sm);
  }

  &__detail-empty {
    padding: var(--space-4) 0;
    color: var(--text-caption);
    text-align: center;
  }
}
</style>
