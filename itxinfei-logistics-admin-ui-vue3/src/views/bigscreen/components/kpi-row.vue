<template>
  <div class="bs-kpi">
    <div v-for="(item, idx) in items" :key="item.label" class="bs-kpi__item" :style="{ '--c': item.color }">
      <div class="bs-kpi__icon">
        <!-- 内联 SVG，避免大屏依赖管理端图标包 -->
        <svg v-if="item.icon === 'order'" viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="48">
          <path d="M296 136h308l156 156v596H296z" />
          <path d="M604 136v156h156" />
          <path d="M372 452h308M372 568h308M372 684h200" />
        </svg>
        <svg v-else-if="item.icon === 'waybill'" viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="48">
          <path d="M180 300l332-140 332 140-332 140z" />
          <path d="M180 300v360l332 164 332-164V300" />
          <path d="M512 440v384" />
        </svg>
        <svg v-else-if="item.icon === 'task'" viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="48">
          <rect x="200" y="160" width="624" height="704" rx="40" />
          <path d="M360 360h304M360 520h304M360 680h200" />
        </svg>
        <svg v-else-if="item.icon === 'truck'" viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="48">
          <path d="M120 240h560v440H120z" />
          <path d="M680 360h140l84 120v200H680z" />
          <circle cx="300" cy="740" r="72" />
          <circle cx="740" cy="740" r="72" />
        </svg>
        <svg v-else-if="item.icon === 'alarm'" viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="48">
          <path d="M512 140c-150 168-232 282-232 404a232 232 0 0 0 464 0c0-122-82-236-232-404z" />
          <path d="M420 820a92 92 0 0 0 184 0" />
        </svg>
        <svg v-else viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="48">
          <path d="M512 160a352 352 0 1 1 0 704 352 352 0 0 1 0-704z" />
          <path d="M512 320v192l128 76" />
        </svg>
      </div>
      <div class="bs-kpi__main">
        <div class="bs-kpi__label">{{ item.label }}</div>
        <div class="bs-kpi__value">
          <span class="bs-kpi__num">{{ splitValue(display[idx]).main }}</span>
          <span v-if="splitValue(display[idx]).unit" class="bs-kpi__unit">{{ splitValue(display[idx]).unit }}</span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from "vue";

defineOptions({ name: "KpiRow" });

const props = defineProps<{
  todayOrderCount: number;
  todayTransportOrderCount: number;
  todayTaskCount: number;
  activeTruckCount: number;
  pendingTruckCount: number;
  idleTruckCount: number;
  pendingAlarmCount: number;
  /** 准时率（百分比，phase2 前传 null 显示 --） */
  onTimeRate?: number | null;
}>();

interface KpiItem {
  label: string;
  value: number;
  icon: string;
  color: string;
  isRate?: boolean;
  placeholder?: boolean;
}

const items = computed<KpiItem[]>(() => [
  { label: "今日订单", value: props.todayOrderCount, icon: "order", color: "#3ee0f2" },
  { label: "今日运单", value: props.todayTransportOrderCount, icon: "waybill", color: "#6fa8ff" },
  { label: "运输任务", value: props.todayTaskCount, icon: "task", color: "#9b8cf5" },
  { label: "在途车辆", value: props.activeTruckCount, icon: "truck", color: "#35d39a" },
  { label: "待执行车辆", value: props.pendingTruckCount, icon: "truck", color: "#f2bf5c" },
  { label: "空闲车辆", value: props.idleTruckCount, icon: "truck", color: "#8ba6c4" },
  { label: "未处理告警", value: props.pendingAlarmCount, icon: "alarm", color: "#ff6b78" },
  {
    label: "准时率",
    value: props.onTimeRate ?? 0,
    icon: "rate",
    color: "#3ee0f2",
    isRate: true,
    placeholder: props.onTimeRate == null,
  },
]);

/** 数字里的小数位（准时率 96.4%）用更小的字号，读起来不笨重 */
const splitValue = (text: string) => {
  const match = /^([\d,]+)(\.\d+%)?$/.exec(text);
  if (!match || !match[2]) return { main: text, unit: "" };
  return { main: match[1], unit: match[2] };
};

// 数字滚动动画：每次刷新从旧值平滑补间到新值
const display = ref<string[]>(items.value.map(() => "0"));
let raf = 0;

const formatValue = (val: number, item: KpiItem) =>
  item.placeholder ? "--" : item.isRate ? `${val}%` : val.toLocaleString("en-US");

const animateTo = () => {
  cancelAnimationFrame(raf);
  const starts = display.value.map((d) => Number(d.replace(/[^0-9.]/g, "")) || 0);
  const targets = items.value.map((i) => i.value);
  const duration = 800;
  const t0 = performance.now();
  const step = (now: number) => {
    const p = Math.min(1, (now - t0) / duration);
    const eased = 1 - Math.pow(1 - p, 3);
    display.value = targets.map((t, i) =>
      formatValue(Math.round(starts[i] + (t - starts[i]) * eased), items.value[i]),
    );
    if (p < 1) raf = requestAnimationFrame(step);
  };
  raf = requestAnimationFrame(step);
};

watch(items, animateTo, { immediate: true });
onBeforeUnmount(() => cancelAnimationFrame(raf));
</script>

<style scoped lang="scss">
.bs-kpi {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: var(--bs-s5);
  align-items: stretch;

  /**
   * KPI 卡：一块与面板同材质的浅层，靠图标底色与数字取色区分指标，
   * 不给每张卡描彩色边、不整卡染色——八种彩块并排会让版面变成色卡。
   */
  &__item {
    position: relative;
    display: flex;
    gap: var(--bs-s6);
    align-items: center;
    min-height: 56px;
    padding: var(--bs-s4) var(--bs-s6);
    background: var(--bs-card-bg);
    border: 1px solid var(--bs-panel-border);
    border-radius: var(--bs-radius-md);
    box-shadow: var(--bs-inset-hi);
    transition: border-color 0.25s, background 0.25s;

    &:hover {
      background: rgba(14, 32, 68, 0.62);
      border-color: var(--bs-panel-border-strong);
    }
  }

  /* 图标：色块底而不是彩边框，颜色作为指标的身份标识保留，但压低存在感 */
  &__icon {
    position: relative;
    z-index: 1;
    display: flex;
    flex: none;
    align-items: center;
    justify-content: center;
    width: 30px;
    height: 30px;
    color: var(--c);
    background: color-mix(in srgb, var(--c) 14%, transparent);
    border-radius: var(--bs-radius-md);

    svg {
      width: 17px;
      height: 17px;
    }
  }

  &__main {
    position: relative;
    z-index: 1;
    display: flex;
    flex-direction: column;
    gap: var(--bs-s1);
    min-width: 0;
  }

  &__label {
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--bs-fs-11);
    color: var(--bs-text-dim);
    letter-spacing: 0.08em;
    white-space: nowrap;
  }

  &__value {
    display: flex;
    gap: var(--bs-s1);
    align-items: baseline;
    white-space: nowrap;
  }

  &__num {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-25);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    line-height: 1.05;
    color: var(--bs-text-num);
    letter-spacing: 0.01em;
  }

  &__unit {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-14);
    font-weight: 600;
    color: var(--bs-text-dim);
  }
}
</style>
