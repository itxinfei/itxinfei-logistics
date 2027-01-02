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
import { computed, ref, watch } from "vue";
import OrderTraceAPI, { type TrackFullVO, type TrackNodeVO, type TrackNodeType } from "@/api/orderTrace";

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

const loading = ref(false);
const loadError = ref(false);
const track = ref<TrackFullVO>();
const gpsExpanded = ref(false);

const nodes = computed(() => track.value?.nodes ?? []);
const hasNodes = computed(() => nodes.value.length > 0);
const milestonesDesc = computed(() => nodes.value.filter((node) => node.type !== "GPS_POINT").reverse());
const gpsDesc = computed(() => nodes.value.filter((node) => node.type === "GPS_POINT").reverse());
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
    void load();
  },
  { immediate: true }
);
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
</style>
