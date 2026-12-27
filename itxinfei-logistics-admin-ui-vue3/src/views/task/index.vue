<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="任务号" prop="id">
          <el-input v-model="query.id" placeholder="请输入任务号" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="任务状态" prop="status">
          <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w150">
            <el-option
              v-for="item in TASK_STATUS_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="司机姓名" prop="driverName">
          <el-input v-model="query.driverName" placeholder="司机姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column prop="id" label="任务号" :min-width="isMobile ? 132 : 150" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.id }}</div>
              <!-- 手机端精简列：司机、车次车牌、线路并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">{{ driverNames(scope.row as TaskTransportRecord) }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.transportTrips?.name || "-" }} · {{ scope.row.truck?.licensePlate || "-" }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ routeText(scope.row as TaskTransportRecord) }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="司机" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ driverNames(scope.row as TaskTransportRecord) }}</template>
          </el-table-column>
          <!-- 车次与车牌合并双行，1280 下不再横向滚动 -->
          <el-table-column v-if="!isMobile" label="车次 / 车牌" min-width="140" show-overflow-tooltip align="center">
            <template #default="scope">
              <div>{{ scope.row.transportTrips?.name || "-" }}</div>
              <div class="page-text-sub">{{ scope.row.truck?.licensePlate || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="运输线路" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">{{ routeText(scope.row as TaskTransportRecord) }}</template>
          </el-table-column>
          <el-table-column prop="status" label="任务状态" :width="isMobile ? 88 : 90" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)">{{ statusLabel(scope.row.status) }}</el-tag>
              <div v-if="isMobile" class="page-text-sub">{{ formatShortTime(scope.row.planDepartureTime) }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="assignedStatus" label="分配状态" width="85" align="center">
            <template #default="scope">{{ assignedStatusLabel(scope.row.assignedStatus) }}</template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="planDepartureTime" label="计划发车" width="165" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.planDepartureTime || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 64 : 80" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row as TaskTransportRecord)">详情</el-button>
              </div>
            </template>
          </el-table-column>
        </AppTable>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <!-- 运输任务详情 -->
    <el-drawer v-model="detailVisible" title="运输任务详情" size="640px">
      <div v-loading="detailLoading" class="task-detail">
        <!-- 详情接口失败：显式错误态 + 重试，避免抽冠空白无反馈 -->
        <el-result
          v-if="detailError && !detail"
          icon="error"
          title="运输任务详情加载失败"
          sub-title="请检查网络后重试"
        >
          <template #extra>
            <el-button type="primary" @click="retryLoadDetail">重试</el-button>
          </template>
        </el-result>
        <template v-if="detail">
          <!-- 任务闭环：5 级状态步骤条（T-046） -->
          <div class="task-detail__block">
            <div class="task-detail__title">任务进度</div>
            <el-alert
              v-if="detail.status === TransportTaskStatus.CANCELLED"
              class="task-detail__cancel-alert"
              type="error"
              :closable="false"
              show-icon
              title="该任务已取消，流程终止"
            />
            <el-steps class="task-detail__steps" :active="taskStepActive" align-center finish-status="success">
              <el-step
                v-for="step in TASK_STEPS"
                :key="step.label"
                :title="step.label"
                :description="step.time"
                :status="step.status"
              />
            </el-steps>
          </div>

          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="任务号" :span="2">{{ detail.id }}</el-descriptions-item>
            <el-descriptions-item label="任务状态">
              <el-tag :type="statusTagType(detail.status)">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="分配状态">{{ assignedStatusLabel(detail.assignedStatus) }}</el-descriptions-item>
            <el-descriptions-item label="满载状态">{{ loadingStatusLabel(detail.loadingStatus) }}</el-descriptions-item>
            <el-descriptions-item label="运单数量">{{ detail.transportOrderCount ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="创建时间" :span="2">{{ detail.createTime || "-" }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="车辆信息" :column="2" border class="task-detail__block">
            <el-descriptions-item label="车牌号">{{ detail.truck?.licensePlate || "-" }}</el-descriptions-item>
            <el-descriptions-item label="品牌">{{ detail.truck?.brand || "-" }}</el-descriptions-item>
            <el-descriptions-item label="准载重量(kg)">{{ detail.truck?.allowableLoad ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="准载体积(m³)">{{ detail.truck?.allowableVolume ?? "-" }}</el-descriptions-item>
          </el-descriptions>

          <div class="task-detail__block">
            <div class="task-detail__title">司机信息</div>
            <AppTable :data="detail.drivers ?? []" border size="small">
              <el-table-column label="姓名" prop="name" min-width="100" align="center"/>
              <el-table-column label="手机号" min-width="130" align="center">
                <template #default="scope">{{ scope.row.mobile }}</template>
              </el-table-column>
              <el-table-column label="岗位" min-width="90" align="center">
                <template #default="scope">{{ scope.row.stationName || "-" }}</template>
              </el-table-column>
            </AppTable>
          </div>

          <el-descriptions title="车次信息" :column="2" border class="task-detail__block">
            <el-descriptions-item label="车次名称">{{ detail.transportTrips?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="周期">{{ detail.transportTrips?.periodName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划发车">{{ detail.transportTrips?.departureTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划到达">{{ detail.transportTrips?.arrivalTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="起始机构">{{ detail.startAgency?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="目的机构">{{ detail.endAgency?.name || "-" }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="时间节点" :column="2" border class="task-detail__block">
            <el-descriptions-item label="计划发车">{{ detail.planDepartureTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="实际发车">{{ detail.actualDepartureTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划到达">{{ detail.planArrivalTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="实际到达">{{ detail.actualArrivalTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划提货">{{ detail.planPickUpGoodsTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="实际提货">{{ detail.actualPickUpGoodsTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划交付">{{ detail.planDeliveryTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="实际交付">{{ detail.actualDeliveryTime || "-" }}</el-descriptions-item>
          </el-descriptions>

          <div v-if="pointRows.length" class="task-detail__block">
            <div class="task-detail__title">途经点（{{ pointRows.length }}）</div>
            <AppTable :data="pointRows" border size="small">
              <el-table-column label="途经点" prop="name" min-width="180" show-overflow-tooltip align="center"/>
              <el-table-column label="经度" prop="lng" width="150" align="center"/>
              <el-table-column label="纬度" prop="lat" width="150" align="center"/>
            </AppTable>
            <ECharts :options="pointMapOption" width="100%" height="280px" class="task-detail__map" />
          </div>

          <!-- 配载信息（C8《77》T5b）：方案号/装载率/封签号/扫码进度，方案由 BFF 按任务聚合，未配载不展示 -->
          <div v-if="loadPlan || loadPlanError" class="task-detail__block">
            <div class="task-detail__title">配载信息</div>
            <el-alert
              v-if="loadPlanError"
              type="warning"
              :closable="false"
              show-icon
              title="配载信息加载失败"
              description="请稍后重试，或在「配载方案」列表按任务号查询"
            />
            <template v-else-if="loadPlan">
              <el-descriptions :column="2" border size="small">
                <el-descriptions-item label="方案号" :span="2">{{ loadPlan.planNo || "-" }}</el-descriptions-item>
                <el-descriptions-item label="方案状态">
                  <el-tag :type="planStatusTagType(loadPlan.status)" size="small">{{ planStatusLabel(loadPlan.status) }}</el-tag>
                </el-descriptions-item>
                <el-descriptions-item label="来源">{{ planSourceLabel(loadPlan.source) }}</el-descriptions-item>
                <el-descriptions-item label="装载状态">{{ loadingStatusLabel(loadPlan.loadingStatus) }}</el-descriptions-item>
                <el-descriptions-item label="封签号">{{ loadPlan.sealNo || "未封签" }}</el-descriptions-item>
                <el-descriptions-item label="计划件数 / 已装">{{ planQtyText }}</el-descriptions-item>
                <el-descriptions-item label="重量利用率">{{ planPercentText(loadPlan.weightUtilization) }}</el-descriptions-item>
                <el-descriptions-item label="容积利用率">{{ planPercentText(loadPlan.volumeUtilization) }}</el-descriptions-item>
                <el-descriptions-item label="计划 / 已装重量(kg)" :span="2">{{ planWeightText }}</el-descriptions-item>
                <el-descriptions-item label="计划 / 已装体积(m³)" :span="2">{{ planVolumeText }}</el-descriptions-item>
              </el-descriptions>

              <div class="task-detail__scan">
                <span>扫码进度：已装 {{ scanStats.loadedQuantity }}/{{ scanStats.plannedQuantity }} 件</span>
                <el-progress :percentage="scanStats.percent" :stroke-width="12" />
                <span class="task-detail__scan-counts">
                  待装 {{ scanStats.waiting }} · 已装 {{ scanStats.loaded }} · 异常 {{ scanStats.exception }} · 豁免 {{ scanStats.exempt }}
                </span>
              </div>

              <AppTable :data="planOrderRows" border size="small" class="task-detail__plan-table">
                <el-table-column label="装车顺序" prop="loadSeq" width="90" align="center" />
                <el-table-column label="订单ID" min-width="150" show-overflow-tooltip align="center">
                  <template #default="scope">{{ scope.row.transportOrderId || scope.row.orderId || "-" }}</template>
                </el-table-column>
                <el-table-column label="货物" prop="cargoName" min-width="140" show-overflow-tooltip align="center"/>
                <el-table-column label="计划" prop="plannedQuantity" width="80" align="center" />
                <el-table-column label="已装" prop="loadedQuantity" width="80" align="center" />
                <el-table-column label="状态" width="90" align="center">
                  <template #default="scope">
                    <el-tag :type="loadOrderStatusTagType(scope.row.loadStatus)" size="small">
                      {{ loadOrderStatusLabel(scope.row.loadStatus) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <template #empty>
                  <el-empty description="暂无装车清单" :image-size="60" />
                </template>
              </AppTable>
            </template>
          </div>

          <div v-if="detail.transportOrders?.length" class="task-detail__block">
            <div class="task-detail__title">关联运单（{{ detail.transportOrders.length }}）</div>
            <div class="task-detail__orders">
              <el-tag
                v-for="item in detail.transportOrders"
                :key="item.id"
                class="task-detail__order-tag"
                type="info"
              >
                {{ item.id }}
              </el-tag>
            </div>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { formatShortTime } from "@/utils/format";
import { overlayDict } from "@/utils/dict-overlay";
import * as echarts from "echarts/core";
import { ScatterChart } from "echarts/charts";
import chinaGeoJSON from "@/views/bigscreen/assets/chinaGeoJSON.json";
import ECharts from "@/components/ECharts/index.vue";
import TransportTaskAPI from "@/api/transport-task";
import {
  TransportTaskStatus,
  AssignedStatus,
  LoadingStatus,
  type TaskTransportRecord,
  type TaskTransportDetail,
  type TaskTransportPageQuery,
  type TransportPoint,
} from "@/api/transport-task";
import LoadPlanAPI, {
  LoadPlanStatus,
  LoadPlanSource,
  LoadOrderStatus,
  type LoadPlan,
} from "@/api/load-plan";

// echarts/core 为模块单例：此处 registerMap 与全局 ECharts 组件共享同一份注册表，
// 必须在模块求值阶段（早于组件 mounted）完成 china 地图注册，供 geo 坐标系散点使用。
echarts.registerMap("china", chinaGeoJSON as never);
// 途经点散点需按需注册 ScatterChart，复用 echarts/core 单例。
echarts.use([ScatterChart]);

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 任务状态选项（搜索下拉 + 标签）；中文名可被后台字典 task_status 覆盖 */
const TASK_STATUS_OPTIONS_BASE: { value: TransportTaskStatus; label: string; type: TagType }[] = [
  { value: TransportTaskStatus.PENDING, label: "待执行", type: "warning" },
  { value: TransportTaskStatus.PROCESSING, label: "进行中", type: "primary" },
  { value: TransportTaskStatus.TO_CONFIRM, label: "待确认", type: "warning" },
  { value: TransportTaskStatus.FINISHED, label: "已完成", type: "success" },
  { value: TransportTaskStatus.CANCELLED, label: "已取消", type: "info" },
];

const TASK_STATUS_OPTIONS = computed(() => overlayDict("task_status", TASK_STATUS_OPTIONS_BASE));

const statusLabel = (status?: number) =>
  TASK_STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const statusTagType = (status?: number): TagType =>
  TASK_STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";

const assignedStatusLabel = (status?: number) =>
  ({
    [AssignedStatus.UNASSIGNED]: "待分配",
    [AssignedStatus.ASSIGNED]: "已分配",
    [AssignedStatus.MANUAL]: "待人工分配",
  } as Record<number, string>)[status ?? -1] ?? "-";
const loadingStatusLabel = (status?: number) =>
  (
    {
      [LoadingStatus.EMPTY]: "空载",
      [LoadingStatus.HALF]: "半载",
      [LoadingStatus.FULL]: "满载",
    } as Record<number, string>
  )[status ?? -1] ?? "-";

/** 配载方案状态选项（与 api/load-plan 枚举同口径） */
const PLAN_STATUS_OPTIONS: { value: LoadPlanStatus; label: string; type: TagType }[] = [
  { value: LoadPlanStatus.PENDING_MANUAL, label: "待人工", type: "warning" },
  { value: LoadPlanStatus.CONFIRMED, label: "已确认", type: "primary" },
  { value: LoadPlanStatus.LOADING, label: "装车中", type: "primary" },
  { value: LoadPlanStatus.SEALED, label: "已封签", type: "success" },
  { value: LoadPlanStatus.DEPARTED, label: "已发车", type: "primary" },
  { value: LoadPlanStatus.UNLOADED, label: "已卸车", type: "info" },
  { value: LoadPlanStatus.CANCELLED, label: "已取消", type: "info" },
];
const planStatusLabel = (status?: number) =>
  PLAN_STATUS_OPTIONS.find((item) => item.value === status)?.label ?? "未知";
const planStatusTagType = (status?: number): TagType =>
  PLAN_STATUS_OPTIONS.find((item) => item.value === status)?.type ?? "info";

const planSourceLabel = (source?: number) =>
  (
    {
      [LoadPlanSource.AUTO]: "自动调度",
      [LoadPlanSource.MANUAL]: "人工调度",
    } as Record<number, string>
  )[source ?? -1] ?? "-";

/** 清单装车状态选项（0待装 1已装 2异常 3人工豁免） */
const LOAD_ORDER_STATUS_OPTIONS: { value: LoadOrderStatus; label: string; type: TagType }[] = [
  { value: LoadOrderStatus.WAITING, label: "待装", type: "info" },
  { value: LoadOrderStatus.LOADED, label: "已装", type: "success" },
  { value: LoadOrderStatus.EXCEPTION, label: "异常", type: "danger" },
  { value: LoadOrderStatus.MANUAL_EXEMPT, label: "豁免", type: "warning" },
];
const loadOrderStatusLabel = (status?: number) =>
  LOAD_ORDER_STATUS_OPTIONS.find((item) => item.value === status)?.label ?? "未知";
const loadOrderStatusTagType = (status?: number): TagType =>
  LOAD_ORDER_STATUS_OPTIONS.find((item) => item.value === status)?.type ?? "info";

/** 利用率字段后端已是百分数（如 78.50），补百分号展示，空值给“-” */
const planPercentText = (value?: number) =>
  value == null ? "-" : `${Number(value).toFixed(1)}%`;

/** 司机姓名拼接（任务可绑定多个司机） */
const driverNames = (row: TaskTransportRecord) =>
  (row.drivers ?? []).map((item) => item.name).filter(Boolean).join("、") || "-";
/** 起始→目的机构 */
const routeText = (row: TaskTransportRecord) => {
  const start = row.startAgency?.name;
  const end = row.endAgency?.name;
  if (!start && !end) return "-";
  return `${start ?? ""} → ${end ?? ""}`;
};

function getCssVar(name: string, fallback: string) {
  if (typeof window === "undefined") return fallback;
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback;
}

/** 查询与列表状态 */
const isMobile = useIsMobile();
const loading = ref(false);
const loadError = ref(false);
const list = ref<TaskTransportRecord[]>([]);
const total = ref(0);
const query = ref<TaskTransportPageQuery>({ page: 1, pageSize: 10 });

/** 组装请求体：剔除空字符串/空值，仅提交有效过滤条件 */
function buildPayload(): TaskTransportPageQuery {
  const { page, pageSize, ...filters } = query.value;
  const payload: TaskTransportPageQuery = { page, pageSize };
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== "" && value !== null && value !== undefined) {
      (payload as unknown as Record<string, unknown>)[key] = value;
    }
  });
  return payload;
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await TransportTaskAPI.page(buildPayload());
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
  } catch {
    // 加载失败由拦截器统一提示；清空旧数据并置错误态
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.value.page = 1;
  loadList();
}

function handleReset() {
  query.value = { page: 1, pageSize: 10 };
  loadList();
}

/** 详情 */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
/** 最近一次打开的任务 id，供错误态重试用 */
let lastDetailTaskId = "";
const detail = ref<TaskTransportDetail>();
/** 途经点（GET /point/{id}） */
const points = ref<TransportPoint[]>([]);

/** 配载方案（C8 T5b）：任务未配载时为 undefined（区块不展示）；加载失败单独标记，避免静默 */
const loadPlan = ref<LoadPlan>();
const loadPlanError = ref(false);

/** 装车清单按装车顺序排序（loadSeq 缺失按原序） */
const planOrderRows = computed(() =>
  [...(loadPlan.value?.orders ?? [])].sort(
    (a, b) => (a.loadSeq ?? 0) - (b.loadSeq ?? 0)
  )
);

const planQtyText = computed(() => {
  const p = loadPlan.value;
  return p ? `${p.plannedQuantity ?? 0} / ${p.loadedQuantity ?? 0}` : "-";
});
const planWeightText = computed(() => {
  const p = loadPlan.value;
  return p ? `${p.plannedWeight ?? "-"} / ${p.loadedWeight ?? "-"}` : "-";
});
const planVolumeText = computed(() => {
  const p = loadPlan.value;
  return p ? `${p.plannedVolume ?? "-"} / ${p.loadedVolume ?? "-"}` : "-";
});

/** 扫码进度：优先按清单逐行统计；无清单时退回方案主表快照，避免出现 0/0 */
const scanStats = computed(() => {
  const orders = loadPlan.value?.orders ?? [];
  let waiting = 0;
  let loaded = 0;
  let exception = 0;
  let exempt = 0;
  if (orders.length > 0) {
    for (const order of orders) {
      switch (order.loadStatus) {
        case LoadOrderStatus.WAITING:
          waiting++;
          break;
        case LoadOrderStatus.LOADED:
          loaded++;
          break;
        case LoadOrderStatus.EXCEPTION:
          exception++;
          break;
        case LoadOrderStatus.MANUAL_EXEMPT:
          exempt++;
          break;
        default:
          break;
      }
    }
  }
  const plannedQuantity =
    orders.length > 0
      ? orders.reduce((sum, o) => sum + (o.plannedQuantity ?? 0), 0)
      : (loadPlan.value?.plannedQuantity ?? 0);
  const loadedQuantity =
    orders.length > 0
      ? orders.reduce((sum, o) => sum + (o.loadedQuantity ?? 0), 0)
      : (loadPlan.value?.loadedQuantity ?? 0);
  const percent =
    plannedQuantity > 0 ? Math.round((loadedQuantity / plannedQuantity) * 100) : 0;
  return { waiting, loaded, exception, exempt, plannedQuantity, loadedQuantity, percent };
});

/** 途经点摊平视图：后端返回嵌套 markerPoint，表格与地图按扁平 lng/lat 取值 */
const pointRows = computed(() =>
  points.value.map((p) => ({
    name: p.name ?? "-",
    lng: p.markerPoint?.lng ?? "",
    lat: p.markerPoint?.lat ?? "",
  }))
);

/** 任务进度步骤条（T-046）：4 个主节点按实际时间推进；已取消时流程终止（顶部 alert 提示，步骤停驻） */
type TaskStep = { label: string; time: string; status: "success" | "process" | "wait" | "error" };

const TASK_STEPS = computed<TaskStep[]>(() => {
  const d = detail.value;
  const cancelled = d?.status === TransportTaskStatus.CANCELLED;
  const steps: { label: string; time: string }[] = [
    { label: "待执行", time: d?.createTime ?? "" },
    { label: "提货发车", time: d?.actualPickUpGoodsTime || d?.actualDepartureTime || "" },
    { label: "到达待确认", time: d?.actualArrivalTime ?? "" },
    { label: "交付完成", time: d?.actualDeliveryTime ?? "" },
  ];
  return steps.map(({ label, time }) => ({
    label,
    time,
    status: cancelled ? "wait" : time ? "success" : "wait",
  }));
});

/** 当前推进到的步骤下标：待执行 0 / 进行中 1 / 待确认 2 / 已完成 3；已取消停在 0（由 alert 承载语义） */
const taskStepActive = computed(() => {
  const s = detail.value?.status;
  if (s === TransportTaskStatus.PROCESSING) return 1;
  if (s === TransportTaskStatus.TO_CONFIRM) return 2;
  if (s === TransportTaskStatus.FINISHED) return 4;
  return 0;
});

/** 途经点地图预览：仅取有效经纬度，绘制在中国地图 geo 坐标系上的散点 */
const pointMapOption = computed<echarts.EChartsCoreOption>(() => {
  const data = pointRows.value
    .map((p) => {
      const lng = Number(p.lng);
      const lat = Number(p.lat);
      if (!Number.isFinite(lng) || !Number.isFinite(lat)) return null;
      return { name: p.name || `${lng},${lat}`, value: [lng, lat] as [number, number] };
    })
    .filter(
      (x): x is { name: string; value: [number, number] } => x !== null
    );

  return {
    tooltip: {
      trigger: "item",
      formatter: (params: { name?: string; value?: number[] }) =>
        params.value
          ? `${params.name}<br/>经度：${params.value[0]}<br/>纬度：${params.value[1]}`
          : `${params.name}`,
    },
    geo: {
      map: "china",
      roam: true,
      zoom: 1.1,
      label: { show: false },
      itemStyle: { areaColor: "#f5f6f8", borderColor: "#cfd4dc" },
      emphasis: { itemStyle: { areaColor: "#e8eaed" }, label: { show: false } },
    },
    series: [
      {
        type: "scatter",
        coordinateSystem: "geo",
        data,
        symbolSize: 10,
        label: {
          show: true,
          formatter: "{b}",
          position: "right",
          fontSize: 12,
          color: "#303133",
        },
        itemStyle: { color: getCssVar("--el-color-primary", "#CC0029") },
      },
    ],
  };
});

async function openDetail(row: TaskTransportRecord) {
  detailVisible.value = true;
  detailLoading.value = true;
  detailError.value = false;
  lastDetailTaskId = row.id;
  detail.value = undefined;
  points.value = [];
  loadPlan.value = undefined;
  loadPlanError.value = false;
  try {
    const [detailRes, pointsRes] = await Promise.all([
      TransportTaskAPI.getDetail(row.id),
      TransportTaskAPI.getPoints(row.id),
    ]);
    detail.value = detailRes;
    points.value = pointsRes ?? [];
    // 配载方案不存在（data=null）是正常态；请求本身失败要显式标记，不静默
    try {
      loadPlan.value = (await LoadPlanAPI.byTask(row.id)) ?? undefined;
    } catch {
      loadPlanError.value = true;
    }
  } catch {
    // 主详情失败：拦截器已弹提示，这里标记错误态供模板渲染重试入口
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

/** 错误态重试：用最近一次任务 id 重新拉取详情 */
function retryLoadDetail() {
  if (!lastDetailTaskId) {
    return;
  }
  openDetail({ id: lastDetailTaskId } as TaskTransportRecord);
}

onMounted(loadList);
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 运输任务详情抽屉：容器作为 loading 遮罩定位上下文；区块留白；自定义标题；关联运单标签 flex 换行 */
.task-detail {
  position: relative;
  min-height: 100%;
}

.task-detail__block {
  margin-top: var(--space-4);
}

.task-detail__title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.task-detail__orders {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.task-detail__order-tag {
  margin: 0;
}

/* 途经点地图预览：在表格下方给出地理散点，限制高度避免撑爆抽屉 */
.task-detail__map {
  margin-top: var(--space-3);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-xs);
}

/* 任务进度步骤条（T-046）：与描述区块视觉密度一致；已取消提示条与步骤条留白 */
.task-detail__steps {
  margin: var(--space-2) 0 var(--space-1);
}

.task-detail__cancel-alert {
  margin-bottom: var(--space-2);
}

/* 配载信息（C8 T5b）：扫码进度文本与状态统计弱化；清单表与描述区块留白 */
.task-detail__scan {
  margin-top: var(--space-3);
}

.task-detail__scan-counts {
  display: inline-block;
  margin-top: var(--space-2);
  font-size: var(--font-tip);
  color: var(--text-aux);
}

.task-detail__plan-table {
  margin-top: var(--space-3);
}
</style>
