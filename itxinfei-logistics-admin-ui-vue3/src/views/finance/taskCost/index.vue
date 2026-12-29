<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="趟次ID" prop="taskTransportId">
              <el-input
                v-model="query.taskTransportId"
                placeholder="work_task_transport.id"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="车辆ID" prop="truckId">
              <el-input
                v-model="query.truckId"
                placeholder="车辆 sys_base_truck.id"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="成本类型" prop="costType">
              <el-select v-model="query.costType" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in TASK_COST_TYPE_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
              <el-button
                v-hasPerm="'finance:cost:save'"
                type="primary"
                @click="openSave"
              >
                录入成本
              </el-button>
              <el-button
                v-hasPerm="'finance:cost:page'"
                :loading="exporting"
                @click="handleExport"
              >
                导出Excel
              </el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="趟次成本按趟归集，人工录入（不引 IoT）"
        description="口径与「利润核算」一致：利润 = Σ(趟关联订单金额) − Σ(本页成本)。成本票据（油费/ETC）审核通过后会回写本表，两条链最终同一张表，对账时以本页为准。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无趟次成本记录" />
          </template>
          <el-table-column prop="taskTransportId" label="趟次ID" min-width="140" show-overflow-tooltip align="center" />
          <el-table-column prop="truckId" label="车辆ID" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.truckId">{{ scope.row.truckId }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column prop="driverId" label="司机ID" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.driverId">{{ scope.row.driverId }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="成本类型" width="104" align="center">
            <template #default="scope">
              <el-tag :type="costTypeTag(scope.row.costType)" effect="plain">
                {{ TASK_COST_TYPE_LABELS[scope.row.costType] ?? scope.row.costType }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="金额(元)" width="116" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ formatCostAmount(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="occurTime" label="发生时间" min-width="160" show-overflow-tooltip align="center" />
          <el-table-column label="凭证" width="90" align="center">
            <template #default="scope">
              <el-image
                v-if="scope.row.voucher"
                :src="scope.row.voucher"
                :preview-src-list="[scope.row.voucher]"
                preview-teleported
                fit="cover"
                class="thumb"
              />
              <span v-else class="page-text-sub">无</span>
            </template>
          </el-table-column>
          <el-table-column prop="operator" label="录入人" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.operator">{{ scope.row.operator }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.remark">{{ scope.row.remark }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center">
            <template #default="scope">
              <el-button link type="primary" @click="openDetail(scope.row as TaskCostRecord)">
                趟次明细
              </el-button>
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

    <!-- 录入成本弹窗 -->
    <el-dialog v-model="saveVisible" title="录入趟次成本" width="560px">
      <el-form :model="form" label-width="118px">
        <el-form-item label="趟次ID" required>
          <el-input v-model="form.taskTransportId" placeholder="work_task_transport.id" />
        </el-form-item>
        <el-form-item label="车辆ID">
          <el-input v-model="form.truckId" placeholder="选填，如 川A12345 对应车辆" />
        </el-form-item>
        <el-form-item label="司机ID">
          <el-input v-model="form.driverId" placeholder="选填" />
        </el-form-item>
        <el-form-item label="成本类型" required>
          <el-select v-model="form.costType" placeholder="请选择" class="dialog-select">
            <el-option
              v-for="(label, value) in TASK_COST_TYPE_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="金额(元)" required>
          <el-input-number
            v-model="form.amount"
            :min="0.01"
            :precision="2"
            :step="100"
            controls-position="right"
            placeholder="请输入金额"
            class="amount-input"
          />
        </el-form-item>
        <el-form-item label="发生时间" required>
          <el-date-picker
            v-model="form.occurTime"
            type="datetime"
            placeholder="选择费用发生时间"
            format="YYYY-MM-DD HH:mm:ss"
            value-format="YYYY-MM-DD HH:mm:ss"
            class="dialog-select"
          />
        </el-form-item>
        <el-form-item label="凭证URL">
          <el-input v-model="form.voucher" maxlength="500" placeholder="票据照片地址（选填）" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input
            v-model="form.remark"
            type="textarea"
            :rows="2"
            maxlength="255"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="saveVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleSave">提交录入</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 趟次成本明细抽屉 -->
    <el-drawer v-model="detailVisible" :title="`趟次 ${detailTaskId || ''} 成本明细`" size="560px">
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="!detailLoading && !detailError">
          <div class="detail-summary">
            <span class="detail-summary__label">成本合计</span>
            <span class="detail-summary__value">{{ formatCostAmount(detailTotal) }} 元</span>
            <span class="page-text-sub">共 {{ detailItems.length }} 条</span>
          </div>
          <el-empty v-if="detailItems.length === 0" description="该趟暂无成本记录" />
          <AppTable v-else :data="detailItems" border>
            <el-table-column label="成本类型" width="96" align="center">
              <template #default="scope">
                <el-tag :type="costTypeTag(scope.row.costType)" effect="plain">
                  {{ TASK_COST_TYPE_LABELS[scope.row.costType] ?? scope.row.costType }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="金额(元)" width="104" align="center">
              <template #default="scope">
                <span class="amount-strong">{{ formatCostAmount(scope.row.amount) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="occurTime" label="发生时间" min-width="150" show-overflow-tooltip align="center" />
            <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip align="center">
              <template #default="scope">
                <span v-if="scope.row.remark">{{ scope.row.remark }}</span>
                <span v-else class="page-text-sub">-</span>
              </template>
            </el-table-column>
          </AppTable>
        </template>
        <el-empty v-else-if="detailError" description="明细加载失败">
          <el-button type="primary" @click="loadDetail(detailTaskId)">重试</el-button>
        </el-empty>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import ExcelJS from "exceljs";
import TaskCostAPI, {
  TASK_COST_TYPE_LABELS,
  formatCostAmount,
  type TaskCostQuery,
  type TaskCostRecord,
} from "@/api/task-cost";

const loading = ref(false);
const loadError = ref(false);
const list = ref<TaskCostRecord[]>([]);
const total = ref(0);
const submitting = ref(false);
const exporting = ref(false);

/** 导出取数上限：一次最多导 500 条，超出时提示改用筛选条件收窄 */
const EXPORT_MAX = 500;

const query = ref<TaskCostQuery>({ page: 1, pageSize: 10 });

const saveVisible = ref(false);
const form = reactive({
  taskTransportId: "",
  truckId: "",
  driverId: "",
  costType: "",
  amount: undefined as number | undefined,
  occurTime: "",
  voucher: "",
  remark: "",
});

const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detailTaskId = ref<string>("");
const detailItems = ref<TaskCostRecord[]>([]);
const detailTotal = ref<number | string>(0);

function costTypeTag(costType?: string): "warning" | "primary" | "info" | "danger" {
  if (costType === "FINE") return "danger";
  if (costType === "FUEL") return "warning";
  if (costType === "TOLL") return "primary";
  return "info";
}

function buildQuery(): TaskCostQuery {
  const { page, pageSize } = query.value;
  const taskTransportId = query.value.taskTransportId?.trim();
  const truckId = query.value.truckId?.trim();
  return {
    page,
    pageSize,
    taskTransportId: taskTransportId || undefined,
    truckId: truckId || undefined,
    costType: query.value.costType || undefined,
  };
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await TaskCostAPI.page(buildQuery());
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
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
  query.value = { page: 1, pageSize: 10 };
  loadList();
}

function handleSizeChange() {
  query.value.page = 1;
  loadList();
}

function openSave() {
  form.taskTransportId = "";
  form.truckId = "";
  form.driverId = "";
  form.costType = "";
  form.amount = undefined;
  form.occurTime = "";
  form.voucher = "";
  form.remark = "";
  saveVisible.value = true;
}

async function handleSave() {
  const taskTransportId = form.taskTransportId.trim();
  if (!taskTransportId) {
    ElMessage.warning("请填写趟次ID");
    return;
  }
  if (!form.costType) {
    ElMessage.warning("请选择成本类型");
    return;
  }
  if (typeof form.amount !== "number" || !(form.amount > 0)) {
    ElMessage.warning("请填写正确的金额");
    return;
  }
  if (!form.occurTime) {
    ElMessage.warning("请选择发生时间");
    return;
  }
  submitting.value = true;
  try {
    await TaskCostAPI.save({
      taskTransportId,
      truckId: form.truckId.trim() || undefined,
      driverId: form.driverId.trim() || undefined,
      costType: form.costType,
      amount: form.amount,
      occurTime: form.occurTime,
      voucher: form.voucher.trim() || undefined,
      remark: form.remark.trim() || undefined,
    });
    ElMessage.success("录入成功");
    saveVisible.value = false;
    await loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    submitting.value = false;
  }
}

function openDetail(row: TaskCostRecord) {
  detailTaskId.value = String(row.taskTransportId);
  detailVisible.value = true;
  detailItems.value = [];
  detailTotal.value = 0;
  loadDetail(detailTaskId.value);
}

async function loadDetail(taskId: string) {
  detailLoading.value = true;
  detailError.value = false;
  try {
    const res = await TaskCostAPI.taskDetail(taskId);
    detailItems.value = res?.items ?? [];
    detailTotal.value = res?.total ?? 0;
  } catch {
    detailError.value = true;
    detailItems.value = [];
    detailTotal.value = 0;
  } finally {
    detailLoading.value = false;
  }
}

/** 按当前筛选拉取（最多 EXPORT_MAX 条）导出 xlsx */
async function handleExport() {
  exporting.value = true;
  try {
    const res = await TaskCostAPI.page({ ...buildQuery(), pageSize: EXPORT_MAX });
    const rows = res?.records ?? [];
    if (rows.length === 0) {
      ElMessage.info("当前筛选条件下没有可导出的数据");
      return;
    }
    if ((res?.total ?? 0) > EXPORT_MAX) {
      ElMessage.warning(`结果超过 ${EXPORT_MAX} 条，仅导出前 ${EXPORT_MAX} 条，请收窄筛选条件`);
    }
    const workbook = new ExcelJS.Workbook();
    const sheet = workbook.addWorksheet("趟次成本");
    sheet.columns = [
      { header: "趟次ID", key: "taskTransportId", width: 20 },
      { header: "车辆ID", key: "truckId", width: 14 },
      { header: "司机ID", key: "driverId", width: 14 },
      { header: "成本类型", key: "costType", width: 12 },
      { header: "金额(元)", key: "amount", width: 12 },
      { header: "发生时间", key: "occurTime", width: 22 },
      { header: "凭证URL", key: "voucher", width: 24 },
      { header: "录入人", key: "operator", width: 14 },
      { header: "备注", key: "remark", width: 24 },
    ];
    rows.forEach((row) => {
      sheet.addRow({
        taskTransportId: row.taskTransportId,
        truckId: row.truckId ?? "",
        driverId: row.driverId ?? "",
        costType: TASK_COST_TYPE_LABELS[row.costType] ?? row.costType,
        amount: Number(row.amount ?? 0),
        occurTime: row.occurTime,
        voucher: row.voucher ?? "",
        operator: row.operator ?? "",
        remark: row.remark ?? "",
      });
    });
    const buffer = await workbook.xlsx.writeBuffer();
    const blob = new Blob([buffer], {
      type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = `趟次成本_${detailStamp()}.xlsx`;
    anchor.click();
    URL.revokeObjectURL(url);
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    exporting.value = false;
  }
}

function detailStamp(): string {
  const now = new Date();
  const pad = (value: number) => String(value).padStart(2, "0");
  return `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}`;
}

loadList();
</script>

<style lang="scss" scoped>
.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

.thumb {
  width: 44px;
  height: 44px;
  cursor: pointer;
  border-radius: var(--radius-sm);
}

.dialog-select {
  width: var(--field-w-240);
}

.amount-input {
  width: var(--field-w-240);
}

.detail-body {
  padding: 0 var(--space-4);
}

.detail-summary {
  display: flex;
  gap: var(--space-2);
  align-items: baseline;
  padding-bottom: var(--space-3);
  margin-bottom: var(--space-3);
  border-bottom: 1px solid var(--line);
}

.detail-summary__label {
  font-size: var(--font-aux);
  color: var(--text-caption);
}

.detail-summary__value {
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--brand);
}
</style>
