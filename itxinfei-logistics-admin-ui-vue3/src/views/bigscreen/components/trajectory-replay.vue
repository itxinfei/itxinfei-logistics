<template>
  <div class="bs-track">
    <div class="bs-track__bar">
      <div class="bs-track__legend">
        <span class="bs-track__lg-item"><i class="bs-track__lg bs-track__lg--plan" />计划线路</span>
        <span class="bs-track__lg-item"><i class="bs-track__lg bs-track__lg--done" />已行驶</span>
      </div>
      <div class="bs-track__speeds">
        <button
          v-for="s in [1, 2, 4]"
          :key="s"
          class="bs-track__speed"
          :class="{ 'is-active': speed === s }"
          :disabled="!trail.length"
          @click="speed = s"
        >
          {{ s }}x
        </button>
      </div>
      <button class="bs-track__play" :disabled="!trail.length" @click="toggle">
        {{ playing ? "暂停" : "回放" }}
      </button>
      <button class="bs-track__reset" :disabled="!trail.length" @click="reset">重置</button>
    </div>

    <div class="bs-track__map">
      <ECharts :key="mapKey" :options="option" width="100%" height="100%" />
    </div>

    <div class="bs-track__ctrl">
      <span class="bs-track__time">{{ currentTime }}</span>
      <input
        class="bs-track__range"
        type="range"
        min="0"
        :max="maxIndex"
        :value="currentIndex"
        :disabled="!trail.length"
        @input="onSeek"
      />
      <span class="bs-track__idx">{{ trail.length ? `${currentIndex + 1}/${trail.length}` : "0/0" }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
// echarts/core 是模块单例；此处注册 "china" 地图与全局 ECharts 组件共享同一注册表
import * as echarts from "echarts/core";
import chinaGeoJSON from "../assets/chinaGeoJSON.json";
import { computed, onBeforeUnmount, ref, watch } from "vue";
import type { EChartsOption } from "echarts";
import ECharts from "@/components/ECharts/index.vue";

echarts.registerMap("china", chinaGeoJSON as never);

export interface TrailPoint {
  lng: number;
  lat: number;
  /** 时间戳（毫秒） */
  t: number;
}

defineOptions({ name: "TrajectoryReplay" });

const props = defineProps<{
  /** 该车辆的轨迹点序列（按时间升序） */
  trail: TrailPoint[];
  /** 车辆名称（车牌等） */
  vehicleName?: string;
}>();

const maxIndex = computed(() => Math.max(0, props.trail.length - 1));
const currentIndex = ref(0);
const playing = ref(false);
/** 播放倍速：1x / 2x / 4x，基础步进 600ms 除以倍速 */
const speed = ref(1);
const STEP_BASE = 600;
let timer: ReturnType<typeof setInterval> | null = null;

// 轨迹首次到达时落到 45% 位置：从 0 起会只剩一个点，看不出"已行驶"这条实线
watch(
  () => props.trail.length,
  (len, old) => {
    if (currentIndex.value > len - 1) currentIndex.value = Math.max(0, len - 1);
    if (!old && len > 1) currentIndex.value = Math.round((len - 1) * 0.45);
  },
  { immediate: true },
);

const currentTime = computed(() => {
  const p = props.trail[currentIndex.value];
  if (!p) return "--:--:--";
  const d = new Date(p.t);
  const pad = (n: number) => String(n).padStart(2, "0");
  return `${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
});

const traveled = computed(() => props.trail.slice(0, currentIndex.value + 1).map((p) => [p.lng, p.lat]));
const fullPath = computed(() => props.trail.map((p) => [p.lng, p.lat]));
const currentPoint = computed(() => {
  const p = props.trail[currentIndex.value];
  return p ? [p.lng, p.lat] : null;
});

/**
 * 聚焦范围交给 boundingCoords：手算 zoom 永远对不上宽高比，
 * 这条 460×130 的窄条面板会把整条线路压成一小截。给包围盒加 35% 留白即可。
 */
const geoBounds = computed<[[number, number], [number, number]]>(() => {
  const pts = props.trail;
  if (pts.length < 2) return [[73, 3], [135, 54]];
  const lngs = pts.map((p) => p.lng);
  const lats = pts.map((p) => p.lat);
  const minLng = Math.min(...lngs);
  const maxLng = Math.max(...lngs);
  const minLat = Math.min(...lats);
  const maxLat = Math.max(...lats);
  const padLng = Math.max((maxLng - minLng) * 0.32, 0.45);
  const padLat = Math.max((maxLat - minLat) * 0.32, 0.45);
  return [
    [minLng - padLng, minLat - padLat],
    [maxLng + padLng, maxLat + padLat],
  ];
});

/**
 * geo 的 center/zoom 在 ECharts merge 模式下不会覆盖已渲染的视图状态，
 * 换车时必须重挂图表才能让新的聚焦范围生效。
 */
const mapKey = computed(() => `${props.trail.length}:${props.trail[0]?.t ?? 0}`);

const option = computed<EChartsOption>(() => ({
  tooltip: { show: false },
  geo: {
    map: "china",
    aspectScale: 0.85,
    left: 8,
    right: 8,
    top: 8,
    bottom: 8,
    // boundingCoords 生效时 center/zoom 只在 roam 之后接管初始视图，这里给 1 即可
    boundingCoords: geoBounds.value,
    zoom: 1,
    roam: true,
    scaleLimit: { min: 1, max: 8 },
    // 放大到省级视角时，省名是唯一的方位参照，不标会失去"这是哪段路"的感觉
    label: {
      show: true,
      color: "rgba(168, 204, 248, 0.5)",
      fontSize: 11,
      fontFamily: '"Noto Sans SC", "Noto Sans SC", "Noto Sans SC", "Microsoft YaHei", sans-serif',
    },
    itemStyle: {
      // 聚焦到省域级别时，如果没有填充色，只剩一堆细边界线，看起来像乱码
      areaColor: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
        { offset: 0, color: "rgba(20, 46, 92, 0.92)" },
        { offset: 1, color: "rgba(8, 22, 48, 0.95)" },
      ]),
      borderColor: "rgba(104, 160, 235, 0.46)",
      borderWidth: 1,
    },
    emphasis: { disabled: true },
  },
  series: [
    {
      name: "规划线路",
      type: "lines",
      coordinateSystem: "geo",
      zlevel: 4,
      silent: true,
      // 97 个点的折线必须显式开 polyline，否则 ECharts 只画前两个点
      polyline: true,
      lineStyle: { color: "rgba(140, 190, 245, 0.6)", width: 1.6, curveness: 0.1, type: "dashed" },
      data: fullPath.value.length > 1 ? [{ coords: fullPath.value }] : [],
    },
    {
      name: "起点",
      type: "scatter",
      coordinateSystem: "geo",
      zlevel: 6,
      symbolSize: 7,
      // 静态点即可：起点不需要呼吸动画，动画只留给"当前位置"
      itemStyle: { color: "#35d39a", borderColor: "rgba(236, 255, 250, 0.9)", borderWidth: 1.4 },
      data: props.trail.length ? [[props.trail[0].lng, props.trail[0].lat]] : [],
    },
    {
      name: "已行驶",
      type: "lines",
      coordinateSystem: "geo",
      zlevel: 5,
      silent: true,
      polyline: true,
      lineStyle: {
        color: "#3ee0f2",
        width: 2.6,
        curveness: 0.1,
        shadowColor: "rgba(62, 224, 242, 0.45)",
        shadowBlur: 6,
      },
      data: traveled.value.length > 1 ? [{ coords: traveled.value }] : [],
    },
    {
      name: "当前位置",
      type: "effectScatter",
      coordinateSystem: "geo",
      zlevel: 6,
      symbolSize: 7,
      showEffectOn: "render",
      rippleEffect: { brushType: "stroke", scale: 2.6, period: 4 },
      itemStyle: { color: "#ff9a5c", borderColor: "rgba(255, 246, 236, 0.9)", borderWidth: 1.2 },
      data: currentPoint.value ? [currentPoint.value] : [],
    },
  ],
}));

const stop = () => {
  playing.value = false;
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
};

const startTimer = () => {
  stop();
  playing.value = true;
  timer = setInterval(() => {
    if (currentIndex.value >= maxIndex.value) {
      stop();
      return;
    }
    currentIndex.value += 1;
  }, STEP_BASE / speed.value);
};

const toggle = () => {
  if (!props.trail.length) return;
  if (playing.value) {
    stop();
    return;
  }
  if (currentIndex.value >= maxIndex.value) currentIndex.value = 0;
  startTimer();
};

const reset = () => {
  stop();
  currentIndex.value = 0;
};

// 播放中切换倍速：以新速率重启计时器（保持当前进度）
watch(speed, () => {
  if (playing.value) startTimer();
});

const onSeek = (e: Event) => {
  stop();
  currentIndex.value = Number((e.target as HTMLInputElement).value);
};

onBeforeUnmount(stop);
</script>

<style scoped lang="scss">
.bs-track {
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;

  &__bar {
    display: flex;
    gap: var(--bs-s4);
    align-items: center;
    justify-content: flex-end;
    margin-bottom: var(--bs-s3);
  }

  &__play {
    flex: none;
    padding: var(--bs-s2) var(--bs-s7);
    font-size: var(--bs-fs-12);
    color: var(--bs-cyan);
    cursor: pointer;
    background: var(--bs-cyan-10);
    border: 1px solid var(--bs-cyan-28);
    border-radius: var(--bs-radius-sm);
    transition: background 0.2s, border-color 0.2s;

    &:hover:not(:disabled) {
      background: var(--bs-cyan-18);
      border-color: var(--bs-cyan-50);
    }

    &:disabled {
      cursor: not-allowed;
      opacity: 0.4;
    }
  }

  &__legend {
    display: flex;
    gap: var(--bs-s6);
    align-items: center;
    margin-right: auto;
    font-size: var(--bs-fs-11);
    color: var(--bs-text-mute);
  }

  &__lg-item {
    display: flex;
    gap: var(--bs-s3);
    align-items: center;
  }

  &__lg {
    width: 14px;
    height: 0;
    border-top-width: 2px;

    &--plan {
      border-top-color: rgba(140, 190, 245, 0.7);
      border-top-style: dashed;
    }

    &--done {
      border-top-color: var(--bs-cyan);
      border-top-style: solid;
    }
  }

  &__speeds {
    display: flex;
    gap: var(--bs-s1);
  }

  &__speed {
    flex: none;
    padding: var(--bs-s2) var(--bs-s4);
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    font-variant-numeric: tabular-nums;
    line-height: 1.4;
    color: var(--bs-text-dim);
    cursor: pointer;
    background: transparent;
    border: 1px solid var(--bs-panel-border);
    border-radius: var(--bs-radius-sm);
    transition: color 0.2s, background 0.2s, border-color 0.2s;

    &:hover:not(:disabled) {
      color: var(--bs-text);
      border-color: var(--bs-panel-border-strong);
    }

    /* 选中态用实底 + 深色字，是唯一允许的强对比按钮 */
    &.is-active {
      font-weight: 600;
      color: var(--bs-on-accent);
      background: var(--bs-cyan);
      border-color: var(--bs-cyan);
    }

    &:disabled {
      cursor: not-allowed;
      opacity: 0.4;
    }
  }

  &__reset {
    flex: none;
    padding: var(--bs-s2) var(--bs-s5);
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);
    cursor: pointer;
    background: transparent;
    border: 1px solid var(--bs-panel-border);
    border-radius: var(--bs-radius-sm);
    transition: color 0.2s, border-color 0.2s;

    &:hover:not(:disabled) {
      color: var(--bs-text);
      border-color: var(--bs-panel-border-strong);
    }

    &:disabled {
      cursor: not-allowed;
      opacity: 0.4;
    }
  }

  &__map {
    flex: 1;
    min-height: 0;
  }

  &__ctrl {
    display: flex;
    gap: var(--bs-s4);
    align-items: center;
    margin-top: var(--bs-s2);
  }

  &__time {
    flex: none;
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);
  }

  &__range {
    flex: 1;
    height: 4px;
    accent-color: var(--bs-cyan);
  }

  &__idx {
    flex: none;
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);
  }
}
</style>
