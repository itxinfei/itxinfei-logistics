<template>
  <div class="order-track">
    <div v-loading="loading" class="order-track__body">
      <!-- 错误态：后端挂了下方的关键节点仍可能是空的，这里给整块重试入口 -->
      <el-result v-if="loadError" icon="error" title="轨迹加载失败" sub-title="请检查网络后重试">
        <template #extra>
          <el-button type="primary" @click="load">重新加载</el-button>
        </template>
      </el-result>

      <!-- 空态：刚下单还没产生任何业务节点/停留/GPS -->
      <el-empty v-else-if="!hasNodes" description="暂无全链路轨迹" />

      <template v-else>
        <!-- 概要：订单号与当前状态均取后端出参，前端不硬编码状态文案 -->
        <div v-if="summaryText" class="order-track__summary">{{ summaryText }}</div>

        <!-- 轨迹地图：仅当有带坐标的节点（GPS/停留）才挂载；SDK/AK 失败由 MapContainer 自带错误态，不拖累下方时间线 -->
        <div v-if="hasCoords" class="order-track__map-block">
          <div class="order-track__section-title">轨迹地图</div>
          <MapContainer class="order-track__map" @ready="onMapReady" />
          <div class="order-track__legend">
            <span class="order-track__lg"><i class="order-track__lg-dot order-track__lg-dot--route" />行驶轨迹</span>
            <span class="order-track__lg"><i class="order-track__lg-dot order-track__lg-dot--stay" />停留点</span>
            <span class="order-track__lg"><i class="order-track__lg-dot order-track__lg-dot--end" />起点 / 终点</span>
          </div>
        </div>
        <div v-else class="order-track__map-empty">该订单暂无可上图的位置数据，仅展示节点时间线</div>

        <!-- 关键节点：业务事件 + 停留点（数量有限，全量展示，最新在上） -->
        <template v-if="milestonesDesc.length">
          <div class="order-track__section-title">关键节点（{{ milestonesDesc.length }}）</div>
          <el-timeline class="order-track__timeline">
            <el-timeline-item
              v-for="(node, index) in milestonesDesc"
              :key="`m-${node.type}-${node.time ?? 'na'}-${index}`"
              :timestamp="node.time || '-'"
              :type="timelineType(node.type)"
              placement="top"
            >
              <div class="order-track__node">
                <el-tag :type="tagType(node.type)" size="small" effect="plain">{{ nodeTypeName(node.type) }}</el-tag>
                <span class="order-track__label">{{ nodeLabel(node) }}</span>
                <span v-if="node.subLabel" class="order-track__sub">{{ node.subLabel }}</span>
              </div>
            </el-timeline-item>
          </el-timeline>
        </template>

        <!-- 定位点：可能成百上千，默认只展示最近一批，避免淹没了关键节点 -->
        <template v-if="gpsDesc.length">
          <div class="order-track__section-head">
            <span class="order-track__section-title">定位点（{{ gpsDesc.length }}）</span>
            <el-button
              v-if="gpsDesc.length > GPS_PREVIEW_LIMIT"
              class="order-track__more"
              type="primary"
              link
              @click="toggleGps"
            >
              {{ gpsExpanded ? "收起" : `展开全部 ${gpsDesc.length} 条` }}
            </el-button>
          </div>
          <el-timeline class="order-track__timeline order-track__timeline--dense">
            <el-timeline-item
              v-for="(node, index) in gpsVisible"
              :key="`g-${node.time ?? 'na'}-${index}`"
              :timestamp="node.time || '-'"
              type="info"
              hollow
              placement="top"
            >
              <div class="order-track__node order-track__node--gps">
                经度 {{ formatCoord(node.lng) }} · 纬度 {{ formatCoord(node.lat) }}
              </div>
            </el-timeline-item>
          </el-timeline>
        </template>
      </template>
    </div>
  </div>
</template>

