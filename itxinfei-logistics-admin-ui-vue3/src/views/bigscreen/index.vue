<template>
  <div class="bs-screen">
    <div class="bs-narrow-tip">
      大屏按 1920×1080 设计，手机上内容会整体缩小，完整查看建议用电脑
    </div>
    <div ref="stageRef" class="bs-stage" :style="stageStyle">
      <ScreenHeader />

      <KpiRow
        :today-order-count="summary?.todayOrderCount ?? 0"
        :today-transport-order-count="summary?.todayTransportOrderCount ?? 0"
        :today-task-count="summary?.todayTaskCount ?? 0"
        :active-truck-count="summary?.activeTruckCount ?? 0"
        :pending-truck-count="summary?.pendingTruckCount ?? 0"
        :idle-truck-count="summary?.idleTruckCount ?? 0"
        :pending-alarm-count="pendingAlarmCount"
        :on-time-rate="summary?.onTimeRate ?? null"
      />

      <main class="bs-main">
        <!-- 左列：趋势 / 订单状态 / 线路运量 -->
        <div class="bs-col">
          <PanelFrame title="订单下单 / 签收趋势">
            <OrderTrendChart v-if="trend.length" :points="trend" />
            <div v-else class="bs-empty">暂无数据</div>
          </PanelFrame>
          <PanelFrame title="订单状态构成" class="bs-col__pie-lg">
            <OrderStatusPie
              :pending="overview?.pendingCount ?? 0"
              :in-transit="overview?.inTransitCount ?? 0"
              :completed="overview?.completedCount ?? 0"
            />
          </PanelFrame>
          <PanelFrame title="近 7 日各线路运量 TOP8">
            <LineVolumeChart v-if="lineVolumes.length" :items="lineVolumes" />
            <div v-else class="bs-empty">暂无数据</div>
          </PanelFrame>
          <PanelFrame title="重点车辆轨迹回放" class="bs-track-panel">
            <template #extra>
              <select
                v-model="selectedVehicle"
                class="bs-track-select"
                :disabled="!vehicleOptions.length"
              >
                <option v-for="o in vehicleOptions" :key="o.id" :value="o.id">
                  {{ o.label }}
                </option>
              </select>
            </template>
            <TrajectoryReplay :trail="selectedTrail" :vehicle-name="selectedVehicleName" />
          </PanelFrame>
        </div>

        <!-- 中列：全国地图（车辆+网点+流向）/ 在险预警 / 运输任务五态 -->
        <div class="bs-center">
          <PanelFrame class="bs-map-panel" title="全国车辆与机构实时分布">
            <VehicleMap :locations="locations" :orgs="orgPoints" />
          </PanelFrame>
          <PanelFrame class="bs-risk-panel" title="在险事件预警">
            <RiskWarning :items="riskItems" />
          </PanelFrame>
          <PanelFrame class="bs-task-panel" title="运输任务五态">
            <TaskStatusBar v-if="taskStatusCounts.length" :items="taskStatusCounts" />
            <div v-else class="bs-empty">暂无数据</div>
          </PanelFrame>
        </div>

        <!-- 右列：实时告警 / 待处理订单 / 车辆状态 -->
        <div class="bs-col">
          <PanelFrame title="实时告警">
            <AlertScroll :alarms="alarms" />
          </PanelFrame>
          <PanelFrame title="待处理订单">
            <TodoList :items="todoList" />
          </PanelFrame>
          <PanelFrame title="车辆状态构成" class="bs-col__pie-lg">
            <TruckStatusPie
              :active="summary?.activeTruckCount ?? 0"
              :pending="summary?.pendingTruckCount ?? 0"
              :idle="summary?.idleTruckCount ?? 0"
            />
          </PanelFrame>
        </div>
      </main>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import DashboardAPI, {
  type BigScreenSummary,
  type DashboardOverview,
  type LineVolume,
  type OrderTrendPoint,
  type PendingOrder,
  type NameValue,
} from "@/api/dashboard";
import AlarmAPI, {
  alarmTypeKeyOf,
  alarmTypeText,
  AlarmTypeKey,
  isGpsAlarm,
  type AlarmRecord,
} from "@/api/alarm";
import TraceAPI, { type LocationRecordItem } from "@/api/trace";
import OrgAPI, { type OrgNode } from "@/api/org";
import { useKeepTicking } from "./composables/useKeepTicking";
import type { OrgPoint } from "./components/vehicle-map.vue";
import ScreenHeader from "./components/screen-header.vue";
import KpiRow from "./components/kpi-row.vue";
import PanelFrame from "./components/panel-frame.vue";
import OrderTrendChart from "./components/order-trend-chart.vue";
import OrderStatusPie from "./components/order-status-pie.vue";
import LineVolumeChart from "./components/line-volume-chart.vue";
import VehicleMap from "./components/vehicle-map.vue";
import TaskStatusBar from "./components/task-status-bar.vue";
import AlertScroll from "./components/alert-scroll.vue";
import RiskWarning, { type RiskItem } from "./components/risk-warning.vue";
import TrajectoryReplay, { type TrailPoint } from "./components/trajectory-replay.vue";
import TodoList from "./components/todo-list.vue";
import TruckStatusPie from "./components/truck-status-pie.vue";

