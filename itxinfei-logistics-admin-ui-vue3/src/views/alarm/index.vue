<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent>
            <el-form-item label="运输任务ID" prop="transportTaskId">
              <el-input
                v-model="query.transportTaskId"
                placeholder="精确匹配运输任务ID"
                clearable
                class="field-w200"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="告警类型" prop="alarmType">
              <el-select v-model="query.alarmType" placeholder="全部类型" clearable class="field-w160">
                <el-option-group v-for="group in ALARM_TYPE_GROUPS" :key="group.label" :label="group.label">
                  <el-option v-for="item in group.options" :key="item.key" :value="item.key" :label="item.label" />
                </el-option-group>
              </el-select>
            </el-form-item>
            <el-form-item label="处理状态" prop="status">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w120">
                <el-option label="未处理" :value="AlarmHandleStatus.PENDING" />
                <el-option label="已处理" :value="AlarmHandleStatus.HANDLED" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-tag type="danger" effect="light">未处理 {{ pendingCount }} 条</el-tag>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败" :image-size="56">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无告警记录" :image-size="56" />
          </template>
          <!-- 车辆与上报人合并双行、去掉序号列，1280 下不再横向滚动 -->
          <el-table-column label="告警类型" :width="isMobile ? 108 : 109" align="center">
            <template #default="scope">
              <el-tag :type="alarmTagType(scope.row.alarmType)" size="small">
                {{ alarmTypeText(scope.row.alarmType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="transportTaskId" label="运输任务" width="142" show-overflow-tooltip align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.transportTaskId || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="车辆 / 上报人" min-width="114" show-overflow-tooltip align="center">
            <template #default="scope">
              <!-- 车辆优先显示车牌（查询时富化），查不到回落 ID；上报人优先显示姓名，回落 ID -->
              <div class="page-cell-nowrap">{{ scope.row.truckPlate || scope.row.truckId || "-" }}</div>
              <div class="page-text-sub page-cell-nowrap">{{ scope.row.reporterName || scope.row.driverId || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="alarmContent" label="告警内容" :min-width="isMobile ? 116 : 146" show-overflow-tooltip align="center">
            <template #default="scope">
              <div>{{ scope.row.alarmContent || "-" }}</div>
              <!-- 手机端精简列：车辆上报人、位置、任务时间、处理状态并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.truckPlate || scope.row.truckId || "-" }} · {{ scope.row.reporterName || scope.row.driverId || "-" }}</div>
              <div v-if="isMobile" class="page-text-sub">
                <span
                  v-if="hasLocation(scope.row as AlarmRecord)"
                  class="alarm-page__loc"
                  :title="locationText(scope.row as AlarmRecord)"
                  @click="openLocation(scope.row as AlarmRecord)"
                  >{{ locationText(scope.row as AlarmRecord) }}</span
                >
                <span v-else>-</span>
              </div>
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.transportTaskId || "-" }} · {{ formatShortTime(scope.row.alarmTime) }}</div>
              <div v-if="isMobile" class="page-text-sub">
                <el-tag :type="scope.row.status === AlarmHandleStatus.HANDLED ? 'success' : 'danger'" size="small">
                  {{ scope.row.status === AlarmHandleStatus.HANDLED ? "已处理" : "未处理" }}
                </el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="告警位置" min-width="146" show-overflow-tooltip align="center">
            <template #default="scope">
              <span
                v-if="hasLocation(scope.row as AlarmRecord)"
                class="alarm-page__loc"
                :title="locationText(scope.row as AlarmRecord)"
                @click="openLocation(scope.row as AlarmRecord)"
                >{{ locationText(scope.row as AlarmRecord) }}</span
              >
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="告警时间" width="163" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ formatTime(scope.row.alarmTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="处理状态" width="85" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.status === AlarmHandleStatus.HANDLED ? 'success' : 'danger'" size="small">
                {{ scope.row.status === AlarmHandleStatus.HANDLED ? "已处理" : "未处理" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 92 : 95" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.status === AlarmHandleStatus.PENDING"
                v-hasPerm="'alarm:handle'"
                type="primary"
                link
                size="small"
                :loading="handlingId === scope.row.id"
                :disabled="handlingId !== undefined && handlingId !== scope.row.id"
                @click="handleMarkHandled(scope.row as AlarmRecord)"
                >标记已处理</el-button
              >
              <span v-else class="alarm-page__done">-</span>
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

    <!-- 告警位置弹窗：destroy-on-close 保证每次打开都是干净的地图实例与标注 -->
    <el-dialog v-model="locDialogVisible" title="告警位置" width="720px" append-to-body destroy-on-close>
      <MapContainer class="alarm-page__map" @ready="onLocMapReady" />
      <!-- 电子围栏图层：进入/离开围栏类告警强调触发围栏边界（fenceId 命中项加粗描边） -->
      <FenceLayer
        v-if="locMapReady"
        :map="locMapInstance"
        :provider="locMapProvider"
        source="agency"
        :focus-fence-id="currentRow?.fenceId"
      />
      <div class="alarm-page__loc-meta">
        <div class="alarm-page__loc-address">
          {{ locAddress || (locAddressLoading ? "定位解析中…" : isDemoMode ? "演示环境未接入地图地址解析，请参考经纬度" : "未能解析出地址，请参考经纬度") }}
        </div>
        <div class="page-text-sub alarm-page__loc-coords">{{ locCoordsText }}</div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { formatShortTime } from "@/utils/format";
import AlarmAPI from "@/api/alarm";
import TruckAPI from "@/api/truck";
import MapContainer from "@/components/MapContainer/index.vue";
import FenceLayer from "@/components/FenceLayer/index.vue";
import MapConfigAPI from "@/api/map-config";
import { isDemo } from "@/demo";
import { createMapProvider, type MapProvider } from "@/utils/map";
import {
  AlarmHandleStatus,
  AlarmTypeKey,
  GPS_ALARM_TYPES,
  MANUAL_ALARM_TYPES,
  alarmTypeKeyOf,
  alarmTypeText,
  isGpsAlarm,
  type AlarmRecord,
  type AlarmPageQuery,
} from "@/api/alarm";

/** 告警类型下拉分组（查询传语义码字符串） */
const ALARM_TYPE_GROUPS = [
  { label: "GPS 自动告警", options: GPS_ALARM_TYPES },
  { label: "人工上报", options: MANUAL_ALARM_TYPES },
];

/** 超速用 danger 突出，其余 GPS 用 warning，人工上报用 info */
function alarmTagType(code: number): "danger" | "warning" | "info" {
  if (alarmTypeKeyOf(code) === AlarmTypeKey.SPEED_OVER) {
    return "danger";
  }
  return isGpsAlarm(code) ? "warning" : "info";
}

/** 告警坐标为 GPS 设备上报的 WGS84（与档案/轨迹口径一致），展示与逆编码均按此处理 */
function hasLocation(row: AlarmRecord): boolean {
  const lng = Number(row.longitude);
  const lat = Number(row.latitude);
  return Number.isFinite(lng) && Number.isFinite(lat) && (lng !== 0 || lat !== 0);
}

/** 经纬度均为空时显示 -；去尾零避免 "114.400000" 式展示 */
function formatLocation(row: AlarmRecord): string {
  if (!hasLocation(row)) {
    return "-";
  }
  const trim = (v?: string | number | null) => {
    if (v == null || v === "") return "-";
    const num = Number(v);
    return Number.isFinite(num) ? String(num) : String(v);
  };
  return `${trim(row.longitude)}, ${trim(row.latitude)}`;
}

/** 逆编码地址缓存：key 为规整坐标（跨页/翻页复用）；空串表示已尝试且失败，不再重试 */
const addressByCoord = reactive<Record<string, string>>({});

function coordKey(row: AlarmRecord): string {
  if (!hasLocation(row)) {
    return "";
  }
  return `${Number(row.longitude)},${Number(row.latitude)}`;
}

/** 位置列展示：逆编码地址优先，未解析/失败回落经纬度 */
function locationText(row: AlarmRecord): string {
  return addressByCoord[coordKey(row)] || formatLocation(row);
}

/** 列表回填用 provider（SDK 全局单例，与 MapContainer 的加载互不冲突）；AK 未配置等失败返回 null 降级 */
let geoProvider: MapProvider | null = null;
/** 演示模式没有可用 AK，地址解析直接降级，模板据此给演示口径文案 */
const isDemoMode = isDemo;
async function ensureGeoProvider(): Promise<MapProvider | null> {
  if (isDemoMode) {
    return null;
  }
  if (geoProvider) {
    return geoProvider;
  }
  try {
    const { ak, vendor } = await MapConfigAPI.get();
    const provider = createMapProvider(vendor);
    await provider.load(ak);
    geoProvider = provider;
  } catch {
    geoProvider = null;
  }
  return geoProvider;
}

async function resolveAddressWith(provider: MapProvider, row: AlarmRecord): Promise<string> {
  const key = coordKey(row);
  if (!key || !provider.reverseGeocode) {
    return "";
  }
  try {
    const address = await provider.reverseGeocode({ lng: Number(row.longitude), lat: Number(row.latitude) });
    addressByCoord[key] = address;
    return address;
  } catch {
    addressByCoord[key] = "";
    return "";
  }
}

/** 当前页有坐标的行逐条逆编码回填（异步不阻塞列表），一页 ≤100 条串行请求无 QPS 压力 */
async function reverseGeocodeRows(rows: AlarmRecord[]) {
  const provider = await ensureGeoProvider();
  if (!provider?.reverseGeocode) {
    return;
  }
  for (const row of rows) {
    if (hasLocation(row) && !addressByCoord[coordKey(row)]) {
      await resolveAddressWith(provider, row);
    }
  }
}

// ===== 告警位置弹窗 =====
const locDialogVisible = ref(false);
const currentRow = ref<AlarmRecord | null>(null);
const locAddress = ref("");
const locAddressLoading = ref(false);
const locCoordsText = ref("-");
/** 弹窗地图与 provider：供电子围栏图层复用（SDK 全局单例，不重复加载） */
const locMapReady = ref(false);
const locMapInstance = ref<any>(null);
const locMapProvider = ref<MapProvider | null>(null);

function openLocation(row: AlarmRecord) {
  currentRow.value = row;
  // 弹窗 destroy-on-close：先清就绪标志，避免上一次的围栏图层挂到新地图实例上
  locMapReady.value = false;
  locMapInstance.value = null;
  locAddress.value = addressByCoord[coordKey(row)] || "";
  // 演示模式没有地图与地址解析能力，直接落到文案，避免一直停在"定位解析中…"
  locAddressLoading.value = isDemoMode ? false : !locAddress.value;
  locCoordsText.value = formatLocation(row);
  locDialogVisible.value = true;
}

/** 从 CSS 变量取实际色值（覆盖物为 DOM 渲染，内联 var() 不生效，与在途监控同口径） */
function getCssVar(name: string, fallback: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name)?.trim() || fallback;
}

/** 弹窗地图就绪：按车牌标注告警点并放大到街道级；无缓存地址时顺带补一次逆编码 */
function onLocMapReady({ provider, map }: { provider: MapProvider; map: any }) {
  locMapInstance.value = map;
  locMapProvider.value = provider;
  locMapReady.value = true;
  const row = currentRow.value;
  if (!row || !hasLocation(row)) {
    return;
  }
  const point = provider.toVendorCoord(Number(row.longitude), Number(row.latitude));
  provider.createLabeledMarker(map, point, row.truckPlate || "告警位置", {
    background: getCssVar("--brand", "#CC0029"),
  });
  // panTo 为动画平移，弹窗容器刚就绪时可能不推进导致标注落在视口外，用无动画瞬时定位
  provider.centerAndZoom(map, point, 15);
  if (!locAddress.value) {
    resolveAddressWith(provider, row).then((address) => {
      locAddress.value = address;
      locAddressLoading.value = false;
    });
  }
}

/**
 * 时间展示兼容：正常为 yyyy-MM-dd HH:mm:ss 字符串；
 * 若 Jackson 输出 ISO 带 T 形式则规整为空格，兜底支持 JSR-310 数组形态
 */
function formatTime(value?: string | number[] | null): string {
  if (value === null || value === undefined || value === "") {
    return "-";
  }
  if (Array.isArray(value)) {
    const [y, m, d, h = 0, min = 0, s = 0] = value;
    const pad = (n: number) => String(n).padStart(2, "0");
    return `${y}-${pad(m)}-${pad(d)} ${pad(h)}:${pad(min)}:${pad(s)}`;
  }
  return String(value).replace("T", " ").slice(0, 19);
}

/** 查询与列表状态 */
const isMobile = useIsMobile();
const loading = ref(false);
const loadError = ref(false);
const list = ref<AlarmRecord[]>([]);
const total = ref(0);
const pendingCount = ref(0);
/** 正在标记处理的记录 id：行按钮 loading + 其他行禁用，防重复提交 */
const handlingId = ref<string>();
const query = ref<AlarmPageQuery>({ page: 1, pageSize: 10 });

/** 组装查询参数：剔除空字符串/空值，仅提交有效过滤条件 */
function buildParams(): AlarmPageQuery {
  const { page, pageSize, ...filters } = query.value;
  const params: AlarmPageQuery = { page, pageSize };
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== "" && value !== null && value !== undefined) {
      (params as unknown as Record<string, unknown>)[key] = value;
    }
  });
  return params;
}