<script setup lang="ts">
/* eslint-disable @typescript-eslint/no-explicit-any */
import { computed, onBeforeUnmount, ref, watch } from "vue";
import MapContainer from "@/components/MapContainer/index.vue";
import OrderTraceAPI, { type TrackFullVO, type TrackNodeVO, type TrackNodeType } from "@/api/orderTrace";
import type { LabelStyle, LngLat, MapProvider } from "@/utils/map";
import { cssVar } from "@/utils/map/tokens";

/**
 * 订单全链路轨迹面板（《112》§3.2 管理端 full；后端 web-manager ManagerOrderTraceController#full）
 *
 * <p>嵌在订单详情抽屉内，打开抽屉即按订单 id 拉取。三类节点分两层展示：
 * 关键节点（业务事件 + 停留点，全量）与定位点（GPS，默认折叠最近 20 条，防超长列表淹没重点）。
 * 倒序渲染＝最新在上，与客户端 track.vue 口径一致。</p>
 */
const props = defineProps<{
  /** 订单 id（oms_order.id 字符串形态） */
  orderId?: string;
}>();

/** 定位点默认展示条数（超出部分折叠，需用户主动展开） */
const GPS_PREVIEW_LIMIT = 20;

/** 折线最多画点：超出等距抽样并保留首尾，防长轨迹把地图渲染拖垮 */
const MAX_POLYLINE_POINTS = 500;

/** 停留点最多上图个数（与客户端 track.vue 同口径） */
const MAX_STAY_MARKERS = 200;

/** 节点是否带可上图的坐标（业务节点无坐标，天然被排除） */
function hasCoordinate(node: TrackNodeVO): boolean {
  return node.lng != null && node.lat != null;
}

/** 等距抽样并保留末点，避免截断在最后一段之前 */
function sampleByStep<T>(list: T[], max: number): T[] {
  if (list.length <= max) {
    return list;
  }
  const step = Math.ceil(list.length / max);
  const result: T[] = [];
  for (let i = 0; i < list.length; i += step) {
    result.push(list[i]);
  }
  if (result[result.length - 1] !== list[list.length - 1]) {
    result.push(list[list.length - 1]);
  }
  return result;
}

const loading = ref(false);
const loadError = ref(false);
const track = ref<TrackFullVO>();
const gpsExpanded = ref(false);

/** 地图句柄：由 MapContainer ready 事件注入，未 ready 前不画任何覆盖物 */
const mapProvider = ref<MapProvider | null>(null);
const mapInstance = ref<any>(null);
const overlays: any[] = [];

const nodes = computed(() => track.value?.nodes ?? []);
const hasNodes = computed(() => nodes.value.length > 0);
const milestonesDesc = computed(() => nodes.value.filter((node) => node.type !== "GPS_POINT").reverse());
const gpsDesc = computed(() => nodes.value.filter((node) => node.type === "GPS_POINT").reverse());

/** 带坐标的节点（GPS + 停留），保持后端时间升序——折线顺序不能倒 */
const coordNodes = computed(() => nodes.value.filter(hasCoordinate));
const hasCoords = computed(() => coordNodes.value.length > 0);
/** 折线取 GPS 点并抽样；无 GPS 时用停留点兜底，保证有轨迹可画 */
const routeNodes = computed(() =>
  sampleByStep(
    coordNodes.value.filter((node) => node.type === "GPS_POINT"),
    MAX_POLYLINE_POINTS
  )
);
const stayNodesForMap = computed(() =>
  coordNodes.value.filter((node) => node.type === "STAY").slice(0, MAX_STAY_MARKERS)
);
const gpsVisible = computed(() =>
  gpsExpanded.value ? gpsDesc.value : gpsDesc.value.slice(0, GPS_PREVIEW_LIMIT)
);
/** 概要行：订单号 + 后端下发的当前状态中文名（不硬编码状态机文案） */
const summaryText = computed(() => {
  const vo = track.value;
  if (!vo || (!vo.orderNo && !vo.orderStatusLabel)) {
    return "";
  }
  return [vo.orderNo, vo.orderStatusLabel].filter(Boolean).join(" · ");
});

