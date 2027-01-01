<template>
  <div class="page-container">
    <!-- 页头：标题 + 主操作（刷新） -->
    <div class="page-toolbar board-toolbar">
      <div class="page-toolbar__left">
        <span class="board-title">运输看板</span>
        <span class="board-subtitle">调度 → 分配 → 发车 → 在途 → 到达 → 交付 全链路实时视图</span>
        <el-tag size="small" effect="plain">
          实时车辆 {{ liveTruckCount }} · {{ vehicleLocation.fallbackMode ? "轮询兜底" : "实时推送" }}
        </el-tag>
      </div>
      <div class="page-toolbar__right">
        <el-button type="primary" :loading="loading" @click="loadBoard">刷新</el-button>
      </div>
    </div>

    <!-- 错态：重试 -->
    <el-card v-if="loadError" shadow="never" class="board-error">
      <el-empty description="看板数据加载失败">
        <el-button type="primary" @click="loadBoard">重试</el-button>
      </el-empty>
    </el-card>

    <!-- 主体：统计视图（六阶段流程条 + 状态分布图表） / 路径地图视图 -->
    <div v-else v-loading="loading" element-loading-text="加载中…" class="board-body">
      <div class="board-view-switch">
        <el-radio-group v-model="activeView" size="default">
          <el-radio-button value="stats">统计视图</el-radio-button>
          <el-radio-button value="map">路径地图</el-radio-button>
        </el-radio-group>
        <el-button v-if="activeView === 'map'" type="primary" :loading="mapLoading" @click="loadMapRoutes">
          刷新路径
        </el-button>
      </div>

      <template v-if="activeView === 'stats'">
      <el-row :gutter="12" class="stage-row">
        <el-col v-for="(stage, index) in board.stages" :key="stage.key" :xs="12" :sm="8" :md="4">
          <el-card
            shadow="hover"
            class="stage-card"
            role="button"
            tabindex="0"
            :aria-label="`阶段 ${stage.name}，${stage.count ?? 0} 项，点击下钻`"
            @click="openDrill(stage)"
            @keydown.enter.prevent="openDrill(stage)"
            @keydown.space.prevent="openDrill(stage)"
          >
            <div class="stage-card__head">
              <span class="stage-card__index">{{ index + 1 }}</span>
              <span class="stage-card__name">{{ stage.name }}</span>
            </div>
            <div class="stage-card__count">{{ stage.count ?? 0 }}</div>
            <div class="stage-card__hint">点击下钻</div>
          </el-card>
        </el-col>
      </el-row>

      <el-row :gutter="12" class="chart-row">
        <el-col :xs="24" :md="12">
          <el-card shadow="never" class="chart-card">
            <template #header>运输任务状态分布</template>
            <el-empty v-if="!hasTaskChartData" description="暂无数据" />
            <ECharts v-else :options="taskChartOptions" height="300px" @click="onChartClick($event, 'task')" />
          </el-card>
        </el-col>
        <el-col :xs="24" :md="12">
          <el-card shadow="never" class="chart-card">
            <template #header>运单状态分布</template>
            <el-empty v-if="!hasOrderChartData" description="暂无数据" />
            <ECharts v-else :options="orderChartOptions" height="300px" @click="onChartClick($event, 'transportOrder')" />
          </el-card>
        </el-col>
      </el-row>
      </template>

      <!-- 路径地图（《88》M1.8）：批量 RouteAPI 画每条运输任务路径 + 起终点 marker + 距离/时间 -->
      <el-card v-else shadow="never" class="board-map-card">
        <template #header>
          <div class="board-map-card__header">
            <span>运输任务路径（前 {{ MAX_MAP_TASKS }} 条）</span>
            <span class="board-map-card__hint">实线=沿道路规划 · 虚线=降级直线{{ fenceCount ? ` · 电子围栏 ${fenceCount}` : "" }}</span>
          </div>
        </template>
        <el-alert v-if="mapError" :title="mapError" type="warning" show-icon :closable="false" />
        <div v-else-if="!mapLines.length && !mapLoading" class="board-map-card__empty">
          <el-empty description="暂无可规划路径的运输任务" />
        </div>
        <div v-loading="mapLoading" element-loading-text="规划路径中…" class="board-map-card__wrap">
          <MapContainer class="board-map-card__map" @ready="onMapReady" />
          <!-- 电子围栏图层：地图就绪后挂载，按视野拉取机构围栏 -->
          <FenceLayer
            v-if="fenceLayerReady"
            :map="mapInstance"
            :provider="boardMapProvider"
            source="agency"
            @loaded="fenceCount = $event"
          />
        </div>
        <div v-if="mapLines.length" class="board-map-card__list">
          <div v-for="line in mapLines" :key="line.id" class="board-map-card__item">
            <span class="board-map-card__name" :title="line.name">{{ line.name }}</span>
            <span class="board-map-card__meta">{{ line.distanceKm }} km · {{ line.durationMin }} 分钟</span>
            <el-tag v-if="line.fallback" size="small" type="warning">降级直线</el-tag>
          </div>
        </div>
      </el-card>
    </div>

    <!-- 一级下钻抽屉（读操作，居右）：按阶段/状态过滤的任务或运单列表 -->
    <el-drawer v-model="drillVisible" :title="drillTitle" size="860px" append-to-body>
      <div v-loading="drillLoading" element-loading-text="加载中…" class="drill-body">
        <!-- 运输任务列表 -->
        <AppTable v-if="drillStage?.drillType === 'task'" :data="taskRows" border size="default">
          <el-table-column prop="id" label="任务号" min-width="150" show-overflow-tooltip align="center"/>
          <el-table-column label="车次" min-width="120" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.transportTrips?.name || "-" }}</template>
          </el-table-column>
          <el-table-column label="起止机构" min-width="170" show-overflow-tooltip align="center">
            <template #default="{ row }">
              {{ row.startAgency?.name || "-" }} → {{ row.endAgency?.name || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="车辆" min-width="100" align="center">
            <template #default="{ row }">{{ row.truck?.licensePlate || "-" }}</template>
          </el-table-column>
          <el-table-column label="司机" min-width="110" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ driverNames(row) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="{ row }">
              <el-tag effect="plain" size="small" :type="statusTagType(taskStatusName(row.status))">
                {{ taskStatusName(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="planDepartureTime" label="计划发车" width="165" align="center"/>
          <el-table-column label="操作" width="80" align="center">
            <template #default="{ row }">
              <el-button type="primary" link size="small" @click="openTaskDetail(row as TaskTransportRecord)">详情</el-button>
            </template>
          </el-table-column>
        </AppTable>

        <!-- 运单列表 -->
        <AppTable v-else :data="orderRows" border size="default">
          <el-table-column prop="id" label="运单号" min-width="170" show-overflow-tooltip align="center"/>
          <el-table-column label="寄件人" min-width="150" align="center">
            <template #default="{ row }">
              <div>{{ row.order?.senderName || "-" }}</div>
              <div class="page-text-sub">{{ row.order?.senderPhone }}</div>
            </template>
          </el-table-column>
          <el-table-column label="收件人" min-width="150" align="center">
            <template #default="{ row }">
              <div>{{ row.order?.receiverName || "-" }}</div>
              <div class="page-text-sub">{{ row.order?.receiverPhone }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120" align="center">
            <template #default="{ row }">
              <el-tag effect="plain" size="small" :type="statusTagType(orderStatusName(row.status))">
                {{ orderStatusName(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="创建时间" width="170" align="center"/>
          <el-table-column label="操作" width="80" align="center">
            <template #default="{ row }">
              <el-button type="primary" link size="small" @click="openOrderDetail(row as TransportOrderRecord)">详情</el-button>
            </template>
          </el-table-column>
        </AppTable>

        <div class="page-pagination drill-pagination">
          <el-pagination
            v-model:current-page="drillQuery.page"
            v-model:page-size="drillQuery.pageSize"
            :page-sizes="[10, 20, 50]"
            :total="drillTotal"
            background
            layout="total, sizes, prev, pager, next"
            @size-change="onDrillSizeChange"
            @current-change="loadDrill"
          />
        </div>
      </div>
    </el-drawer>

    <!-- 二级详情抽屉（读操作，关联对象浏览） -->
    <el-drawer v-model="detailVisible" :title="detailTitle" size="560px" append-to-body modal-class="board-detail-modal">
      <div v-loading="detailLoading" element-loading-text="加载中…" class="detail-body">
        <!-- 详情加载失败：明确提示与重试入口，而不是空白抽屉 -->
        <el-alert
          v-if="detailError"
          type="error"
          :closable="false"
          show-icon
          title="详情加载失败，请重试"
        >
          <el-button link type="primary" @click="retryLoadDetail">重新加载</el-button>
        </el-alert>

        <!-- 运输任务详情 -->
        <template v-if="taskDetail">
          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="任务号" :span="2">{{ taskDetail.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag effect="plain" size="small" :type="statusTagType(taskStatusName(taskDetail.status))">
                {{ taskStatusName(taskDetail.status) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="车次">{{ taskDetail.transportTrips?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="车辆">{{ taskDetail.truck?.licensePlate || "-" }}</el-descriptions-item>
            <el-descriptions-item label="司机">{{ driverNames(taskDetail) }}</el-descriptions-item>
            <el-descriptions-item label="起点机构">{{ taskDetail.startAgency?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="终点机构">{{ taskDetail.endAgency?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划发车">{{ taskDetail.planDepartureTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="实际发车">{{ taskDetail.actualDepartureTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划到达">{{ taskDetail.planArrivalTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="实际到达">{{ taskDetail.actualArrivalTime || "-" }}</el-descriptions-item>
          </el-descriptions>

          <div v-if="taskDetail.transportOrders?.length" class="detail-block">
            <div class="detail-block__title">关联运单（{{ taskDetail.transportOrders.length }}）</div>
            <AppTable :data="taskDetail.transportOrders" border size="small">
              <el-table-column prop="id" label="运单号" min-width="170" show-overflow-tooltip align="center"/>
              <el-table-column label="状态" width="120" align="center">
                <template #default="{ row }">{{ orderStatusName(row.status) }}</template>
              </el-table-column>
            </AppTable>
          </div>
        </template>

        <!-- 运单详情 -->
        <template v-if="orderDetail">
          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="运单号" :span="2">{{ orderDetail.id }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag effect="plain" size="small" :type="statusTagType(orderStatusName(orderDetail.status))">
                {{ orderStatusName(orderDetail.status) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ orderDetail.createTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="寄件人">{{ orderDetail.order?.senderName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="寄件电话">{{ orderDetail.order?.senderPhone }}</el-descriptions-item>
            <el-descriptions-item label="收件人">{{ orderDetail.order?.receiverName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="收件电话">{{ orderDetail.order?.receiverPhone }}</el-descriptions-item>
          </el-descriptions>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, onBeforeUnmount } from "vue";
import { useVehicleLocationStore } from "@/stores/vehicleLocation";
import { useWindowSize } from "@vueuse/core";
import type { EChartsCoreOption } from "echarts/core";
import ECharts from "@/components/ECharts/index.vue";
import MapContainer from "@/components/MapContainer/index.vue";
import FenceLayer from "@/components/FenceLayer/index.vue";
import GeoAPI, { type RoutePair } from "@/api/geo";
import { fitViewport, wgs84ToBd09 } from "@/utils/baidu-map";
import type { MapProvider } from "@/utils/map";
import TransportBoardAPI, { type BoardStage, type StatusCount, type TransportBoard } from "@/api/transport-board";
import TransportTaskAPI, {
  type TaskTransportDetail,
  type TaskTransportPageQuery,
  type TaskTransportRecord,
} from "@/api/transport-task";
import TransportOrderAPI, {
  type TransportOrderDetail,
  type TransportOrderPageQuery,
  type TransportOrderRecord,
} from "@/api/transport-order";

/** 图表色板（《14-管理端UI规范》§2.3，图表允许使用色板常量） */
// 对齐 tokens.css --chart-1..8（chart-4 = #D93025）
const CHART_COLORS = ["#CC0029", "#00B42A", "#FF7D00", "#D93025", "#8E44AD", "#13C2C2", "#FFC53D", "#8A93A0"];

/** 窄屏判定：断点与全局样式的 767px 对齐，环图据此收起外引线标签 */
const { width: winWidth } = useWindowSize();
const isNarrow = computed(() => winWidth.value <= 767);

const EMPTY_BOARD: TransportBoard = { stages: [], taskStatusCounts: [], transportOrderStatusCounts: [] };

/** 看板聚合数据 */
const board = ref<TransportBoard>({ ...EMPTY_BOARD });
const loading = ref(false);
const loadError = ref(false);

async function loadBoard() {
  loading.value = true;
  loadError.value = false;
  try {
    board.value = (await TransportBoardAPI.getBoard()) ?? { ...EMPTY_BOARD };
  } catch {
    loadError.value = true;
  } finally {
    loading.value = false;
  }
}

/** 状态中文名映射表：code→name 全部来自后端下发（枚举真源），前端不做状态码硬编码 */
const taskStatusNameMap = computed(() => new Map(board.value.taskStatusCounts.map((i) => [i.code, i.name])));
const orderStatusNameMap = computed(() => new Map(board.value.transportOrderStatusCounts.map((i) => [i.code, i.name])));
const taskStatusName = (code?: number) => (code == null ? "-" : taskStatusNameMap.value.get(code) ?? "未知");
const orderStatusName = (code?: number) => (code == null ? "-" : orderStatusNameMap.value.get(code) ?? "未知");

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 状态标签色（《14》状态色映射）：只按后端已下发的状态中文名归类，不引入新状态码 */
const STATUS_TAG_RULES: [RegExp, TagType][] = [
  [/拒收|失败|异常/, "danger"],
  [/取消|作废/, "info"],
  [/签收|完成/, "success"],
  [/待|新建|未/, "warning"],
  [/已装车|到达|进行中|运输|派送|出库|发车|在途/, "primary"],
];
const statusTagType = (name?: string): TagType =>
  STATUS_TAG_RULES.find(([pattern]) => pattern.test(name ?? ""))?.[1] ?? "info";

const driverNames = (row: { drivers?: { name?: string }[] }) =>
  row.drivers?.map((d) => d.name).filter(Boolean).join("、") || "-";

/** 状态分布饼图（0 计数项不进扇区，保持图例干净）
 *  narrow = 手机窄屏：画布只剩约 370px，外引线标签「名称 + 数值」两行必然互相压线并溢出，
 *  而各阶段数值在顶部六宫格里已有，环图只承担比例示意，故窄屏只留底部图例、放大半径。
 */
function buildPieOptions(items: StatusCount[], narrow: boolean): EChartsCoreOption {
  const data = items
    .filter((i) => (i.count ?? 0) > 0)
    .map((i) => ({ name: i.name, value: i.count, code: i.code }));
  return {
    color: CHART_COLORS,
    tooltip: { trigger: "item", formatter: "{b}：{c}（{d}%）" },
    legend: { type: "scroll", bottom: 0 },
    series: [
      {
        type: "pie",
        radius: narrow ? ["46%", "70%"] : ["42%", "68%"],
        center: narrow ? ["50%", "46%"] : ["50%", "44%"],
        avoidLabelOverlap: true,
        itemStyle: { borderRadius: 6, borderColor: "#fff", borderWidth: 2 },
        label: narrow ? { show: false } : { show: true, formatter: "{b}\n{c}" },
        labelLine: narrow ? { show: false } : { show: true },
        data,
      },
    ],
  };
}

const hasTaskChartData = computed(() => board.value.taskStatusCounts.some((i) => (i.count ?? 0) > 0));
const hasOrderChartData = computed(() => board.value.transportOrderStatusCounts.some((i) => (i.count ?? 0) > 0));
const taskChartOptions = computed(() => buildPieOptions(board.value.taskStatusCounts, isNarrow.value));
const orderChartOptions = computed(() => buildPieOptions(board.value.transportOrderStatusCounts, isNarrow.value));

/** 一级下钻抽屉：阶段卡/图表扇区点击进入 */
const drillVisible = ref(false);
const drillLoading = ref(false);
const drillStage = ref<BoardStage>();
const drillTotal = ref(0);
const drillQuery = ref({ page: 1, pageSize: 10 });
const taskRows = ref<TaskTransportRecord[]>([]);
const orderRows = ref<TransportOrderRecord[]>([]);

const drillTitle = computed(() => `${drillStage.value?.name ?? "明细"}下钻`);

function openDrill(stage: BoardStage) {
  drillStage.value = stage;
  drillVisible.value = true;
  drillQuery.value = { page: 1, pageSize: 10 };
  loadDrill();
}

async function loadDrill() {
  const stage = drillStage.value;
  if (!stage) return;
  drillLoading.value = true;
  try {
    const statuses = stage.drillStatuses ?? [];
    if (stage.drillType === "task") {
      const payload: TaskTransportPageQuery = { page: drillQuery.value.page, pageSize: drillQuery.value.pageSize };
      if (stage.drillField === "status" && statuses.length === 1) {
        payload.status = statuses[0];
      }
      const res = await TransportTaskAPI.page(payload);
      taskRows.value = res?.items ?? [];
      orderRows.value = [];
      drillTotal.value = res?.counts ?? 0;
    } else {
      const payload: TransportOrderPageQuery = { page: drillQuery.value.page, pageSize: drillQuery.value.pageSize };
      if (stage.drillField === "schedulingStatus" && statuses.length === 1) {
        payload.schedulingStatus = statuses[0];
      } else if (stage.drillField === "status" && statuses.length === 1) {
        payload.status = statuses[0];
      } else if (stage.drillField === "status" && statuses.length > 1) {
        payload.statusList = statuses;
      }
      const res = await TransportOrderAPI.page(payload);
      orderRows.value = res?.items ?? [];
      taskRows.value = [];
      drillTotal.value = res?.counts ?? 0;
    }
  } catch {
    // 失败由拦截器统一提示；清空旧数据避免残留上一阶段结果被误读为当前结果
    taskRows.value = [];
    orderRows.value = [];
    drillTotal.value = 0;
  } finally {
    drillLoading.value = false;
  }
}

function onDrillSizeChange() {
  drillQuery.value.page = 1;
  loadDrill();
}

/** 图表扇区点击下钻（code 由后端下发，前端不硬编码） */
function onChartClick(params: unknown, type: "task" | "transportOrder") {
  const data = (params as { data?: { code?: number; name?: string } })?.data;
  if (!data?.code) return;
  openDrill({
    key: type === "task" ? "TASK_STATUS" : "ORDER_STATUS",
    name: data.name ?? "状态明细",
    count: 0,
    drillType: type,
    drillField: "status",
    drillStatuses: [data.code],
  });
}

/** 二级详情抽屉 */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
/** 记录上次打开详情的加载函数，供失败后原样重试 */
const lastDetailLoader = ref<(() => Promise<void>) | undefined>(undefined);
const taskDetail = ref<TaskTransportDetail>();
const orderDetail = ref<TransportOrderDetail>();
const detailTitle = computed(() =>
  taskDetail.value ? `运输任务详情 · ${taskDetail.value.id}` : orderDetail.value ? `运单详情 · ${orderDetail.value.id}` : "详情"
);

async function openTaskDetail(row: TaskTransportRecord) {
  detailVisible.value = true;
  detailLoading.value = true;
  detailError.value = false;
  taskDetail.value = undefined;
  orderDetail.value = undefined;
  const loader = async () => {
    taskDetail.value = await TransportTaskAPI.getDetail(row.id);
  };
  lastDetailLoader.value = loader;
  try {
    await loader();
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

async function openOrderDetail(row: TransportOrderRecord) {
  detailVisible.value = true;
  detailLoading.value = true;
  detailError.value = false;
  orderDetail.value = undefined;
  taskDetail.value = undefined;
  const loader = async () => {
    orderDetail.value = await TransportOrderAPI.getDetail(row.id);
  };
  lastDetailLoader.value = loader;
  try {
    await loader();
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

/** 按上次打开的记录重试加载详情 */
async function retryLoadDetail(): Promise<void> {
  if (!lastDetailLoader.value) return;
  detailLoading.value = true;
  detailError.value = false;
  try {
    await lastDetailLoader.value();
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

const vehicleLocation = useVehicleLocationStore();
const liveTruckCount = computed(() => Object.keys(vehicleLocation.locations).length);

// ===== 路径地图（《88》M1.8：前 10 条运输任务批量沿道路规划） =====
const MAX_MAP_TASKS = 10;
const activeView = ref<"stats" | "map">("stats");
const mapLoading = ref(false);
const mapError = ref("");
const mapLines = ref<Array<{
  id: string;
  name: string;
  distanceKm: string;
  durationMin: string;
  fallback: boolean;
}>>([]);
let mapInstance: any = null;
let BMapGlobal: any = null;
let mapOverlays: any[] = [];
/** 围栏图层：地图就绪标志与 provider 引用（provider 供图层复用，不重复加载 SDK） */
const fenceLayerReady = ref(false);
const boardMapProvider = ref<MapProvider | null>(null);
const fenceCount = ref(0);

function cssVar(name: string, fallback: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback;
}

function clearMapOverlays() {
  for (const overlay of mapOverlays) {
    try {
      mapInstance?.removeOverlay?.(overlay);
    } catch {
      // 地图实例已销毁时忽略
    }
  }
  mapOverlays = [];
}

function addOverlay(overlay: any) {
  if (!mapInstance || !overlay) return;
  mapInstance.addOverlay(overlay);
  mapOverlays.push(overlay);
}

function onMapReady(payload: { provider: any; map: any }) {
  mapInstance = payload.map;
  BMapGlobal = (window as any).BMapGL;
  boardMapProvider.value = payload.provider ?? null;
  fenceLayerReady.value = true;
  void loadMapRoutes();
}

async function loadMapRoutes() {
  if (!mapInstance || !BMapGlobal) return;
  mapLoading.value = true;
  mapError.value = "";
  clearMapOverlays();
  mapLines.value = [];
  try {
    const page = await TransportTaskAPI.page({ page: 1, pageSize: MAX_MAP_TASKS });
    const tasks = page.items ?? [];
    if (!tasks.length) {
      mapError.value = "暂无运输任务";
      return;
    }
    const pointResults = await Promise.all(
      tasks.map(async (task) => {
        try {
          return { task, points: await TransportTaskAPI.getPoints(task.id) };
        } catch {
          return { task, points: [] };
        }
      })
    );
    const pairs: RoutePair[] = [];
    const meta: Array<{
      id: string;
      name: string;
      startBd: { lng: number; lat: number };
      endBd: { lng: number; lat: number };
    }> = [];
    for (const { task, points } of pointResults) {
      const valid = points.filter((p) => p.markerPoint?.lng && p.markerPoint?.lat);
      if (valid.length < 2) continue;
      const first = valid[0].markerPoint!;
      const last = valid[valid.length - 1].markerPoint!;
      const sLng = Number(first.lng);
      const sLat = Number(first.lat);
      const eLng = Number(last.lng);
      const eLat = Number(last.lat);
      if (![sLng, sLat, eLng, eLat].every(Number.isFinite)) continue;
      pairs.push({ origin: `${sLng},${sLat}`, destination: `${eLng},${eLat}` });
      meta.push({
        id: task.id,
        name: `${task.startAgency?.name ?? valid[0].name ?? "起点"} → ${task.endAgency?.name ?? valid[valid.length - 1].name ?? "终点"}`,
        startBd: wgs84ToBd09(sLng, sLat),
        endBd: wgs84ToBd09(eLng, eLat),
      });
    }
    if (!pairs.length) {
      mapError.value = "所选运输任务缺少起终点坐标";
      return;
    }
    const routes = await GeoAPI.drivingRouteBatch(pairs);
    const viewportPoints: any[] = [];
    routes.slice(0, meta.length).forEach((item, index) => {
      const info = meta[index];
      const route = item.route;
      const points = route?.polylinePoints?.filter((p) => Array.isArray(p) && p.length >= 2) ?? [];
      const fallback = Boolean(item.fallback || route?.isFallback || points.length < 2);
      const linePoints = fallback
        ? [info.startBd, info.endBd]
        : points.map(([lng, lat]) => ({ lng, lat }));
      if (linePoints.length >= 2) {
        addOverlay(new BMapGlobal.Polyline(
          linePoints.map((p) => new BMapGlobal.Point(p.lng, p.lat)),
          {
            strokeColor: fallback
              ? cssVar("--el-text-color-placeholder", "#8A93A0")
              : cssVar("--el-color-primary", "#CC0029"),
            strokeWeight: 3,
            strokeOpacity: 0.75,
            strokeStyle: fallback ? "dashed" : "solid",
          }
        ));
        for (const p of linePoints) viewportPoints.push(new BMapGlobal.Point(p.lng, p.lat));
      }
      addOverlay(new BMapGlobal.Marker(new BMapGlobal.Point(info.startBd.lng, info.startBd.lat)));
      addOverlay(new BMapGlobal.Marker(new BMapGlobal.Point(info.endBd.lng, info.endBd.lat)));
      const distanceKm = route?.distanceMeters ?? route?.distance;
      const durationMin = route?.durationSeconds ?? route?.duration;
      mapLines.value.push({
        id: info.id,
        name: info.name,
        distanceKm: distanceKm != null ? (Number(distanceKm) / 1000).toFixed(1) : "-",
        durationMin: durationMin != null ? Math.round(Number(durationMin) / 60).toString() : "-",
        fallback,
      });
    });
    if (viewportPoints.length) fitViewport(mapInstance, viewportPoints);
  } catch {
    mapError.value = "路径加载失败，请重试";
  } finally {
    mapLoading.value = false;
  }
}

onMounted(() => {
  void loadBoard();
  vehicleLocation.start();
});
onBeforeUnmount(() => {
  clearMapOverlays();
  mapInstance = null;
  vehicleLocation.stop();
});
</script>

<style lang="scss" scoped>
.board-toolbar {
  margin-bottom: 0;
}

.board-title {
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.board-subtitle {
  margin-left: var(--space-3);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.board-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 0;
  overflow: auto;
}

.board-view-switch {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  align-items: center;
  justify-content: space-between;
}

.board-map-card {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;

  &__header {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-3);
    align-items: center;
    justify-content: space-between;
  }

  &__hint {
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }

  &__empty {
    margin-block: var(--space-4);
  }

  &__wrap {
    width: 100%;
    /* 必须给确定高度：内部百度容器用 height:100%，百分比高度依赖父级确定值，
       只写 min-height 会让地图容器解析为 0 高（地图渲染成白板） */
    height: 320px;
    overflow: hidden;
    border-radius: var(--radius-xs);
  }

  &__map {
    width: 100%;
    height: 100%;
  }

  &__list {
    display: flex;
    flex-direction: column;
    gap: var(--space-2);
    margin-top: var(--space-3);
  }

  &__item {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-3);
    align-items: center;
    font-size: var(--font-body);
    color: var(--el-text-color-regular);
  }

  &__name {
    flex: 1 1 0;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__meta {
    flex-shrink: 0;
    font-variant-numeric: tabular-nums;
    color: var(--el-text-color-secondary);
  }
}

.board-error {
  flex: 1;
}

/* 六阶段流程条 */
.stage-row {
  flex-shrink: 0;
}

.stage-card {
  cursor: pointer;
  transition:
    transform 0.15s ease,
    box-shadow 0.15s ease;

  &:hover {
    transform: translateY(-2px);
  }

  :deep(.el-card__body) {
    padding: var(--space-3) var(--space-4);
  }

  &__head {
    display: flex;
    gap: var(--space-2);
    align-items: center;
  }

  &__index {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 20px;
    height: 20px;
    font-size: var(--font-tip);
    font-weight: var(--font-weight-semibold);
    color: var(--el-color-white);
    background: var(--el-color-primary);
    border-radius: 50%;
  }

  &__name {
    font-size: var(--font-body);
    font-weight: var(--font-weight-semibold);
    color: var(--el-text-color-primary);
  }

  &__count {
    margin-top: var(--space-2);
    font-size: var(--font-hero);
    font-weight: var(--font-weight-bold);
    font-variant-numeric: tabular-nums;
    line-height: 1;
    color: var(--el-color-primary);
  }

  &__hint {
    margin-top: var(--space-2);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }
}

/* 状态分布图表 */
.chart-row {
  flex-shrink: 0;
}

.chart-card {
  :deep(.el-card__body) {
    padding-top: var(--space-2);
  }
}

/* 下钻抽屉 */
.drill-body {
  position: relative;
  min-height: 100%;
}

.drill-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}

/* 二级详情抽屉 */
.detail-body {
  position: relative;
  min-height: 100%;
}

.detail-block {
  margin-top: var(--space-4);

  &__title {
    margin: var(--space-4) 0 var(--space-3);
    font-size: var(--font-body);
    font-weight: var(--font-weight-semibold);
    color: var(--el-text-color-primary);
  }
}
</style>

<style lang="scss">
/* 二级抽屉遮罩降浅（《14》§4.3.1 二级弹层侧滑面板感） */
.board-detail-modal {
  background: var(--el-overlay-color-lighter);
}
</style>