defineOptions({ name: "BigScreen" });

/** 设计稿固定尺寸，按视口等比缩放（不做 rem/vw 自适应） */
const DESIGN_WIDTH = 1920;
const DESIGN_HEIGHT = 1080;
/** 大屏数据刷新轮询间隔（毫秒）：外部化到 env，缺省 30 秒（红线：轮询间隔禁硬编码） */
const REFRESH_INTERVAL = Number(import.meta.env.VITE_BIGSCREEN_REFRESH_INTERVAL_MS || 30_000);

const scale = ref(1);
const stageStyle = computed(() => ({
  width: `${DESIGN_WIDTH}px`,
  height: `${DESIGN_HEIGHT}px`,
  transform: `scale(${scale.value})`,
}));

const summary = ref<BigScreenSummary | null>(null);
const overview = ref<DashboardOverview | null>(null);
const trend = ref<OrderTrendPoint[]>([]);
const lineVolumes = ref<LineVolume[]>([]);
const taskStatusCounts = ref<NameValue[]>([]);
const alarms = ref<AlarmRecord[]>([]);
const todoList = ref<PendingOrder[]>([]);
const locations = ref<LocationRecordItem[]>([]);
const orgPoints = ref<OrgPoint[]>([]);
const pendingAlarmCount = ref(0);

/**
 * 重点车辆轨迹回放（吸收中交兴路轨迹回放时间轴）。
 * 数据源 = 真实历史轨迹端点 /trace/replay（批2 出口归一后 longitude/latitude 恒 WGS84，
 * 与 china geo 底图同坐标系直画，不再用"跨轮询累积"模拟轨迹）。
 * 选中车辆变化与每轮大屏刷新时拉取该车全量轨迹。
 */
const trailPoints = ref<TrailPoint[]>([]);
const selectedVehicle = ref("");

/** 单辆车回放顶点上限（超长轨迹截最新一段，防 ECharts lines 顶点性能退化） */
const TRAIL_MAX_POINTS = 120;

/** 把定位记录映射为回放顶点（时间戳解析失败/坐标缺失的行丢弃） */
const toTrail = (points: LocationRecordItem[] | null | undefined): TrailPoint[] => {
  const trail = (points ?? [])
    .map((p) => ({
      lng: Number(p.longitude),
      lat: Number(p.latitude),
      t: p.reportTime ? new Date(String(p.reportTime).replace(" ", "T")).getTime() : NaN,
    }))
    .filter((p) => Number.isFinite(p.lng) && Number.isFinite(p.lat) && Number.isFinite(p.t))
    .sort((a, b) => a.t - b.t);
  if (trail.length > TRAIL_MAX_POINTS) {
    trail.splice(0, trail.length - TRAIL_MAX_POINTS);
  }
  return trail;
};

/** 拉取选中车辆真实历史轨迹（失败/空保留上次数据，大屏不弹错；切换车辆后丢弃过期响应） */
const refreshTrail = async () => {
  const id = selectedVehicle.value;
  if (!id) {
    trailPoints.value = [];
    return;
  }
  try {
    const points = await TraceAPI.replay({ businessId: id, type: "truck" });
    if (selectedVehicle.value === id) {
      trailPoints.value = toTrail(points);
    }
  } catch {
    // 大屏无人值守：保持上次轨迹
  }
};

watch(selectedVehicle, refreshTrail);

/** 可选车辆列表：当前有定位的在途车辆（车牌优先展示） */
const vehicleOptions = computed(() =>
  locations.value
    .filter(
      (it) =>
        it.businessId && Number.isFinite(Number(it.longitude)) && Number.isFinite(Number(it.latitude))
    )
    .map((it) => ({
      id: String(it.businessId),
      label: it.licensePlate || it.name || `车辆${it.businessId}`,
    })),
);