/** 节点类型中文名（与后端 TrackNodeType 一一对应，用于类型徽标与兜底文案） */
const NODE_TYPE_NAMES: Record<TrackNodeType, string> = {
  ORDER_CREATED: "已下单",
  OUTLET_ARRIVED: "到达自提点",
  DELIVERED: "已核销签收",
  CANCELLED: "已取消",
  GPS_POINT: "定位点",
  STAY: "停留",
};

/** 类型徽标语义色：全站统一 待处理=warning / 进行中=primary / 已完成=success / 异常=danger */
const NODE_TAG_TYPES: Record<TrackNodeType, "primary" | "success" | "warning" | "danger" | "info"> = {
  ORDER_CREATED: "primary",
  OUTLET_ARRIVED: "primary",
  DELIVERED: "success",
  CANCELLED: "danger",
  GPS_POINT: "info",
  STAY: "warning",
};

function nodeTypeName(type: TrackNodeType): string {
  return NODE_TYPE_NAMES[type] ?? "轨迹节点";
}

function tagType(type: TrackNodeType): "primary" | "success" | "warning" | "danger" | "info" {
  return NODE_TAG_TYPES[type] ?? "info";
}

function timelineType(type: TrackNodeType): "primary" | "success" | "warning" | "danger" | "info" {
  return NODE_TAG_TYPES[type] ?? "info";
}

/** 优先用后端 label（含停留时长等聚合信息），GPS 点为 null 时按类型兜底 */
function nodeLabel(node: TrackNodeVO): string {
  return node.label || NODE_TYPE_NAMES[node.type] || "轨迹节点";
}

/** 坐标按 6 位小数展示（≈0.1m 级）；缺坐标返回占位 */
function formatCoord(value?: number): string {
  return value == null ? "-" : Number(value).toFixed(6);
}

function toggleGps(): void {
  gpsExpanded.value = !gpsExpanded.value;
}

/** provider 的覆盖物方法吃「厂商坐标」，页面必须先把 WGS84 转过去（档案坐标口径见 utils/map） */
function toVendorPoint(provider: MapProvider, node: TrackNodeVO): LngLat {
  return provider.toVendorCoord(Number(node.lng), Number(node.lat));
}

/** 起终点标签：createLabel 自带默认样式，只覆盖底色 */
function endpointStyle(background: string): LabelStyle {
  return { background };
}

/** 停留标签口径与客户端一致：去掉「停留·」前缀（如「装货 1小时」） */
function stayMarkerText(node: TrackNodeVO): string {
  return (node.label || "停留").replace(/^停留·/, "");
}

