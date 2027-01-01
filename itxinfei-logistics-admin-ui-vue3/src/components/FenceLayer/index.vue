<!--
  电子围栏图层（M5 可视化）：把 bounds 接口的围栏多边形叠加到既有地图上。

  设计要点：
  - 页面只传 map（以及可选 provider），绘制/事件/坐标系全部走 MapProvider，不引入厂商细节；
  - 按视野拉取（bbox），平移/缩放结束后去抖重载，避免离屏围栏堆积；
  - 颜色取 tokens.css 令牌（canvas 渲染读不到 var()，故经 utils/map/tokens 读计算值）；
  - 悬停高亮为可选能力：厂商 setter 缺失时静默降级，不影响图层可用性。
-->
<template><!----></template>

<script setup lang="ts">
/* eslint-disable @typescript-eslint/no-explicit-any */
import { onBeforeUnmount, onMounted, ref, shallowRef } from "vue";
import MapConfigAPI from "@/api/map-config";
import { isDemo } from "@/demo";
import { createMapProvider, type Bounds, type LngLat, type MapProvider } from "@/utils/map";
import { fenceBaseStyle, fenceHoverStyle } from "@/utils/map/tokens";
import { loadFences, type FenceItem, type FenceSource } from "./fence-data";

const props = withDefaults(
  defineProps<{
    /** 目标地图实例（由页面自持并传入） */
    map: any;
    /** 复用页面已有的 provider；不传则自行创建（SDK 全局单例，重复加载无额外成本） */
    provider?: MapProvider;
    /** 数据来源：机构围栏 / 快递员围栏 */
    source?: FenceSource;
    /** 需要强调的围栏行 id（如告警记录里的 fenceId）；命中项加粗描边，且强制全量拉取避免被视野过滤掉 */
    focusFenceId?: string;
    /** 单次最多渲染的围栏数（超出截断，防超大范围拖垮画布） */
    maxCount?: number;
  }>(),
  { source: "agency", maxCount: 500 }
);

const emit = defineEmits<{
  /** 一次成功渲染后的数量（含 0） */
  loaded: [count: number];
  /** 拉取/渲染失败：页面可据此提示，图层自身保持可用 */
  error: [message: string];
  /** 悬停围栏变化（null 表示移出），页面可做右侧列表联动高亮 */
  hover: [item: FenceItem | null];
}>();

/** SDK 全局单例，跨页面共用；不进响应式（深层代理会影响 BMap 内部状态） */
const providerRef = shallowRef<MapProvider | null>(props.provider ?? null);
const loading = ref(false);
const count = ref(0);

/** 覆盖物登记：{句柄, 数据, 常态样式}，卸载/重载时统一清理 */
interface LayerEntry {
  overlay: any;
  item: FenceItem;
  index: number;
}
let entries: LayerEntry[] = [];

/** 地图事件与覆盖物事件的解绑回调需在卸载时逐一执行 */
let mapHandlers: Array<{ name: string; handler: (event: any) => void }> = [];
let overlayHandlers: Array<{ overlay: any; name: string; handler: (event: any) => void }> = [];

/** 位移/缩放结束后的去抖重载定时器 */
let reloadTimer = 0;
/** 异步竞态：组件已卸载或已发起新一轮加载时，旧结果不得再落图 */
let generation = 0;

/** 演示模式没有 AK，也不该出现任何围栏请求 */
const demoMode = isDemo;

/** 未传 provider 时自建：AK 未配置直接判失败，交由页面走原有错误口径 */
async function ensureProvider(): Promise<MapProvider | null> {
  if (providerRef.value) {
    return providerRef.value;
  }
  try {
    const { ak, vendor } = await MapConfigAPI.get();
    if (!ak) {
      emit("error", "未配置百度地图 AK，无法加载电子围栏");
      return null;
    }
    const created = createMapProvider(vendor);
    await created.load(ak);
    providerRef.value = created;
    return created;
  } catch (e: any) {
    emit("error", e?.message || "地图初始化失败，无法加载电子围栏");
    return null;
  }
}

function unbindAll(): void {
  const map = props.map;
  const provider = providerRef.value;
  if (provider && map) {
    for (const { name, handler } of mapHandlers) {
      provider.offMapEvent(map, name as any, handler);
    }
  }
  mapHandlers = [];
  clearEntries();
}

/** 解绑并移除当前所有覆盖物（重载与卸载共用，避免事件引用越积越多） */
function clearEntries(): void {
  const map = props.map;
  const provider = providerRef.value;
  if (!provider || !map) {
    overlayHandlers = [];
    entries = [];
    return;
  }
  for (const { overlay, name, handler } of overlayHandlers) {
    provider.offOverlayEvent(overlay, name, handler);
  }
  for (const entry of entries) {
    provider.removeOverlay(map, entry.overlay);
  }
  overlayHandlers = [];
  entries = [];
}