const selectedTrail = computed<TrailPoint[]>(() => trailPoints.value);
const selectedVehicleName = computed(() => {
  const match = vehicleOptions.value.find((o) => o.id === selectedVehicle.value);
  return match?.label ?? (selectedVehicle.value ? `车辆${selectedVehicle.value}` : "");
});

/** 无选中或选中车辆已无轨迹时，自动切到列表首项 */
watch(vehicleOptions, (opts) => {
  if (!selectedVehicle.value && opts.length) {
    selectedVehicle.value = opts[0].id;
  } else if (selectedVehicle.value && !opts.some((o) => o.id === selectedVehicle.value)) {
    selectedVehicle.value = opts[0]?.id ?? "";
  }
});

/**
 * 风险预警卡数据源（吸收 Shipsy At-Risk 控制塔范式）。
 * 当前由 netty 实时告警派生：GPS 段内超速 / 偏离路线为高危，其余 GPS 为中危，人工上报为低危；
 * 后续「时效超时预警」后端端点就绪后，把超时运单也转成 RiskItem 追加进来即可。
 */
function alarmRiskLevel(a: AlarmRecord): RiskItem["level"] {
  if (!isGpsAlarm(a.alarmType)) return "low";
  const key = alarmTypeKeyOf(a.alarmType);
  return key === AlarmTypeKey.SPEED_OVER || key === AlarmTypeKey.DEVIATE_ROUTE ? "high" : "mid";
}

const riskItems = computed<RiskItem[]>(() =>
  (alarms.value ?? []).map((a: AlarmRecord) => {
    const level: RiskItem["level"] = alarmRiskLevel(a);
    const title = a.truckId
      ? `车辆 ${a.truckId}`
      : a.transportTaskId
        ? `任务 ${a.transportTaskId}`
        : "运输过程";
    return {
      id: String(a.id),
      level,
      category: alarmTypeText(a.alarmType),
      title,
      detail: a.alarmContent || "运输过程异常，请及时关注",
      time: a.alarmTime || a.createTime,
    };
  }),
);

const updateScale = () => {
  scale.value = Math.min(
    window.innerWidth / DESIGN_WIDTH,
    window.innerHeight / DESIGN_HEIGHT,
  );
};

/** 组织树扁平化为带父坐标的点（供地图机构网络线使用） */
const flattenOrgs = (nodes: OrgNode[], parent?: OrgNode): OrgPoint[] => {
  const out: OrgPoint[] = [];
  for (const n of nodes) {
    const hasCoord = Number.isFinite(n.longitude) && Number.isFinite(n.latitude);
    if (hasCoord) {
      out.push({
        name: n.name,
        value: [n.longitude as number, n.latitude as number],
        orgType: n.orgType,
        parent:
          parent && Number.isFinite(parent.longitude) && Number.isFinite(parent.latitude)
            ? [parent.longitude as number, parent.latitude as number]
            : undefined,
      });
    }
    if (n.children?.length) {
      out.push(...flattenOrgs(n.children, n));
    }
  }
  return out;
};

/** 单项失败不影响其他面板：各自 settle，保留上一次成功数据 */
const loadAll = async () => {
  const results = await Promise.allSettled([
    DashboardAPI.getBigScreenSummary(),
    DashboardAPI.getTrend(30),
    DashboardAPI.getOverview(),
    DashboardAPI.getTodo(8),
    AlarmAPI.page({ page: 1, pageSize: 20 }),
    AlarmAPI.page({ page: 1, pageSize: 1, status: 0 }),
    TraceAPI.page({ page: 1, pageSize: 200, type: "truck" }),
    OrgAPI.getTree(),
  ]);

  if (results[0].status === "fulfilled" && results[0].value) {
    summary.value = results[0].value;
    lineVolumes.value = results[0].value.lineVolumes ?? [];
    taskStatusCounts.value = results[0].value.taskStatusCounts ?? [];
  }
  if (results[1].status === "fulfilled" && results[1].value) {
    trend.value = results[1].value;
  }
  if (results[2].status === "fulfilled" && results[2].value) {
    overview.value = results[2].value;
  }
  if (results[3].status === "fulfilled" && results[3].value) {
    todoList.value = results[3].value ?? [];
  }
  if (results[4].status === "fulfilled" && results[4].value) {
    alarms.value = results[4].value.items ?? [];
  }
  if (results[5].status === "fulfilled" && results[5].value) {
    pendingAlarmCount.value = results[5].value.total ?? 0;
  }
  if (results[6].status === "fulfilled" && results[6].value) {
    locations.value = results[6].value.items ?? [];
    // 每轮刷新同步更新选中车辆的真实轨迹（含最新上报点）
    refreshTrail();
  }
  if (results[7].status === "fulfilled" && results[7].value) {
    orgPoints.value = flattenOrgs(results[7].value ?? []);
  }
};