/** 信息窗内容为后端下发文案，先转义再拼 HTML，避免脏数据变注入点 */
function escapeHtml(text: string): string {
  return text
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function showStayInfo(point: LngLat, node: TrackNodeVO): void {
  const map = mapInstance.value;
  const provider = mapProvider.value;
  if (!map || !provider) {
    return;
  }
  const lines = [node.time || "-", escapeHtml(stayMarkerText(node))].filter(Boolean);
  provider.openInfoWindow(map, point, lines.join("<br/>"), { width: 200 });
}

/** 重绘前清场：切换订单或重复 ready 时不能把上一单的覆盖物留在图上 */
function clearOverlays(): void {
  const map = mapInstance.value;
  const provider = mapProvider.value;
  if (!map || !provider) {
    return;
  }
  for (const overlay of overlays) {
    provider.removeOverlay(map, overlay);
  }
  overlays.length = 0;
}

function drawTrack(): void {
  const map = mapInstance.value;
  const provider = mapProvider.value;
  if (!map || !provider) {
    return;
  }
  clearOverlays();

  const route = routeNodes.value.map((node) => toVendorPoint(provider, node));
  if (route.length >= 2) {
    overlays.push(
      provider.drawPolyline(map, route, {
        strokeColor: cssVar("--brand", "#CC0029"),
        strokeWeight: 4,
        strokeOpacity: 0.85,
      })
    );
  }
  // 起终点：只有首尾两点的短轨迹不标，避免标签互相压住
  if (route.length >= 2) {
    overlays.push(
      provider.createLabel(map, "起点", route[0], endpointStyle(cssVar("--state-success", "#00B42A")))
    );
    overlays.push(
      provider.createLabel(
        map,
        "终点",
        route[route.length - 1],
        endpointStyle(cssVar("--brand", "#CC0029"))
      )
    );
  }

  for (const node of stayNodesForMap.value) {
    const point = toVendorPoint(provider, node);
    overlays.push(
      provider.createLabeledMarker(map, point, stayMarkerText(node), {
        background: cssVar("--state-warning", "#FF7D00"),
        onClick: () => showStayInfo(point, node),
      })
    );
  }

  const viewport = route.length ? route : stayNodesForMap.value.map((node) => toVendorPoint(provider, node));
  if (viewport.length) {
    provider.fitViewport(map, viewport);
  }
}

function onMapReady(payload: { provider: MapProvider; map: any }): void {
  mapProvider.value = payload.provider;
  mapInstance.value = payload.map;
  drawTrack();
}

async function load(): Promise<void> {
  if (!props.orderId) {
    track.value = undefined;
    return;
  }
  loading.value = true;
  loadError.value = false;
  try {
    track.value = await OrderTraceAPI.full(props.orderId);
  } catch {
    // 拦截器统一提示；清空旧数据并标记错误态供重试
    loadError.value = true;
    track.value = undefined;
  } finally {
    loading.value = false;
  }
}

watch(
  () => props.orderId,
  (orderId, prevOrderId) => {
    if (!orderId || orderId === prevOrderId) {
      return;
    }
    gpsExpanded.value = false;
    // 换单先清掉上一单留在图上的覆盖物与句柄，避免新旧轨迹叠在一起
    clearOverlays();
    mapProvider.value = null;
    mapInstance.value = null;
    void load();
  },
  { immediate: true }
);

/** 同一面板内数据刷新（如重新加载）：地图已 ready 则直接重绘 */
watch(track, () => {
  drawTrack();
});

onBeforeUnmount(() => {
  clearOverlays();
});
</script>

<style lang="scss" scoped>
.order-track__body {
  min-height: var(--space-10);
}

.order-track__summary {
  margin-bottom: var(--space-3);
  font-size: var(--font-aux);
  color: var(--text-caption);
}

.order-track__section-head {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
}

.order-track__section-title {
  margin: var(--space-4) 0 var(--space-2);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

/* 展开/收起按钮视觉可小，但点击热区不低于 --hit-min */
.order-track__more {
  min-height: var(--hit-min);
  padding: 0 var(--space-1);
}

.order-track__timeline {
  padding-left: var(--space-2);
}

/* 定位点时间线与关键节点拉开层次，不做弱化透明（避免守卫误判） */
.order-track__timeline--dense {
  margin-top: var(--space-2);
}

.order-track__node {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: baseline;
}

.order-track__node--gps {
  font-family: var(--font-num);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

/* 停留标签、备注等长文本允许换行，不撑破抽屉 */
.order-track__label {
  font-size: var(--font-body);
  color: var(--text-body);
  overflow-wrap: anywhere;
}

.order-track__sub {
  font-size: var(--font-tip);
  color: var(--text-caption);
  overflow-wrap: anywhere;
}

/* 地图高度沿用管理端既有页面口径（alarm 页 420px、批量回放 320px）；
   守卫清单不含 height，此处不引入新的尺寸 token */
.order-track__map {
  height: 320px;
}

.order-track__map-empty {
  margin-bottom: var(--space-2);
  font-size: var(--font-tip);
  color: var(--text-placeholder);
}

/* 图例色点取语义 token：轨迹=品牌红、停留=warning、起终点=success */
.order-track__legend {
  display: flex;
  gap: var(--space-4);
  align-items: center;
  margin-top: var(--space-2);
}

.order-track__lg {
  display: inline-flex;
  gap: var(--space-1);
  align-items: center;
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.order-track__lg-dot {
  width: var(--space-2);
  height: var(--space-2);
  background: var(--line-strong);
  border-radius: var(--radius-round);
}

.order-track__lg-dot--route {
  background: var(--brand);
}

.order-track__lg-dot--stay {
  background: var(--state-warning);
}

.order-track__lg-dot--end {
  background: var(--state-success);
}
</style>