function escapeHtml(value: string): string {
  return String(value)
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

/** 信息窗内容：名称 + 归属方类型，样式复用全局 map-info 类（page.scss） */
function infoHtml(item: FenceItem): string {
  const ownerText = item.source === "agency" ? "机构围栏" : "快递员围栏";
  return (
    `<div class="map-info__title">${escapeHtml(item.name)}</div>` +
    `<div class="map-info__desc">${ownerText} · ${escapeHtml(item.areaId || "-")}</div>`
  );
}

/** 环的质心（简单平均即可作信息窗锚点，不需要精确面质心） */
function ringCenter(ring: LngLat[]): LngLat {
  let lng = 0;
  let lat = 0;
  for (const p of ring) {
    lng += p.lng;
    lat += p.lat;
  }
  return { lng: lng / ring.length, lat: lat / ring.length };
}

function bindOverlayEvents(
  provider: MapProvider,
  overlay: any,
  item: FenceItem,
  index: number,
  baseStyle: () => ReturnType<typeof fenceBaseStyle>
): void {
  if (typeof overlay?.addEventListener !== "function") {
    return;
  }
  const base = baseStyle;
  const hover = () => {
    provider.setPolygonStyle?.(overlay, fenceHoverStyle(index));
    emit("hover", item);
  };
  const leave = () => {
    provider.setPolygonStyle?.(overlay, base());
    emit("hover", null);
  };
  // 信息窗锚点取环质心；画布覆盖物只认厂商坐标，必须先转换
  const clickHandler = () => {
    const wgs = ringCenter(item.rings[0]);
    const vendorPoint = provider.toVendorCoord(wgs.lng, wgs.lat);
    provider.openInfoWindow(props.map, vendorPoint, infoHtml(item));
  };

  const names: Array<[string, (event: any) => void]> = [
    ["mouseover", hover],
    ["mouseout", leave],
    ["click", clickHandler],
  ];
  for (const [name, handler] of names) {
    provider.onOverlayEvent(overlay, name, handler);
    overlayHandlers.push({ overlay, name, handler });
  }
}

function draw(items: FenceItem[]): void {
  const provider = providerRef.value;
  const map = props.map;
  if (!provider || !map) {
    return;
  }
  // 先清旧再画新：平移后 bbox 变化，残留旧多边形会与新区重叠
  clearEntries();

  const visible = items.slice(0, props.maxCount);
  let index = 0;
  for (const item of visible) {
    const paintIndex = index;
    // 强调项（告警触发围栏）用悬停态样式常驻，其余保持常态
    const focused =
      !!props.focusFenceId &&
      (item.key === props.focusFenceId || item.key.endsWith(`:${props.focusFenceId}`));
    const baseStyle = focused ? fenceHoverStyle(paintIndex) : fenceBaseStyle(paintIndex);
    for (const ring of item.rings) {
      const points = ring.map((p) => provider.toVendorCoord(p.lng, p.lat));
      const overlay = provider.drawPolygon(map, points, baseStyle);
      if (!overlay) {
        continue;
      }
      entries.push({ overlay, item, index: paintIndex });
      bindOverlayEvents(provider, overlay, item, paintIndex, () => baseStyle);
    }
    index += 1;
  }
  count.value = entries.length ? visible.length : 0;
  emit("loaded", count.value);
}

function scheduleReload(): void {
  if (reloadTimer) {
    window.clearTimeout(reloadTimer);
  }
  reloadTimer = window.setTimeout(() => {
    reloadTimer = 0;
    void refresh();
  }, 350);
}

/**
 * 拉取并按视野渲染。
 * bbox 取不到（如 SDK 版本差异）时退化为全量拉取，功能不受影响。
 */
async function refresh(): Promise<void> {
  if (demoMode) {
    return;
  }
  const provider = await ensureProvider();
  if (!provider) {
    return;
  }
  const token = ++generation;
  loading.value = true;
  try {
    let bounds: Bounds | null = null;
    try {
      // 强调项（告警触发围栏）不在当前视野内时不能被 bbox 过滤掉，此时退化为全量拉取
      bounds = props.focusFenceId
        ? null
        : typeof provider.getBounds === "function"
          ? provider.getBounds(props.map)
          : null;
    } catch {
      bounds = null;
    }
    const params = bounds
      ? { minLng: bounds.minLng, minLat: bounds.minLat, maxLng: bounds.maxLng, maxLat: bounds.maxLat }
      : {};
    const items = await loadFences(props.source, params);
    if (token !== generation) {
      return;
    }
    draw(items);
  } catch (e: any) {
    if (token !== generation) {
      return;
    }
    emit("error", e?.message || "电子围栏加载失败");
  } finally {
    if (token === generation) {
      loading.value = false;
    }
  }
}

onMounted(() => {
  if (demoMode) {
    return;
  }
  void (async () => {
    const provider = await ensureProvider();
    if (!provider) {
      return;
    }
    // 视野变化才需要重拉：平移结束 + 缩放结束两个事件足够，移动中不拉以免抖动
    for (const name of ["moveend", "zoomend"] as const) {
      const handler = () => scheduleReload();
      provider.onMapEvent(props.map, name, handler);
      mapHandlers.push({ name, handler });
    }
    await refresh();
  })();
});

onBeforeUnmount(() => {
  generation += 1;
  if (reloadTimer) {
    window.clearTimeout(reloadTimer);
    reloadTimer = 0;
  }
  unbindAll();
  providerRef.value = null;
});

defineExpose({ refresh, loading, count });
</script>