/**
 * 车牌富化映射缓存（一次拉全量车辆，id → 车牌）。
 * 说明：告警服务只返回 truckId，展示层需要车牌；直接调车辆服务跨服务
 * Same-Token 在部分环境对不齐（fail-open 回落），故在管理端聚合层补车牌，
 * 复用车辆管理已有的分页接口，失败时列表照常显示 truckId。
 */
let plateMap: Record<string, string> | null = null;

async function ensurePlateMap() {
  if (plateMap !== null) {
    return;
  }
  plateMap = {};
  try {
    const res = await TruckAPI.page({ page: 1, pageSize: 200 });
    (res?.items ?? []).forEach((truck) => {
      if (truck.id && truck.licensePlate) {
        plateMap![truck.id] = truck.licensePlate;
      }
    });
  } catch {
    // 车辆列表拉取失败：保持空映射，列表显示 truckId，不阻断告警主流程
    plateMap = {};
  }
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await AlarmAPI.page(buildParams());
    list.value = res?.items ?? [];
    total.value = res?.total ?? 0;
    if (list.value.some((row) => row.truckId)) {
      await ensurePlateMap();
      list.value.forEach((row) => {
        if (row.truckId && plateMap && plateMap[row.truckId]) {
          row.truckPlate = plateMap[row.truckId];
        }
      });
    }
    // 地址回填异步进行：列表先按经纬度渲染，解析完成原位更新
    reverseGeocodeRows(list.value);
  } catch {
    // 错误提示由请求拦截器统一弹出；清空旧数据并置错误态
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/** 未处理总数（独立于列表过滤条件，始终查 status=0）；失败保留上次数值 */
async function loadPendingCount() {
  try {
    const res = await AlarmAPI.page({ page: 1, pageSize: 1, status: AlarmHandleStatus.PENDING });
    pendingCount.value = res?.total ?? 0;
  } catch {
    // 错误提示由请求拦截器统一弹出
  }
}

function handleSearch() {
  query.value.page = 1;
  loadList();
}

/** 切换每页条数后必须回第 1 页，否则高页码会请求空页 */
function handleSizeChange() {
  query.value.page = 1;
  loadList();
}

function handleReset() {
  query.value = { page: 1, pageSize: 10 };
  loadList();
}

async function handleMarkHandled(row: AlarmRecord) {
  try {
    await ElMessageBox.confirm(
      `确认将该条${alarmTypeText(row.alarmType)}告警标记为已处理？标记后不可撤销。`,
      "处理确认",
      { type: "warning", confirmButtonText: "标记已处理", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  handlingId.value = row.id;
  try {
    await AlarmAPI.handle(row.id);
    ElMessage.success("已标记为已处理");
    // 筛选"未处理"时，处理后记录会从结果消失；末页仅剩一条则回退一页，避免停在空页
    if (query.value.status === AlarmHandleStatus.PENDING && list.value.length === 1 && query.value.page > 1) {
      query.value.page -= 1;
    }
    loadList();
    loadPendingCount();
  } catch {
    // 错误提示由请求拦截器统一弹出，这里只收尾，避免双重 toast
  } finally {
    handlingId.value = undefined;
  }
}

onMounted(() => {
  loadList();
  loadPendingCount();
});
</script>

<style scoped lang="scss">
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

.alarm-page__done {
  color: var(--el-text-color-placeholder);
}

/* 位置列链接态：普通 span 模拟链接（el-link 的 flex 结构会破坏单元格省略号截断） */
.alarm-page__loc {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--el-color-primary);
  white-space: nowrap;
  cursor: pointer;

  &:hover {
    opacity: 0.8;
  }
}

.alarm-page__map {
  height: 420px;
}

.alarm-page__loc-meta {
  margin-top: var(--space-3);
}

.alarm-page__loc-address {
  font-weight: var(--font-weight-semibold);
}

.alarm-page__loc-coords {
  margin-top: var(--space-1);
}
</style>
