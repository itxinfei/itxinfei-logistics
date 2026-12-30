<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="关键字" prop="keyword">
              <el-input
                v-model="query.keyword"
                placeholder="批次号"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="渠道" prop="channel">
              <el-select v-model="query.channel" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in RECONCILE_CHANNEL_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="核对状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in BATCH_STATUS_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="对账日期">
              <el-date-picker
                v-model="dateRange"
                type="daterange"
                range-separator="至"
                start-placeholder="开始日期"
                end-placeholder="结束日期"
                value-format="YYYY-MM-DD"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
              <el-button
                v-hasPerm="'finance:pay-reconcile:import'"
                type="success"
                @click="openImport"
              >
                导入渠道账单
              </el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="reconcile-hint"
        title="渠道账单导入与差异比对"
        description="导入渠道（微信 / 支付宝 / 模拟）T+1 账单流水，与我方已支付单按「渠道交易号 → 我方支付单号」两级匹配，金额相等记为已匹配；对不上的逐笔留痕为差异，人工核实后确认核对。本功能只做登记与留痕，不产生任何资金动作，差异处置走已有线下 / 对公核销入口。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无对账批次" />
          </template>
          <el-table-column prop="batchNo" label="批次号" min-width="170" show-overflow-tooltip />
          <el-table-column prop="reconcileDate" label="对账日期" width="110" />
          <el-table-column label="渠道" width="100">
            <template #default="scope">
              {{ RECONCILE_CHANNEL_LABELS[scope.row.channel] ?? scope.row.channel }}
            </template>
          </el-table-column>
          <el-table-column label="账单笔数" width="90" align="right">
            <template #default="scope">
              <span class="num">{{ scope.row.totalCount }}</span>
            </template>
          </el-table-column>
          <el-table-column label="账单金额(元)" width="120" align="right">
            <template #default="scope">
              <span class="num">{{ money(scope.row.totalAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="匹配" width="80" align="right">
            <template #default="scope">
              <span class="num">{{ scope.row.matchedCount }}</span>
            </template>
          </el-table-column>
          <el-table-column label="差异" width="80" align="right">
            <template #default="scope">
              <span class="num" :class="{ 'diff-num': scope.row.diffCount > 0 }">
                {{ scope.row.diffCount }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="核对状态" width="110">
            <template #default="scope">
              <el-tag :type="BATCH_STATUS_TAG_TYPES[scope.row.status]" effect="plain">
                {{ BATCH_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="确认信息" min-width="170" show-overflow-tooltip>
            <template #default="scope">
              <span v-if="scope.row.confirmTime" class="page-text-sub">
                {{ scope.row.confirmBy || "-" }} / {{ scope.row.confirmTime }}
              </span>
              <span v-else class="page-text-sub">未核对</span>
            </template>
          </el-table-column>
          <el-table-column prop="fileName" label="账单文件" min-width="180" show-overflow-tooltip>
            <template #default="scope">
              <span class="page-text-sub">{{ scope.row.fileName || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="170" align="center">
            <template #default="scope">
              <el-button link type="primary" @click="openDetail(scope.row as PayReconcileBatchRecord)">
                差异明细
              </el-button>
              <el-button
                v-if="scope.row.status === ReconcileBatchStatus.PENDING"
                v-hasPerm="'finance:pay-reconcile:confirm'"
                link
                type="success"
                @click="handleConfirm(scope.row as PayReconcileBatchRecord)"
              >
                确认核对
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

    <!-- 导入渠道账单弹窗 -->
    <el-dialog v-model="importVisible" title="导入渠道账单（.xlsx）" width="680px">
      <el-form label-width="92px">
        <el-form-item label="对账日期" required>
          <el-date-picker
            v-model="importForm.reconcileDate"
            type="date"
            placeholder="选择账单所属日期"
            value-format="YYYY-MM-DD"
            class="dialog-select"
          />
        </el-form-item>
        <el-form-item label="对账渠道" required>
          <el-select v-model="importForm.channel" placeholder="请选择" class="dialog-select">
            <el-option
              v-for="(label, value) in RECONCILE_CHANNEL_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="账单文件" required>
          <div class="import-actions">
            <el-upload
              ref="uploadRef"
              :auto-upload="false"
              :show-file-list="false"
              accept=".xlsx"
              :on-change="onFileChange"
            >
              <el-button type="primary" :loading="importing">选择 .xlsx 文件并导入</el-button>
            </el-upload>
            <el-button @click="downloadTemplate">下载导入模板</el-button>
          </div>
          <p class="import-tip page-text-sub">
            表头需与模板一致：渠道交易号 / 我方支付单号 / 金额 / 交易时间。两个单号至少填一个，
            匹配时先按渠道交易号、再按我方支付单号；金额为空或与渠道不一致会作为坏行或差异留痕。
          </p>
        </el-form-item>
      </el-form>

      <el-alert
        v-if="importResult"
        :type="importResult.failCount > 0 ? 'warning' : 'success'"
        :closable="false"
        show-icon
        class="import-result"
        :title="`共 ${importResult.total} 行：入库 ${importResult.total - importResult.failCount} 行，失败 ${importResult.failCount} 行；匹配 ${importResult.matchedCount} 笔，差异 ${importResult.diffCount} 笔`"
      />
      <el-scrollbar
        v-if="importResult && importResult.failRows && importResult.failRows.length"
        max-height="220"
        class="fail-scroll"
      >
        <div v-for="item in importResult.failRows" :key="item.row" class="fail-list__item">
          <span class="fail-list__row">第 {{ item.row }} 行</span>
          <span class="fail-list__reason">{{ item.reason }}</span>
        </div>
      </el-scrollbar>
      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 批次明细抽屉 -->
    <el-drawer v-model="detailVisible" :title="`批次明细 · ${currentBatch?.batchNo ?? ''}`" size="820px">
      <div class="drawer-toolbar">
        <el-select
          v-model="detailQuery.matchStatus"
          placeholder="全部状态"
          clearable
          class="field-w140"
          @change="handleDetailSearch"
        >
          <el-option
            v-for="(label, value) in MATCH_STATUS_LABELS"
            :key="value"
            :value="value"
            :label="label"
          />
        </el-select>
        <el-input
          v-model="detailQuery.keyword"
          placeholder="渠道交易号 / 我方支付单号 / 订单号"
          clearable
          class="field-w240"
          @keyup.enter="handleDetailSearch"
        >
          <template #append>
            <el-button @click="handleDetailSearch">查询</el-button>
          </template>
        </el-input>
      </div>

      <AppTable v-loading="detailLoading" :data="detailList" class="page-table" border>
        <template #empty>
          <el-empty v-if="detailError" description="明细加载失败">
            <el-button type="primary" @click="loadDetail">重试</el-button>
          </el-empty>
          <el-empty v-else description="暂无明细" />
        </template>
        <el-table-column prop="rowNo" label="账单行" width="80" align="right">
          <template #default="scope">
            <span v-if="scope.row.rowNo">{{ scope.row.rowNo }}</span>
            <span v-else class="page-text-sub">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="channelTradeNo" label="渠道交易号" min-width="180" show-overflow-tooltip />
        <el-table-column prop="ourPayNo" label="我方支付单号" min-width="150" show-overflow-tooltip>
          <template #default="scope">
            <span v-if="scope.row.ourPayNo">{{ scope.row.ourPayNo }}</span>
            <span v-else class="page-text-sub">-</span>
          </template>
        </el-table-column>
        <el-table-column label="账单金额(元)" width="110" align="right">
          <template #default="scope">
            <span class="num">{{ money(scope.row.amount) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="我方金额(元)" width="110" align="right">
          <template #default="scope">
            <span class="num">{{ money(scope.row.ourAmount) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="匹配状态" width="120">
          <template #default="scope">
            <el-tag :type="MATCH_STATUS_TAG_TYPES[scope.row.matchStatus]" effect="plain">
              {{ MATCH_STATUS_LABELS[scope.row.matchStatus] ?? scope.row.matchStatus }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="orderNo" label="订单号" min-width="150" show-overflow-tooltip>
          <template #default="scope">
            <span v-if="scope.row.orderNo">{{ scope.row.orderNo }}</span>
            <span v-else class="page-text-sub">-</span>
          </template>
        </el-table-column>
        <el-table-column prop="payTime" label="交易时间" width="160">
          <template #default="scope">
            <span class="page-text-sub">{{ scope.row.payTime || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="handleRemark" label="处理说明" min-width="140" show-overflow-tooltip>
          <template #default="scope">
            <span class="page-text-sub">{{ scope.row.handleRemark || "-" }}</span>
          </template>
        </el-table-column>
      </AppTable>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="detailQuery.page"
          v-model:page-size="detailQuery.pageSize"
          :page-sizes="[10, 20, 50, 100]"
          :total="detailTotal"
          background
          layout="total, sizes, prev, pager, next"
          @size-change="handleDetailSizeChange"
          @current-change="loadDetail"
        />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type UploadFile, type UploadInstance } from "element-plus";
import ExcelJS from "exceljs";
import PayReconcileAPI, {
  BATCH_STATUS_LABELS,
  BATCH_STATUS_TAG_TYPES,
  MATCH_STATUS_LABELS,
  MATCH_STATUS_TAG_TYPES,
  ReconcileBatchStatus,
  RECONCILE_CHANNEL_LABELS,
  type PayReconcileBatchRecord,
  type PayReconcileDetailRecord,
  type PayReconcileImportRow,
  type PayReconcileImportResult,
  type PayReconcileQuery,
} from "@/api/pay-reconcile";

const loading = ref(false);
const loadError = ref(false);
const list = ref<PayReconcileBatchRecord[]>([]);
const total = ref(0);

const query = ref({
  page: 1,
  pageSize: 10,
  channel: "",
  status: "" as number | "",
  keyword: "",
});
const dateRange = ref<string[] | null>(null);

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function buildParams(): PayReconcileQuery {
  return {
    ...query.value,
    beginDate: dateRange.value && dateRange.value.length === 2 ? dateRange.value[0] : undefined,
    endDate: dateRange.value && dateRange.value.length === 2 ? dateRange.value[1] : undefined,
  };
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await PayReconcileAPI.page(buildParams());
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
  query.value = { page: 1, pageSize: 10, channel: "", status: "", keyword: "" };
  dateRange.value = null;
  loadList();
}

function handleSizeChange() {
  query.value.page = 1;
  loadList();
}

// ==================== 导入 ====================

const importVisible = ref(false);
const uploadRef = ref<UploadInstance>();
const importing = ref(false);
const importResult = ref<PayReconcileImportResult | null>(null);
const importForm = reactive({
  reconcileDate: "",
  channel: "",
  fileName: "",
});

/** 表头关键字 → 字段（按关键字包含匹配，兼容表头括号说明） */
const HEADER_RULES: { field: keyof PayReconcileImportRow; keys: string[] }[] = [
  { field: "channelTradeNo", keys: ["渠道交易号", "交易号", "渠道单号"] },
  { field: "payNo", keys: ["我方支付单号", "支付单号", "商户单号"] },
  { field: "amount", keys: ["金额", "数额"] },
  { field: "payTime", keys: ["交易时间", "支付时间", "时间"] },
];

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

function formatDateTime(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(
    d.getMinutes()
  )}:${pad2(d.getSeconds())}`;
}

/** 读取单元格文本，兼容日期对象、富文本、公式结果 */
function cellText(cell: ExcelJS.Cell): string {
  const value = cell.value as unknown;
  if (value === null || value === undefined) return "";
  if (value instanceof Date) return formatDateTime(value);
  if (typeof value === "object") {
    const v = value as Record<string, unknown>;
    if (Array.isArray(v.richText)) {
      return (v.richText as { text?: string }[]).map((t) => t.text ?? "").join("").trim();
    }
    if (v.text !== undefined) return String(v.text).trim();
    if (v.result !== undefined) {
      return v.result instanceof Date ? formatDateTime(v.result) : String(v.result).trim();
    }
  }
  return String(value).trim();
}

async function parseWorkbook(file: File): Promise<PayReconcileImportRow[]> {
  const buffer = await file.arrayBuffer();
  const workbook = new ExcelJS.Workbook();
  await workbook.xlsx.load(buffer);
  const sheet = workbook.worksheets[0];
  if (!sheet) return [];

  const colToField = new Map<number, keyof PayReconcileImportRow>();
  sheet.getRow(1).eachCell((cell, colNumber) => {
    const header = cellText(cell).replace(/\s+/g, "");
    if (!header) return;
    for (const rule of HEADER_RULES) {
      if (rule.keys.some((key) => header.includes(key))) {
        colToField.set(colNumber, rule.field);
        break;
      }
    }
  });

  const rows: PayReconcileImportRow[] = [];
  sheet.eachRow((row, rowNumber) => {
    if (rowNumber === 1) return;
    const obj: Record<string, unknown> = {};
    let hasValue = false;
    colToField.forEach((field, colNumber) => {
      const text = cellText(row.getCell(colNumber));
      if (text === "") return;
      hasValue = true;
      if (field === "amount") {
        const num = Number(text.replace(/[,，\s]/g, ""));
        obj[field] = Number.isFinite(num) ? num : text;
      } else {
        obj[field] = text;
      }
    });
    if (hasValue) rows.push(obj as PayReconcileImportRow);
  });
  return rows;
}

function openImport() {
  importForm.reconcileDate = "";
  importForm.channel = "";
  importForm.fileName = "";
  importResult.value = null;
  importVisible.value = true;
}

async function onFileChange(file: UploadFile) {
  const raw = file.raw;
  if (!raw) return;
  if (!/\.xlsx$/i.test(raw.name)) {
    ElMessage.warning("仅支持 .xlsx 格式文件");
    uploadRef.value?.clearFiles();
    return;
  }
  if (!importForm.reconcileDate) {
    ElMessage.warning("请先选择对账日期");
    uploadRef.value?.clearFiles();
    return;
  }
  if (!importForm.channel) {
    ElMessage.warning("请先选择对账渠道");
    uploadRef.value?.clearFiles();
    return;
  }
  importing.value = true;
  try {
    const rows = await parseWorkbook(raw);
    if (rows.length === 0) {
      ElMessage.warning("未从表中解析到有效数据行，请按模板填写");
      return;
    }
    importForm.fileName = raw.name;
    const result = await PayReconcileAPI.importRows({
      rows,
      reconcileDate: importForm.reconcileDate,
      channel: importForm.channel,
      fileName: raw.name,
    });
    importResult.value = result;
    if (result.batchId) {
      ElMessage.success(`批次 ${result.batchNo} 已生成：匹配 ${result.matchedCount} 笔，差异 ${result.diffCount} 笔`);
      await loadList();
    } else {
      ElMessage.error("导入失败：" + (result.failRows[0]?.reason ?? "请检查文件格式"));
    }
  } catch (e) {
    const msg = e instanceof Error ? e.message : "请检查文件格式";
    ElMessage.error(`解析或导入失败：${msg}`);
  } finally {
    importing.value = false;
    uploadRef.value?.clearFiles();
  }
}

async function downloadTemplate() {
  const workbook = new ExcelJS.Workbook();
  const sheet = workbook.addWorksheet("渠道账单");
  sheet.columns = [
    { header: "渠道交易号", key: "channelTradeNo", width: 32 },
    { header: "我方支付单号", key: "payNo", width: 24 },
    { header: "金额", key: "amount", width: 12 },
    { header: "交易时间", key: "payTime", width: 22 },
  ];
  const buffer = await workbook.xlsx.writeBuffer();
  const blob = new Blob([buffer], {
    type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = "渠道账单导入模板.xlsx";
  anchor.click();
  URL.revokeObjectURL(url);
}

// ==================== 明细 ====================

const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detailList = ref<PayReconcileDetailRecord[]>([]);
const detailTotal = ref(0);
const currentBatch = ref<PayReconcileBatchRecord | null>(null);
const detailQuery = ref({
  page: 1,
  pageSize: 10,
  matchStatus: "" as number | "",
  keyword: "",
});

async function openDetail(row: PayReconcileBatchRecord) {
  currentBatch.value = row;
  detailQuery.value = { page: 1, pageSize: 10, matchStatus: "", keyword: "" };
  detailVisible.value = true;
  await loadDetail();
}

function buildDetailParams() {
  return {
    page: detailQuery.value.page,
    pageSize: detailQuery.value.pageSize,
    // 差异态一次选一个（我方有渠道无 / 渠道有我方无 / 金额不符），口径与状态机枚举一一对应
    matchStatus: detailQuery.value.matchStatus === "" ? undefined : detailQuery.value.matchStatus,
    keyword: detailQuery.value.keyword || undefined,
  };
}

async function loadDetail() {
  const batch = currentBatch.value;
  if (!batch) return;
  detailLoading.value = true;
  detailError.value = false;
  try {
    const res = await PayReconcileAPI.details(batch.id, buildDetailParams());
    detailList.value = res?.records ?? [];
    detailTotal.value = res?.total ?? 0;
  } catch {
    detailError.value = true;
    detailList.value = [];
    detailTotal.value = 0;
  } finally {
    detailLoading.value = false;
  }
}

function handleDetailSearch() {
  detailQuery.value.page = 1;
  loadDetail();
}

function handleDetailSizeChange() {
  detailQuery.value.page = 1;
  loadDetail();
}

// ==================== 确认核对 ====================

async function handleConfirm(row: PayReconcileBatchRecord) {
  try {
    await ElMessageBox.confirm(
      `确认核对批次 ${row.batchNo}？共 ${row.totalCount} 笔，其中差异 ${row.diffCount} 笔。确认后不可再改，请在备注里写明差异的处理去向。`,
      "确认核对",
      { type: "warning", confirmButtonText: "确认核对", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    const { value } = await ElMessageBox.prompt("差异处理说明（将随批次留档）", "确认核对", {
      confirmButtonText: "确定",
      cancelButtonText: "取消",
      inputPlaceholder: "如：渠道有我方无 2 笔已走线下核销",
      inputValidator: (v: string) => (v && v.trim().length > 0) || "请填写差异处理说明",
    });
    await PayReconcileAPI.confirm(row.id, value.trim());
    ElMessage.success("已确认核对");
    await loadList();
  } catch (e) {
    if (e === "cancel" || e === "close") return;
    const msg = e instanceof Error ? e.message : "确认失败，请稍后重试";
    ElMessage.error(msg);
  }
}

loadList();
</script>

<style scoped lang="scss">
.reconcile-hint {
  margin-bottom: var(--space-3);
}

.num {
  font-variant-numeric: tabular-nums;
}

.diff-num {
  font-weight: var(--font-weight-semibold);
  color: var(--state-danger);
}

.dialog-select {
  width: 100%;
}

.import-actions {
  display: flex;
  gap: var(--space-3);
  align-items: center;
}

.import-tip {
  margin: var(--space-2) 0 0;
}

.import-result {
  margin-top: var(--space-3);
}

.drawer-toolbar {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  margin-bottom: var(--space-3);
}
</style>
