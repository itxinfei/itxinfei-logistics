<template>
  <div class="page-container">
    <el-alert
      class="terminal-hint"
      type="info"
      :closable="false"
      show-icon
      title="末端路线是快递员手上取派件任务的执行顺序。快递员轨迹连续偏离计划路线时系统自动重算，也可在此手动重排；重算只改剩余任务的顺序，直接生效、不需要确认。"
    />

    <el-card class="page-search" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form inline @submit.prevent>
            <el-form-item label="快递员">
              <el-input
                v-model="courierId"
                class="field-w200"
                placeholder="输入快递员ID"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button :icon="Search" @click="handleSearch">查询</el-button>
          <el-button :icon="Refresh" :loading="loading" :disabled="!courierId" @click="loadRoute">刷新</el-button>
          <el-button
            v-hasPerm="'dispatch:ops:rerun'"
            type="primary"
            :icon="Rank"
            :disabled="!courierId || recalculating"
            @click="handleRecalculate"
          >
            重算
          </el-button>
          <el-button
            v-hasPerm="'dispatch:ops:rerun'"
            :icon="Sort"
            :disabled="!courierId || !points.length"
            @click="openAdjust"
          >
            人工调序
          </el-button>
        </div>
      </div>
    </el-card>

    <el-card class="page-content" shadow="never">
      <template #header>
        <span class="terminal-title">当前执行顺序</span>
        <span class="terminal-sub">{{ headerSub }}</span>
      </template>
      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="pagedPoints" class="page-table" border>
          <template #empty>
            <el-empty v-if="error" description="加载失败">
              <el-button type="primary" @click="loadRoute">重试</el-button>
            </el-empty>
            <el-empty
              v-else-if="searched"
              description="该快递员没有剩余取派件任务，或网点未维护坐标导致无法排序"
            />
            <el-empty v-else description="先输入快递员ID并点「查询」" />
          </template>
          <el-table-column label="顺序" width="80" align="center">
            <template #default="scope">
              {{ (scope.row as CourierRoutePointRow).seq ?? "-" }}
            </template>
          </el-table-column>
          <el-table-column label="任务类型" width="100" align="center">
            <template #default="scope">{{ taskTypeLabel((scope.row as CourierRoutePointRow).taskType) }}</template>
          </el-table-column>
          <el-table-column label="订单" min-width="170" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as CourierRoutePointRow).orderId || "-" }}</template>
          </el-table-column>
          <el-table-column label="所属网点" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">
              {{ (scope.row as CourierRoutePointRow).orgName || (scope.row as CourierRoutePointRow).orgId || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="任务状态" width="100" align="center">
            <template #default="scope">{{ taskStatusLabel((scope.row as CourierRoutePointRow).status) }}</template>
          </el-table-column>
          <el-table-column label="网点坐标" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">{{ coordText(scope.row as CourierRoutePointRow) }}</template>
          </el-table-column>
        </AppTable>
      </div>
      <div class="page-pagination">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          :page-sizes="[10, 20, 50]"
          :total="points.length"
          background
          layout="total, sizes, prev, pager, next"
        />
      </div>
    </el-card>

    <el-dialog v-model="adjustVisible" title="人工调序" width="620px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="按住左侧图标拖动调整顺序，保存后按新顺序直接生效；已完成的任务不受影响，未显示的剩余任务会按原顺序排在末尾。"
      />
      <VueDraggable
        v-model="adjustRows"
        class="adjust-list"
        :animation="150"
        handle=".adjust-item__handle"
        ghost-class="adjust-item--ghost"
      >
        <div v-for="(row, index) in adjustRows" :key="row.taskId" class="adjust-item">
          <span class="adjust-item__handle"><el-icon><Sort /></el-icon></span>
          <span class="adjust-item__seq">{{ index + 1 }}</span>
          <span class="adjust-item__text">
            {{ taskTypeLabel(row.taskType) }} · 订单 {{ row.orderId || "-" }} ·
            {{ row.orgName || row.orgId || "-" }}
          </span>
        </div>
      </VueDraggable>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjusting" @click="handleSaveAdjust">保存顺序</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Rank, Refresh, Search, Sort } from "@element-plus/icons-vue";
import { VueDraggable } from "vue-draggable-plus";
import DispatchOpsAPI, {
  type CourierRoutePointRow,
  type TerminalRouteResult,
} from "@/api/dispatch-ops";

defineOptions({ name: "DispatchTerminalRoute" });

const PAGE_SIZE_OPTIONS = [10, 20, 50];

const courierId = ref("");
const points = ref<CourierRoutePointRow[]>([]);
const loading = ref(false);
const error = ref(false);
/** 是否已发起过查询：区分「还没查」与「查了但没数据」两种空态 */
const searched = ref(false);

const page = ref(1);
const pageSize = ref(PAGE_SIZE_OPTIONS[0]);
const recalculating = ref(false);

/** 人工调序弹窗：拖的是完整顺序，不受列表分页影响 */
const adjustVisible = ref(false);
const adjusting = ref(false);
const adjustRows = ref<CourierRoutePointRow[]>([]);

const pagedPoints = computed(() => {
  const start = (page.value - 1) * pageSize.value;
  return points.value.slice(start, start + pageSize.value);
});

const headerSub = computed(() => {
  if (!searched.value) return "尚未查询";
  const withoutSeq = points.value.filter((item) => item.seq == null).length;
  return `共 ${points.value.length} 个停靠点${withoutSeq ? ` · ${withoutSeq} 个未排线排在最后` : ""}`;
});

function taskTypeLabel(taskType?: number): string {
  if (taskType === 1) return "取件";
  if (taskType === 2) return "派件";
  return "-";
}

function taskStatusLabel(status?: number): string {
  if (status === 1) return "待执行";
  if (status === 2) return "进行中";
  if (status === 3) return "待确认";
  return "-";
}

/** 网点未维护坐标时明确显示，避免把空字符串当成正常值 */
function coordText(row: CourierRoutePointRow): string {
  if (!row.lng && !row.lat) return "未维护";
  return `${row.lng || "-"}, ${row.lat || "-"}`;
}

/** 输入必须是正整数：后端 courierId 为 Long，传非数字会直接 400 */
function resolveCourierId(): number | null {
  const raw = courierId.value.trim();
  if (!/^\d+$/.test(raw)) {
    ElMessage({ type: "warning", message: "请输入正确的快递员ID（正整数）" });
    return null;
  }
  return Number(raw);
}

async function loadRoute() {
  const id = resolveCourierId();
  if (id == null) return;
  loading.value = true;
  error.value = false;
  try {
    const res = await DispatchOpsAPI.terminalRouteToday(String(id));
    points.value = res ?? [];
    searched.value = true;
    page.value = 1;
  } catch {
    error.value = true;
    points.value = [];
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  void loadRoute();
}

/**
 * 手动重算：结论由后端统一给出一句人话，前端只弹结果并刷新顺序。
 * NOT_ENOUGH_POINTS（带坐标的点不足 2 个）不是失败，用 info 提示，避免误导成出错。
 */
async function handleRecalculate() {
  const id = resolveCourierId();
  if (id == null) return;

  const confirmed = await ElMessageBox.confirm(
    "将按当前位置与剩余任务的距离重新排序，顺序直接生效；已经完成的不受影响。",
    "重算末端路线",
    { confirmButtonText: "开始重算", cancelButtonText: "取消", type: "info" },
  )
    .then(() => true)
    .catch(() => false);
  if (!confirmed) return;

  recalculating.value = true;
  try {
    const result = (await DispatchOpsAPI.terminalRouteRecalculate(String(id))) as TerminalRouteResult | undefined;
    ElMessage({
      type: result?.status === "SOLVED" ? "success" : result?.status === "FAILED" ? "error" : "info",
      message: result?.message || "已提交重算",
    });
    await loadRoute();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    recalculating.value = false;
  }
}

/** 打开人工调序：拖的是完整顺序（不分页），关闭再开重新取当前顺序 */
function openAdjust() {
  adjustRows.value = [...points.value];
  adjustVisible.value = true;
}

/**
 * 保存人工顺序：提交完整 taskId 顺序，后端按序落 route_seq 并把快照 adjusted 置 1。
 * 只弹后端的 message——「顺序里混了别人的任务」这类拒绝理由由后端统一给。
 */
async function handleSaveAdjust() {
  const id = resolveCourierId();
  if (id == null) return;

  // 后端 taskId 是 Long（JSON 数字），这里统一转字符串再提交，避免被当成非字符串整批丢掉
  const taskIds = adjustRows.value
    .map((row) => (row.taskId === null || row.taskId === undefined ? "" : String(row.taskId).trim()))
    .filter((taskId) => taskId.length > 0);
  if (!taskIds.length) {
    ElMessage({ type: "warning", message: "没有可保存的任务顺序" });
    return;
  }

  adjusting.value = true;
  try {
    const result = (await DispatchOpsAPI.terminalRouteAdjust(id.toString(), taskIds)) as
      | TerminalRouteResult
      | undefined;
    ElMessage({
      type: result?.status === "SOLVED" ? "success" : "error",
      message: result?.message || "已保存",
    });
    if (result?.status === "SOLVED") {
      adjustVisible.value = false;
      await loadRoute();
    }
  } catch {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    adjusting.value = false;
  }
}
</script>

<style scoped>
.terminal-hint {
  flex-shrink: 0;
}

.terminal-title {
  font-weight: var(--font-weight-semibold);
}

.terminal-sub {
  margin-left: var(--space-2);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.adjust-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  max-height: 50vh;
  padding-right: var(--space-1);
  margin-top: var(--space-3);
  overflow-y: auto;
}

.adjust-item {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  padding: var(--space-2) var(--space-3);
  background-color: var(--el-fill-color-blank);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--el-border-radius-base);
}

.adjust-item__handle {
  display: inline-flex;
  flex: 0 0 auto;
  align-items: center;
  color: var(--el-text-color-placeholder);
  cursor: grab;
}

.adjust-item__seq {
  flex: 0 0 auto;
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-regular);
}

.adjust-item__text {
  flex: 1 1 0;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: var(--el-font-size-base);
  color: var(--el-text-color-primary);
  white-space: nowrap;
}

.adjust-item--ghost {
  opacity: 0.5;
}
</style>
