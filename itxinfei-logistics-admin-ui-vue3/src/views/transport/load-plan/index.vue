<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选区 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="方案号" prop="planNo">
          <el-input v-model="query.planNo" placeholder="方案号（模糊）" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="query.status" placeholder="全部状态" clearable>
            <el-option v-for="item in STATUS_OPTIONS" :key="item.value" :value="item.value" :label="item.label" />
          </el-select>
        </el-form-item>
        <el-form-item label="来源" prop="source">
          <el-select v-model="query.source" placeholder="全部来源" clearable>
            <el-option :value="LoadPlanSource.AUTO" label="自动调度" />
            <el-option :value="LoadPlanSource.MANUAL" label="人工调度" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <!-- 展开行：装载明细（原 10 个宽列下沉，主表只留 8 列） -->
          <el-table-column type="expand">
            <template #default="scope">
              <div class="lp-expand">
                <div class="lp-expand__grid">
                  <span class="lp-expand__item">任务号 <b>{{ scope.row.taskId || "-" }}</b></span>
                  <span class="lp-expand__item">
                    起 → 止
                    <b>{{ orgText(scope.row.startOrgName, scope.row.startOrgId) }} → {{ orgText(scope.row.endOrgName, scope.row.endOrgId) }}</b>
                  </span>
                  <span class="lp-expand__item">车型 <b>{{ scope.row.truckTypeName || "-" }}</b></span>
                  <span class="lp-expand__item">司机 <b>{{ scope.row.driverName || scope.row.driverId || "-" }}</b></span>
                  <span class="lp-expand__item">
                    件数 已装/计划
                    <b>{{ scope.row.loadedQuantity ?? 0 }} / {{ scope.row.plannedQuantity ?? 0 }}</b>
                  </span>
                  <span class="lp-expand__item">
                    重量 kg 已装/计划
                    <b>{{ num(scope.row.loadedWeight) }} / {{ num(scope.row.plannedWeight) }}</b>
                  </span>
                  <span class="lp-expand__item">
                    体积 m³ 已装/计划
                    <b>{{ num(scope.row.loadedVolume) }} / {{ num(scope.row.plannedVolume) }}</b>
                  </span>
                  <span class="lp-expand__item">
                    载重利用率 <b>{{ percent(scope.row.weightUtilization) }}</b>
                  </span>
                  <span class="lp-expand__item">
                    容积利用率 <b>{{ percent(scope.row.volumeUtilization) }}</b>
                  </span>
                  <span class="lp-expand__item">封签号 <b>{{ scope.row.sealNo || "-" }}</b></span>
                  <span class="lp-expand__item">
                    装载状态
                    <b v-if="scope.row.loadingStatus">{{ loadingLabel(scope.row.loadingStatus) }}</b>
                    <b v-else>-</b>
                  </span>
                  <span class="lp-expand__item">调度来源 <b>{{ sourceLabel(scope.row.source) }}</b></span>
                </div>
                <div v-if="scope.row.failReason" class="lp-expand__fail">
                  失败原因：{{ scope.row.failReason }}
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="planNo" label="方案号" min-width="180" show-overflow-tooltip align="center"/>
          <el-table-column prop="transportLineName" label="线路" min-width="120" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.transportLineName || row.transportLineId || "-" }}</template>
          </el-table-column>
          <el-table-column prop="tripsName" label="车次" min-width="108" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.tripsName || row.tripsId || "-" }}</template>
          </el-table-column>
          <el-table-column label="车辆" min-width="124" show-overflow-tooltip align="center">
            <template #default="{ row }">{{ row.licensePlate || row.truckId || "-" }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="96" align="center">
            <template #default="{ row }">
              <el-tag :type="statusTagType(row.status)" effect="plain">{{ statusLabel(row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="planDepartureTime" label="计划发车" width="168" align="center">
            <template #default="{ row }">
              <span class="page-cell-nowrap">{{ formatTime(row.planDepartureTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="异常" width="72" align="center">
            <template #default="{ row }">
              <el-tag v-if="row.failReason" type="danger" size="small">异常</el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center">
            <template #default="{ row }">
              <el-button type="primary" link size="small" @click="openDetail(row as LoadPlan)">详情</el-button>
              <el-dropdown
                v-if="hasRowActions(row as LoadPlan)"
                trigger="click"
                @command="(cmd: string) => handleRowCommand(cmd, row as LoadPlan)"
              >
                <el-button type="primary" link size="small">更多</el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="canSeal(row as LoadPlan)" command="seal">封签</el-dropdown-item>
                    <el-dropdown-item v-if="row.status === LoadPlanStatus.SEALED" command="unseal">解封</el-dropdown-item>
                    <el-dropdown-item v-if="row.status === LoadPlanStatus.SEALED" command="departure">发车</el-dropdown-item>
                    <el-dropdown-item v-if="row.status === LoadPlanStatus.DEPARTED" command="arrival">到车</el-dropdown-item>
                    <el-dropdown-item v-if="canReassign(row as LoadPlan)" command="reassign" divided>人工改派</el-dropdown-item>
                    <el-dropdown-item v-if="canCancel(row as LoadPlan)" command="cancel">取消方案</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无配载方案" :image-size="60" />
          </template>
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

    <!-- 方案详情抽屉 -->
    <el-drawer v-model="detailVisible" title="配载方案详情" size="720px">
      <div v-loading="detailLoading" class="lp-detail">
        <el-result v-if="detailError" icon="error" title="详情加载失败" sub-title="请检查网络后重试">
          <template #extra>
            <el-button type="primary" @click="reloadDetail">重新加载</el-button>
          </template>
        </el-result>
        <template v-else-if="detail">
          <div class="lp-detail__header">
            <div>
              <div class="lp-detail__title">{{ detail.planNo || detail.id }}</div>
              <div class="page-text-sub">任务号 {{ detail.taskId ?? "-" }} · {{ sourceLabel(detail.source) }}</div>
            </div>
            <el-button v-hasPerm="['loadplan:operate']" @click="handlePrint">打印装车单</el-button>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="状态">
              <el-tag :type="statusTagType(detail.status)" effect="plain">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="装载状态">
              <el-tag v-if="detail.loadingStatus" :type="loadingTagType(detail.loadingStatus)">
                {{ loadingLabel(detail.loadingStatus) }}
              </el-tag>
              <span v-else>-</span>
            </el-descriptions-item>
            <el-descriptions-item label="线路">
              {{ detail.transportLineName || detail.transportLineId || "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="车次">{{ detail.tripsName || detail.tripsId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="车辆">
              {{ detail.licensePlate || detail.truckId || "-" }}
              <span class="page-text-sub">{{ detail.truckTypeName }}</span>
            </el-descriptions-item>
            <el-descriptions-item label="司机">{{ detail.driverName || detail.driverId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="起始机构">{{ orgText(detail.startOrgName, detail.startOrgId) }}</el-descriptions-item>
            <el-descriptions-item label="目的机构">{{ orgText(detail.endOrgName, detail.endOrgId) }}</el-descriptions-item>
            <el-descriptions-item label="计划发车">{{ formatTime(detail.planDepartureTime) }}</el-descriptions-item>
            <el-descriptions-item label="封签号">{{ detail.sealNo || "-" }}</el-descriptions-item>
            <el-descriptions-item label="计划件数/重量/体积" :span="2">
              {{ detail.plannedQuantity ?? 0 }} 件 ·
              {{ num(detail.plannedWeight) }} kg ·
              {{ num(detail.plannedVolume) }} m³
            </el-descriptions-item>
            <el-descriptions-item label="已装件数/重量/体积" :span="2">
              {{ detail.loadedQuantity ?? 0 }} 件 ·
              {{ num(detail.loadedWeight) }} kg ·
              {{ num(detail.loadedVolume) }} m³
            </el-descriptions-item>
            <el-descriptions-item label="载重利用率">{{ percent(detail.weightUtilization) }}</el-descriptions-item>
            <el-descriptions-item label="容积利用率">{{ percent(detail.volumeUtilization) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.failReason" label="异常原因" :span="2">
              <el-tag type="danger">{{ detail.failReason }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.cancelReason" label="取消原因" :span="2">{{ detail.cancelReason }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.remark" label="备注" :span="2">{{ detail.remark }}</el-descriptions-item>
          </el-descriptions>

          <div class="lp-detail__block">
            <div class="lp-detail__block-title">装车清单（{{ detail.orders?.length ?? 0 }}）</div>
            <AppTable :data="sortedOrders" border size="small">
              <el-table-column prop="loadSeq" label="装车顺序" width="90" align="center" />
              <el-table-column prop="orderId" label="订单ID" min-width="120" show-overflow-tooltip align="center"/>
              <el-table-column prop="cargoName" label="货物" min-width="130" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.cargoName || "-" }}</template>
              </el-table-column>
              <el-table-column label="计划" width="150" align="center">
                <template #default="{ row }">
                  {{ row.plannedQuantity ?? 0 }} 件 · {{ num(row.plannedWeight) }}kg · {{ num(row.plannedVolume) }}m³
                </template>
              </el-table-column>
              <el-table-column label="已装" width="150" align="center">
                <template #default="{ row }">
                  {{ row.loadedQuantity ?? 0 }} 件 · {{ num(row.loadedWeight) }}kg · {{ num(row.loadedVolume) }}m³
                </template>
              </el-table-column>
              <el-table-column label="装车状态" width="100" align="center">
                <template #default="{ row }">
                  <el-tag :type="loadOrderTagType(row.loadStatus)" size="small">
                    {{ loadOrderLabel(row.loadStatus) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="90" align="center">
                <template #default="{ row }">
                  <el-button
                    v-if="row.loadStatus === LoadOrderStatus.EXCEPTION && canExempt"
                    v-hasPerm="['loadplan:operate']"
                    type="primary"
                    link
                    size="small"
                    @click="handleExempt(row)"
                  >人工豁免</el-button>
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty description="暂无装车清单" :image-size="48" />
              </template>
            </AppTable>
          </div>
        </template>
      </div>
    </el-drawer>

    <!-- 人工改派（《85》批 22）：换车/换人，原因码必填；WORK 侧强制改绑并写合规留痕 -->
    <el-dialog
      v-model="reassignVisible"
      title="人工改派"
      width="560px"
      append-to-body
      @closed="resetReassignForm"
    >
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="改派将改写车辆/司机绑定并生成新作业单；装车中方案会强制改绑并记录合规留痕，请确认原因属实。"
        class="lp-reassign__alert"
      />
      <div class="lp-reassign__current">
        当前绑定：{{ reassignCurrent }}
      </div>
      <el-form :model="reassignForm" label-width="96px" class="lp-reassign__form">
        <el-form-item label="目标车辆" required>
          <el-select
            v-model="reassignForm.truckId"
            filterable
            remote
            clearable
            reserve-keyword
            placeholder="输入车牌搜索并选择"
            :remote-method="searchReassignTrucks"
            :loading="reassignTruckLoading"
            class="lp-reassign__select"
          >
            <el-option
              v-for="truck in reassignTruckOptions"
              :key="truck.id"
              :label="truck.licensePlate || truck.id"
              :value="String(truck.id)"
            >
              <span>{{ truck.licensePlate || truck.id }}</span>
              <span class="lp-reassign__option-meta">{{ truck.fleet?.name || truck.truckType?.name || "" }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="目标司机">
          <el-select
            v-model="reassignForm.driverId"
            filterable
            remote
            clearable
            reserve-keyword
            placeholder="输入姓名搜索；留空＝保留原司机"
            :remote-method="searchReassignDrivers"
            :loading="reassignDriverLoading"
            class="lp-reassign__select"
          >
            <el-option
              v-for="driver in reassignDriverOptions"
              :key="driver.userId"
              :label="driver.name || driver.userId"
              :value="String(driver.userId)"
            >
              <span>{{ driver.name || driver.userId }}</span>
              <span class="lp-reassign__option-meta">{{ driver.fleet?.name || "" }}</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="改派原因" required>
          <el-select v-model="reassignForm.reasonEnum" placeholder="请选择原因码" class="lp-reassign__select">
            <el-option
              v-for="item in REASSIGN_REASON_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="补充说明">
          <el-input
            v-model="reassignForm.reason"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="补充说明（选填，随留痕记录）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reassignVisible = false">取消</el-button>
        <el-button type="primary" :loading="reassignSubmitting" @click="submitReassign">确认改派</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { overlayDict } from "@/utils/dict-overlay";
import { hasPerm } from "@/utils/auth";
import { ElMessage, ElMessageBox } from "element-plus";
import LoadPlanAPI, {
  LoadPlanStatus,
  LoadPlanSource,
  LoadingStatus,
  LoadOrderStatus,
  type LoadPlan,
  type LoadPlanQuery,
} from "@/api/load-plan";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import DriverAPI, { type DriverRecord } from "@/api/driver";

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 配载计划状态；中文名可被后台字典 load_plan_status 覆盖 */
const STATUS_OPTIONS_BASE: { value: LoadPlanStatus; label: string; type: TagType }[] = [
  { value: LoadPlanStatus.PENDING_MANUAL, label: "待人工", type: "warning" },
  { value: LoadPlanStatus.CONFIRMED, label: "已确认", type: "primary" },
  { value: LoadPlanStatus.LOADING, label: "装车中", type: "primary" },
  { value: LoadPlanStatus.SEALED, label: "已封签", type: "success" },
  { value: LoadPlanStatus.DEPARTED, label: "已发车", type: "primary" },
  { value: LoadPlanStatus.UNLOADED, label: "已卸车", type: "success" },
  { value: LoadPlanStatus.CANCELLED, label: "已取消", type: "info" },
];

const STATUS_OPTIONS = computed(() => overlayDict("load_plan_status", STATUS_OPTIONS_BASE));

const statusLabel = (status?: number) =>
  STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const statusTagType = (status?: number): TagType =>
  STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";

const loadingLabel = (status?: number) =>
  ({ [LoadingStatus.EMPTY]: "空载", [LoadingStatus.HALF]: "半载", [LoadingStatus.FULL]: "满载" } as Record<number, string>)[
    status ?? -1
  ] ?? "-";
const loadingTagType = (status?: number): TagType =>
  status === LoadingStatus.FULL ? "success" : status === LoadingStatus.HALF ? "warning" : "info";

const loadOrderLabel = (status?: number) =>
  ({
    [LoadOrderStatus.WAITING]: "待装",
    [LoadOrderStatus.LOADED]: "已装",
    [LoadOrderStatus.EXCEPTION]: "异常",
    [LoadOrderStatus.MANUAL_EXEMPT]: "已豁免",
  } as Record<number, string>)[status ?? -1] ?? "-";
const loadOrderTagType = (status?: number): TagType => {
  if (status === LoadOrderStatus.LOADED || status === LoadOrderStatus.MANUAL_EXEMPT) return "success";
  if (status === LoadOrderStatus.EXCEPTION) return "danger";
  return "info";
};

const sourceLabel = (source?: number) => (source === LoadPlanSource.AUTO ? "自动调度" : source === LoadPlanSource.MANUAL ? "人工调度" : "-");

/** 未封签/未卸车均可取消；已封签必须先解封（WORK 侧门禁：DRAFT/CONFIRMED/LOADING 可取消） */
const canCancel = (row: LoadPlan) =>
  [LoadPlanStatus.PENDING_MANUAL, LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(
    row.status as LoadPlanStatus
  );
/** 已确认/装车中可封签；封签是发运门禁 */
const canSeal = (row: LoadPlan) =>
  [LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(row.status as LoadPlanStatus);

/**
 * 人工改派开放范围：待人工/已确认/装车中（与 WORK 侧门禁一致，已封签及之后不允许改）。
 * 区别于自动链路——人工入口显式担责，靠原因码＋合规留痕约束。
 */
const canReassign = (row: LoadPlan) =>
  [LoadPlanStatus.PENDING_MANUAL, LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(
    row.status as LoadPlanStatus
  );

/** 行内「更多」是否有可用动作（无权限时整列不渲染下拉，避免空按钮） */
const hasRowActions = (row: LoadPlan) =>
  hasPerm("loadplan:operate") &&
  (canSeal(row) ||
    canReassign(row) ||
    row.status === LoadPlanStatus.SEALED ||
    row.status === LoadPlanStatus.DEPARTED ||
    canCancel(row));

/** 操作列下拉统一分发；每个动作都复校验权限，等价于原按钮上的 v-hasPerm */
const handleRowCommand = (command: string, row: LoadPlan) => {
  if (!hasPerm("loadplan:operate")) return;
  switch (command) {
    case "seal":
      handleSeal(row);
      break;
    case "unseal":
      handleUnseal(row);
      break;
    case "departure":
      handleDeparture(row);
      break;
    case "arrival":
      handleArrival(row);
      break;
    case "reassign":
      openReassign(row);
      break;
    case "cancel":
      handleCancel(row);
      break;
  }
};

const query = ref<LoadPlanQuery>({ page: 1, pageSize: 10 });
const list = ref<LoadPlan[]>([]);
const total = ref(0);
const loading = ref(false);
const loadError = ref(false);

const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detail = ref<LoadPlan | null>(null);

const sortedOrders = computed(() =>
  [...(detail.value?.orders ?? [])].sort((a, b) => (a.loadSeq ?? 0) - (b.loadSeq ?? 0))
);
/** 仅已确认/装车中方案允许人工豁免（WORK 侧强校验） */
const canExempt = computed(() =>
  !!detail.value &&
  [LoadPlanStatus.CONFIRMED, LoadPlanStatus.LOADING].includes(detail.value.status as LoadPlanStatus)
);

const num = (value?: number | string | null) => {
  const n = Number(value ?? 0);
  return Number.isFinite(n) ? n.toFixed(2).replace(/\.?0+$/, "") : "0";
};
const percent = (value?: number | string | null) => {
  const n = Number(value ?? 0);
  return `${Number.isFinite(n) ? n.toFixed(1) : "0.0"}%`;
};
const orgText = (name?: string, id?: string) => name || id || "-";
/** LocalDateTime 序列化形如 2026-11-27T10:00:00，展示去掉 T */
const formatTime = (value?: string) => (value ? value.replace("T", " ").slice(0, 19) : "-");

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await LoadPlanAPI.page(query.value);
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
  } catch {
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
  query.value = { page: 1, pageSize: query.value.pageSize };
  loadList();
}

async function openDetail(row: LoadPlan) {
  detailVisible.value = true;
  detailError.value = false;
  detailLoading.value = true;
  detail.value = null;
  try {
    detail.value = await LoadPlanAPI.detail(row.id);
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

function reloadDetail() {
  if (detail.value) {
    openDetail(detail.value);
  }
}

/** 封签：封签号是发运门禁凭证，允许留空由 WORK 生成 */
async function handleSeal(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(`确认对方案 ${row.planNo || row.id} 封签？封签后方可发运。`, "封签确认", {
      type: "warning",
      confirmButtonText: "封签",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  const sealNo = await ElMessageBox.prompt("请输入封签号（留空由系统生成）", "封签", {
    inputValue: "",
    confirmButtonText: "封签",
    cancelButtonText: "取消",
  }).catch(() => null);
  if (!sealNo) {
    return;
  }
  try {
    await LoadPlanAPI.seal(row.id, { sealNo: sealNo.value || undefined });
  } catch {
    return; // 失败由拦截器统一提示，保持列表与抽屉状态供重试
  }
  ElMessage.success("封签成功");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

async function handleUnseal(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(`确认对方案 ${row.planNo || row.id} 解封？解封后可继续调整清单。`, "解封确认", {
      type: "warning",
      confirmButtonText: "解封",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  const remark = await ElMessageBox.prompt("请输入解封原因", "解封", {
    inputValue: "",
    confirmButtonText: "解封",
    cancelButtonText: "取消",
  }).catch(() => null);
  if (!remark) {
    return;
  }
  try {
    await LoadPlanAPI.unseal(row.id, remark.value || undefined);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("解封成功");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

/** 发车：方案须已封签，WORK 会把运输任务推到 PROCESSING 并记录实际发车时间 */
async function handleDeparture(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(
      `确认方案 ${row.planNo || row.id} 发车？发车后清单不可再调整，运输任务转入在途。`,
      "发车确认",
      { type: "warning", confirmButtonText: "发车", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await LoadPlanAPI.departure(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("发车成功，方案转已发车");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

/** 到车：WORK 侧要求全部运单卸车核验完成，否则拒绝并提示未卸车运单号 */
async function handleArrival(row: LoadPlan) {
  try {
    await ElMessageBox.confirm(
      `确认方案 ${row.planNo || row.id} 到车？须先完成全部卸车核验，否则会被拒绝。`,
      "到车确认",
      { type: "warning", confirmButtonText: "到车", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await LoadPlanAPI.arrival(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("到车成功，方案转已卸车");
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

async function handleCancel(row: LoadPlan) {
  const reason = await ElMessageBox.prompt("请输入取消原因（将释放车辆与任务绑定）", "取消配载方案", {
    inputPlaceholder: "取消原因",
    confirmButtonText: "确认取消",
    cancelButtonText: "再想想",
    type: "warning",
  }).catch(() => null);
  if (!reason) {
    return;
  }
  try {
    await LoadPlanAPI.cancel(row.id, reason.value || undefined);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("方案已取消");
  await loadList();
}

// ===== 人工改派（《85》批 22）=====
/** 原因码白名单与 WORK 侧 LoadPlanReassignDTO.REASON_ENUMS 对齐 */
const REASSIGN_REASON_OPTIONS = [
  { value: "VEHICLE_FAULT", label: "车辆故障" },
  { value: "DRIVER_OFFLINE", label: "司机离岗" },
  { value: "CUSTOMER_REQUEST", label: "客户要求" },
  { value: "SCHEDULE_CONFLICT", label: "班次冲突" },
];

const reassignVisible = ref(false);
const reassignSubmitting = ref(false);
const reassignRow = ref<LoadPlan | null>(null);
const reassignForm = ref<{
  truckId: string;
  driverId: string;
  reasonEnum: string;
  reason: string;
}>({ truckId: "", driverId: "", reasonEnum: "", reason: "" });
const reassignTruckOptions = ref<TruckRecord[]>([]);
const reassignTruckLoading = ref(false);
const reassignDriverOptions = ref<DriverRecord[]>([]);
const reassignDriverLoading = ref(false);

const reassignCurrent = computed(() => {
  const row = reassignRow.value;
  if (!row) return "-";
  return `${row.licensePlate || row.truckId || "-"} / ${row.driverName || row.driverId || "-"}`;
});

function resetReassignForm() {
  reassignForm.value = { truckId: "", driverId: "", reasonEnum: "", reason: "" };
  reassignTruckOptions.value = [];
  reassignDriverOptions.value = [];
  reassignRow.value = null;
}

function openReassign(row: LoadPlan) {
  reassignRow.value = row;
  reassignForm.value = {
    truckId: row.truckId ? String(row.truckId) : "",
    driverId: row.driverId ? String(row.driverId) : "",
    reasonEnum: "",
    reason: "",
  };
  // 预置当前车/人为选项：远程搜索未触发时下拉不空白，且便于「只换司机」场景
  reassignTruckOptions.value = row.truckId
    ? [{ id: String(row.truckId), licensePlate: row.licensePlate } as unknown as TruckRecord]
    : [];
  reassignDriverOptions.value = row.driverId
    ? [{ userId: String(row.driverId), name: row.driverName } as unknown as DriverRecord]
    : [];
  reassignVisible.value = true;
}

async function searchReassignTrucks(keyword: string) {
  reassignTruckLoading.value = true;
  try {
    const res = await TruckAPI.page({
      page: 1,
      pageSize: 50,
      licensePlate: keyword?.trim() || undefined,
    });
    reassignTruckOptions.value = res?.items ?? [];
  } catch {
    // 失败由拦截器统一提示，清空避免残留上次结果
    reassignTruckOptions.value = [];
  } finally {
    reassignTruckLoading.value = false;
  }
}

async function searchReassignDrivers(keyword: string) {
  reassignDriverLoading.value = true;
  try {
    const res = await DriverAPI.page({
      page: 1,
      pageSize: 50,
      name: keyword?.trim() || undefined,
    });
    reassignDriverOptions.value = res?.items ?? [];
  } catch {
    reassignDriverOptions.value = [];
  } finally {
    reassignDriverLoading.value = false;
  }
}

/**
 * 提交人工改派。WORK 侧 success 只代表调用成功，outcome 可能为 SKIPPED_*（状态不可改/
 * 无任务/目标与原车相同），此时如实提示，不当成改派成功。
 */
async function submitReassign() {
  const row = reassignRow.value;
  if (!row) {
    return;
  }
  if (!reassignForm.value.truckId) {
    ElMessage.warning("请选择目标车辆");
    return;
  }
  if (!reassignForm.value.reasonEnum) {
    ElMessage.warning("请选择改派原因");
    return;
  }
  reassignSubmitting.value = true;
  let result: { outcome?: string; msg?: string } | undefined;
  try {
    result = (await LoadPlanAPI.reassign(row.id, {
      truckId: reassignForm.value.truckId,
      driverId: reassignForm.value.driverId || undefined,
      reasonEnum: reassignForm.value.reasonEnum,
      reason: reassignForm.value.reason || undefined,
    })) as { outcome?: string; msg?: string } | undefined;
  } catch {
    return; // 失败由拦截器统一提示，保留弹窗供改参重试
  } finally {
    reassignSubmitting.value = false;
  }
  if (result?.outcome && result.outcome !== "REASSIGNED") {
    ElMessage.warning(`未改绑：${result.msg || result.outcome}（可刷新后重试或改用其他目标车辆）`);
    return;
  }
  ElMessage.success("改派成功");
  reassignVisible.value = false;
  await loadList();
  if (detail.value?.id === row.id) {
    await openDetail(row);
  }
}

/** 异常件人工豁免：WORK 仅允许已确认/装车中方案，入参为运单ID（清单行 transportOrderId） */
async function handleExempt(order: { transportOrderId?: string; loadStatus?: number }) {
  if (!detail.value) {
    return;
  }
  if (!order.transportOrderId) {
    ElMessage.warning("该清单行缺少运单ID，无法人工豁免");
    return;
  }
  const remark = await ElMessageBox.prompt("请输入豁免原因", "异常件人工豁免", {
    inputPlaceholder: "豁免原因",
    confirmButtonText: "确定豁免",
    cancelButtonText: "取消",
    type: "warning",
  }).catch(() => null);
  if (!remark) {
    return;
  }
  try {
    await LoadPlanAPI.manualConfirm(detail.value.id, {
      transportOrderId: order.transportOrderId,
      exceptionCode: "MANUAL_EXEMPT",
      exceptionRemark: remark.value || undefined,
    });
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("已人工豁免");
  await openDetail(detail.value);
  await loadList();
}

function handlePrint() {
  window.print();
}

onMounted(loadList);
</script>

<style scoped lang="scss">
/* 仅使用 DESIGN.md token；区块间距走全局变量 */
.lp-detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.lp-detail__header {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  justify-content: space-between;
}

.lp-detail__title {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.lp-detail__block-title {
  margin-bottom: var(--space-2);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

/* 主表展开行：原 10 个宽列下沉到此，键值成对栅格 */
.lp-expand {
  padding: var(--space-2) var(--space-4);
}

.lp-expand__grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(var(--field-w-220), 1fr));
  gap: var(--space-2) var(--space-4);
}

.lp-expand__item {
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.lp-expand__item b {
  margin-left: var(--space-1);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.lp-expand__fail {
  margin-top: var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-color-danger);
}

/* 人工改派弹窗（《85》批 22）：只用 DESIGN.md token */
.lp-reassign__alert {
  margin-bottom: var(--space-3);
}

.lp-reassign__current {
  margin-bottom: var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.lp-reassign__form {
  margin-top: var(--space-2);
}

.lp-reassign__select {
  width: 100%;
}

.lp-reassign__option-meta {
  float: right;
  margin-left: var(--space-3);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}
</style>