useKeepTicking(loadAll, REFRESH_INTERVAL);

onMounted(() => {
  updateScale();
  window.addEventListener("resize", updateScale);
  loadAll();
});

onBeforeUnmount(() => {
  window.removeEventListener("resize", updateScale);
});
</script>

<style lang="scss">
@use "./assets/fonts/font";
@use "./assets/styles/screen";
</style>

<style scoped lang="scss">
.bs-screen {
  position: fixed;
  inset: 0;
  overflow: hidden;
  /**
   * 背景用纯 CSS 生成的三层光（token 在 screen.scss 的 --bs-screen-bg）：
   * 底部托光把地图抬起来，顶部弱光呼应标题，深层深海军蓝保证文字对比度。无图片请求。
   */
  background: var(--bs-screen-bg);
}

/**
 * 手机窄屏提示：整屏按 1920×1080 设计稿等比缩放，390 宽下字只剩约 1/5，
 * 容易被当成故障。提示条本身不参与缩放，只在窄屏出现，不遮挡居中的大屏主体。
 */
.bs-narrow-tip {
  position: absolute;
  right: var(--bs-s4);
  bottom: var(--bs-s4);
  left: var(--bs-s4);
  z-index: 2;
  display: none;
  padding: var(--bs-s3) var(--bs-s4);
  color: var(--bs-text-warn);
  font-size: var(--bs-fs-12);
  line-height: 1.5;
  text-align: center;
  background: var(--bs-panel-bg);
  border: 1px solid var(--bs-yellow);
  border-radius: var(--bs-radius-md);
}

@media (max-width: 767px) {
  .bs-narrow-tip {
    display: block;
  }
}

.bs-stage {
  position: absolute;
  top: 50%;
  left: 50%;
  display: flex;
  flex-direction: column;
  gap: var(--bs-s6);
  padding: var(--bs-s6) var(--bs-s9) var(--bs-s8);
  /* 画布按 1920×1080 设计，居中靠对半取负；尺寸就地声明，不进全局 token */
  --stage-width: 1920px;
  --stage-height: 1080px;
  margin-top: calc(var(--stage-height) / -2);
  margin-left: calc(var(--stage-width) / -2);
  transform-origin: center center;
}

.bs-main {
  display: grid;
  flex: 1;
  grid-template-columns: 460px 1fr 460px;
  gap: var(--bs-s6);
  min-height: 0;
}

.bs-col {
  display: flex;
  flex-direction: column;
  gap: var(--bs-s6);
  min-height: 0;

  > :nth-child(1) {
    /* 趋势图高度不足时 Y 轴刻度会互相压，给到 1.35 让两条曲线有呼吸感 */
    flex: 1.35;
    min-height: 0;
  }

  > :nth-child(2) {
    flex: 1.15;
    min-height: 0;
  }

  > :nth-child(3) {
    /* 线路 TOP8 要给足高度，否则类目标签会叠在一起 */
    flex: 1.65;
    min-height: 0;
  }

  > :nth-child(4) {
    /* 轨迹回放是放大地图的，高度太小整条轨迹会挤成一条线 */
    flex: 1.85;
    min-height: 0;
  }

  /* 两个饼图面板加高，使饼图绝对尺寸更大、文字更清晰 */
  > .bs-col__pie-lg {
    flex: 1.5;
    min-height: 0;
  }
}

.bs-center {
  display: flex;
  flex-direction: column;
  gap: var(--bs-s6);
  min-height: 0;
}

.bs-map-panel {
  flex: 1;
  min-height: 0;
}

.bs-task-panel {
  flex: none;
  height: 200px;
}

.bs-risk-panel {
  flex: none;
  height: 250px;
}

.bs-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  height: 100%;
  font-size: var(--bs-fs-13);
  color: var(--bs-text-dim);
  letter-spacing: 2px;
}

.bs-track-select {
  max-width: 168px;
  padding: var(--bs-s2) var(--bs-s4);
  margin-left: auto;
  font-family: var(--bs-font-num);
  font-size: var(--bs-fs-12);
  color: var(--bs-text);
  cursor: pointer;
  outline: none;
  background: var(--bs-tint-10);
  border: 1px solid var(--bs-panel-border);
  border-radius: var(--bs-radius-sm);

  &:hover:not(:disabled) {
    border-color: var(--bs-panel-border-strong);
  }

  &:disabled {
    cursor: not-allowed;
    opacity: 0.4;
  }
}
</style>
