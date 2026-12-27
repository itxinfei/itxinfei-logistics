<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="关键字" prop="keyword">
              <el-input
                v-model="query.keyword"
                placeholder="单号 / 车牌 / 司机"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="类型" prop="costType">
              <el-select v-model="query.costType" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in COST_TYPE_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="审核状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in COST_STATUS_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="归集" prop="collectStatus">
              <el-select v-model="query.collectStatus" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in COLLECT_STATUS_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="费用时间">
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
                v-hasPerm="'finance:cost-expense:import'"
                type="success"
                @click="openImport"
              >
                导入Excel
              </el-button>
              <el-button
                v-hasPerm="'finance:cost-expense:import'"
                type="primary"
                @click="openSubmit"
              >
                手工登记
              </el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="cost-hint"
        title="加油 / ETC 等成本票据采集与审核"
        description="票据单号同租户唯一，重复导入自动跳过；审核通过后，已关联趟次的票据同事务回写趟成本（油费→FUEL、ETC→TOLL），未关联趟次的先置「待归集」，可在操作中补关联；驳回必须填写原因且不计成本。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无成本票据" />
          </template>
          <el-table-column prop="billNo" label="票据单号" min-width="150" show-overflow-tooltip />
          <el-table-column label="车牌/司机" min-width="120" show-overflow-tooltip>
            <template #default="scope">
              <div>{{ scope.row.plateNo || "-" }}</div>
              <div class="page-text-sub">{{ scope.row.driverName || "未填司机" }}</div>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="104" align="center">
            <template #default="scope">
              <el-tag :type="typeTagType(scope.row.costType)" effect="plain">
                {{ COST_TYPE_LABELS[scope.row.costType] ?? scope.row.costType }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="金额(元)" width="116" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column
            prop="expenseTime"
            label="费用时间"
            width="160"
            align="center"
            show-overflow-tooltip
          />
          <el-table-column label="趟次/归集" min-width="140" align="center">
            <template #default="scope">
              <div v-if="scope.row.taskTransportId">趟次 {{ scope.row.taskTransportId }}</div>
              <div v-else class="page-text-sub">未关联趟次</div>
              <el-tag
                size="small"
                effect="plain"
                :type="collectTagType(scope.row.collectStatus)"
                class="collect-tag"
              >
                {{ COLLECT_STATUS_LABELS[scope.row.collectStatus] ?? scope.row.collectStatus ?? "-" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="审核状态" width="108" align="center">
            <template #default="scope">
              <el-tooltip
                v-if="scope.row.approveRemark"
                :content="scope.row.approveRemark"
                placement="top"
              >
                <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                  {{ COST_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                </el-tag>
              </el-tooltip>
              <el-tag v-else :type="statusTagType(scope.row.status)" effect="plain">
                {{ COST_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
              <div v-if="scope.row.approveTime" class="page-text-sub">{{ scope.row.approveTime }}</div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="160" align="center">
            <template #default="scope">
              <template v-if="scope.row.status === CostStatus.PENDING">
                <el-button
                  v-hasPerm="'finance:cost-expense:approve'"
                  link
                  type="success"
                  @click="handleApprove(scope.row as CostExpenseRecord)"
                >
                  通过
                </el-button>
                <el-button
                  v-hasPerm="'finance:cost-expense:approve'"
                  link
                  type="danger"
                  @click="openReject(scope.row as CostExpenseRecord)"
                >
                  驳回
                </el-button>
              </template>
              <template
                v-else-if="
                  scope.row.status === CostStatus.APPROVED &&
                  scope.row.collectStatus === CollectStatus.PENDING
                "
              >
                <el-button
                  v-hasPerm="'finance:cost-expense:approve'"
                  link
                  type="primary"
                  @click="openLink(scope.row as CostExpenseRecord)"
                >
                  补趟次
                </el-button>
              </template>
              <span v-else class="page-text-sub">已处理</span>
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

    <!-- 手工登记弹窗 -->
    <el-dialog v-model="submitVisible" title="成本票据登记" width="560px">
      <el-form :model="form" label-width="118px">
        <el-form-item label="票据单号">
          <el-input
            v-model="form.billNo"
            maxlength="80"
            placeholder="选填，留空时按票据信息自动生成唯一单号"
          />
        </el-form-item>
        <el-form-item label="票据类型" required>
          <el-select v-model="form.costType" placeholder="请选择" class="dialog-select">
            <el-option
              v-for="(label, value) in COST_TYPE_LABELS"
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
        <el-form-item label="费用时间" required>
          <el-date-picker
            v-model="form.expenseTime"
            type="datetime"
            placeholder="选择费用发生时间"
            format="YYYY-MM-DD HH:mm:ss"
            value-format="YYYY-MM-DD HH:mm:ss"
            class="dialog-select"
          />
        </el-form-item>
        <el-form-item label="车牌">
          <el-input v-model="form.plateNo" maxlength="32" placeholder="如 川A12345" />
        </el-form-item>
        <el-form-item label="司机姓名">
          <el-input v-model="form.driverName" maxlength="64" />
        </el-form-item>
        <el-form-item label="关联趟次ID">
          <el-input
            v-model="form.taskTransportId"
            placeholder="选填，填写后审核通过即回写趟成本"
          />
        </el-form-item>
        <el-form-item label="凭证URL">
          <el-input v-model="form.photoUrl" maxlength="500" placeholder="票据照片地址（选填）" />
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
          <el-button @click="submitVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">提交登记</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- Excel 导入弹窗 -->
    <el-dialog v-model="importVisible" title="Excel 批量导入成本票据" width="640px">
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
        表头需与模板一致；类型可填中文（油费 / ETC通行费 / 取件费 / 时段费 / 其他）或编码；单号留空自动生成；重复单号自动跳过。
      </p>
      <el-alert
        v-if="importResult"
        :type="importResult.failCount > 0 ? 'warning' : 'success'"
        :closable="false"
        show-icon
        class="import-result"
        :title="`共 ${importResult.total} 行：成功 ${importResult.successCount}，重复跳过 ${importResult.duplicateCount}，失败 ${importResult.failCount}`"
      />
      <el-scrollbar
        v-if="importResult && importResult.failRows && importResult.failRows.length"
        max-height="220"
        class="fail-scroll"
      >
        <div
          v-for="item in importResult.failRows"
          :key="item.row"
          class="fail-list__item"
        >
          <span class="fail-list__row">第 {{ item.row }} 行</span>
          <span class="fail-list__reason">{{ item.reason }}</span>
        </div>
      </el-scrollbar>
      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- 驳回弹窗 -->
    <el-dialog v-model="rejectVisible" title="驳回成本票据" width="460px">
      <el-form label-width="92px">
        <el-form-item label="票据单号">
          <span>{{ rejectForm.billNo }}</span>
        </el-form-item>
        <el-form-item label="驳回原因" required>
          <el-input
            v-model="rejectForm.remark"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="必填，例如：金额与发票不符、票据重复"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="rejectVisible = false">取消</el-button>
          <el-button type="danger" :loading="submitting" @click="handleReject">确认驳回</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 补关联趟次弹窗 -->
    <el-dialog v-model="linkVisible" title="补关联趟次并归集" width="460px">
      <el-form label-width="110px">
        <el-form-item label="票据单号">
          <span>{{ linkForm.billNo }}</span>
        </el-form-item>
        <el-form-item label="趟次ID" required>
          <el-input v-model="linkForm.taskTransportId" placeholder="work_task_transport.id" />
        </el-form-item>
        <el-form-item label="车辆ID">
          <el-input v-model="linkForm.truckId" placeholder="选填，留空沿用票据" />
        </el-form-item>
        <el-form-item label="司机ID">
          <el-input v-model="linkForm.driverId" placeholder="选填，留空沿用票据" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="linkVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleLink">确认归集</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type UploadFile, type UploadInstance } from "element-plus";
import ExcelJS from "exceljs";
import CostExpenseAPI, {
  CostType,
  CostStatus,
  CollectStatus,
  COST_TYPE_LABELS,
  COST_STATUS_LABELS,
  COLLECT_STATUS_LABELS,
  type CostExpenseRecord,
  type CostExpenseQuery,
  type CostExpenseImportRow,
  type CostExpenseImportResult,
} from "@/api/cost-expense";

const loading = ref(false);
const loadError = ref(false);
const list = ref<CostExpenseRecord[]>([]);
const total = ref(0);
const submitting = ref(false);
const importing = ref(false);

const query = ref<CostExpenseQuery>({ page: 1, pageSize: 10 });
const dateRange = ref<string[] | null>(null);

const submitVisible = ref(false);
const form = reactive({
  billNo: "",
  costType: "",
  amount: undefined as number | undefined,
  expenseTime: "",
  plateNo: "",
  driverName: "",
  taskTransportId: "",
  photoUrl: "",
  remark: "",
});

const importVisible = ref(false);
const uploadRef = ref<UploadInstance>();
const importResult = ref<CostExpenseImportResult | null>(null);

const rejectVisible = ref(false);
const rejectForm = reactive({ id: "", billNo: "", remark: "" });

const linkVisible = ref(false);
const linkForm = reactive({ id: "", billNo: "", taskTransportId: "", truckId: "", driverId: "" });

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function typeTagType(type?: string): "primary" | "success" | "info" | "warning" | "danger" {
  if (type === "GAS") return "warning";
  if (type === "ETC") return "primary";
  return "info";
}

function statusTagType(status?: string): "primary" | "success" | "info" | "warning" | "danger" {
  if (status === CostStatus.APPROVED) return "success";
  if (status === CostStatus.REJECTED) return "danger";
  return "warning";
}

function collectTagType(collect?: string): "primary" | "success" | "info" | "warning" | "danger" {
  if (collect === CollectStatus.COLLECTED) return "success";
  if (collect === CollectStatus.SKIPPED) return "info";
  return "warning";
}

function buildParams(): CostExpenseQuery {
  const params: CostExpenseQuery = { ...query.value };
  if (dateRange.value && dateRange.value.length === 2) {
    params.beginTime = dateRange.value[0];
    params.endTime = dateRange.value[1];
  } else {
    params.beginTime = undefined;
    params.endTime = undefined;
  }
  return params;
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CostExpenseAPI.page(buildParams());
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
  dateRange.value = null;
  loadList();
}

function handleSizeChange() {
  query.value.page = 1;
  loadList();
}

function openSubmit() {
  form.billNo = "";
  form.costType = "";
  form.amount = undefined;
  form.expenseTime = "";
  form.plateNo = "";
  form.driverName = "";
  form.taskTransportId = "";
  form.photoUrl = "";
  form.remark = "";
  submitVisible.value = true;
}

async function handleSubmit() {
  if (!form.costType) {
    ElMessage.warning("请选择票据类型");
    return;
  }
  const amount = form.amount;
  if (typeof amount !== "number" || !(amount > 0)) {
    ElMessage.warning("请填写正确的票据金额");
    return;
  }
  if (!form.expenseTime) {
    ElMessage.warning("请选择费用发生时间");
    return;
  }
  submitting.value = true;
  try {
    await CostExpenseAPI.submit({ ...form, amount });
    ElMessage.success("登记成功，待审核");
    submitVisible.value = false;
    await loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出，弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

function openImport() {
  importResult.value = null;
  importVisible.value = true;
}

const TYPE_LABEL_TO_CODE: Record<string, string> = Object.fromEntries(
  Object.entries(COST_TYPE_LABELS).map(([code, label]) => [label, code])
);

/** 表头关键字 → 字段（按关键字包含匹配，兼容表头括号说明） */
const HEADER_RULES: { field: keyof CostExpenseImportRow; keys: string[] }[] = [
  { field: "billNo", keys: ["票据单号", "单号", "流水号"] },
  { field: "plateNo", keys: ["车牌"] },
  { field: "driverName", keys: ["司机"] },
  { field: "taskTransportId", keys: ["趟次"] },
  { field: "costType", keys: ["类型"] },
  { field: "amount", keys: ["金额"] },
  { field: "expenseTime", keys: ["费用时间", "发生时间", "时间"] },
  { field: "photoUrl", keys: ["凭证", "照片"] },
  { field: "remark", keys: ["备注"] },
];

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

function formatDateTime(d: Date): string {
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(
    d.getHours()
  )}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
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

function normalizeType(raw: string): string {
  const text = raw.trim();
  const upper = text.toUpperCase();
  if ((Object.values(CostType) as string[]).includes(upper)) return upper;
  return TYPE_LABEL_TO_CODE[text] ?? text;
}

async function parseWorkbook(file: File): Promise<CostExpenseImportRow[]> {
  const buffer = await file.arrayBuffer();
  const workbook = new ExcelJS.Workbook();
  await workbook.xlsx.load(buffer);
  const sheet = workbook.worksheets[0];
  if (!sheet) return [];

  const colToField = new Map<number, keyof CostExpenseImportRow>();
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

  const rows: CostExpenseImportRow[] = [];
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
      } else if (field === "costType") {
        obj[field] = normalizeType(text);
      } else {
        obj[field] = text;
      }
    });
    if (hasValue) rows.push(obj as CostExpenseImportRow);
  });
  return rows;
}

async function onFileChange(file: UploadFile) {
  const raw = file.raw;
  if (!raw) return;
  if (!/\.xlsx$/i.test(raw.name)) {
    ElMessage.warning("仅支持 .xlsx 格式文件");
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
    const result = await CostExpenseAPI.importRows(rows);
    importResult.value = result;
    if (result.successCount > 0) {
      ElMessage.success(`成功导入 ${result.successCount} 条`);
      await loadList();
    } else if (result.failCount === 0) {
      ElMessage.info("没有新记录，可能全部为重复单号");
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
  const sheet = workbook.addWorksheet("成本票据");
  sheet.columns = [
    { header: "票据单号", key: "billNo", width: 26 },
    { header: "车牌", key: "plateNo", width: 12 },
    { header: "司机姓名", key: "driverName", width: 12 },
    { header: "趟次ID", key: "taskTransportId", width: 20 },
    { header: "票据类型", key: "costType", width: 16 },
    { header: "金额", key: "amount", width: 12 },
    { header: "费用时间", key: "expenseTime", width: 22 },
    { header: "凭证URL", key: "photoUrl", width: 20 },
    { header: "备注", key: "remark", width: 24 },
  ];
  const buffer = await workbook.xlsx.writeBuffer();
  const blob = new Blob([buffer], {
    type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  });
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement("a");
  anchor.href = url;
  anchor.download = "成本票据导入模板.xlsx";
  anchor.click();
  URL.revokeObjectURL(url);
}

async function handleApprove(row: CostExpenseRecord) {
  const tip = row.taskTransportId
    ? `确认通过票据 ${row.billNo}（${money(row.amount)} 元）？将同步回写趟次 ${row.taskTransportId} 的趟成本，审核后不可重复操作。`
    : `确认通过票据 ${row.billNo}（${money(row.amount)} 元）？该票据未关联趟次，通过后将置为「待归集」，可稍后补关联。`;
  try {
    await ElMessageBox.confirm(tip, "审核通过", {
      type: "success",
      confirmButtonText: "确认通过",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  try {
    await CostExpenseAPI.approve(row.id);
    ElMessage.success("已审核通过");
    await loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出
  }
}

function openReject(row: CostExpenseRecord) {
  rejectForm.id = row.id;
  rejectForm.billNo = row.billNo;
  rejectForm.remark = "";
  rejectVisible.value = true;
}

async function handleReject() {
  const remark = rejectForm.remark.trim();
  if (!remark) {
    ElMessage.warning("请填写驳回原因");
    return;
  }
  submitting.value = true;
  try {
    await CostExpenseAPI.reject(rejectForm.id, remark);
    ElMessage.success("已驳回");
    rejectVisible.value = false;
    await loadList();
  } catch {
    // 弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

function openLink(row: CostExpenseRecord) {
  linkForm.id = row.id;
  linkForm.billNo = row.billNo;
  linkForm.taskTransportId = row.taskTransportId ? String(row.taskTransportId) : "";
  linkForm.truckId = row.truckId ? String(row.truckId) : "";
  linkForm.driverId = row.driverId ? String(row.driverId) : "";
  linkVisible.value = true;
}

async function handleLink() {
  const taskTransportId = linkForm.taskTransportId.trim();
  if (!taskTransportId) {
    ElMessage.warning("请填写关联趟次ID");
    return;
  }
  submitting.value = true;
  try {
    await CostExpenseAPI.linkTask(linkForm.id, {
      taskTransportId,
      truckId: linkForm.truckId.trim() || undefined,
      driverId: linkForm.driverId.trim() || undefined,
    });
    ElMessage.success("已补关联并归集到趟成本");
    linkVisible.value = false;
    await loadList();
  } catch {
    // 弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

loadList();
</script>

<style lang="scss" scoped>
.cost-hint {
  margin-bottom: var(--space-3);
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

.amount-input {
  width: 100%;
}

.dialog-select {
  width: 100%;
}

.collect-tag {
  margin-top: var(--space-1);
}

.import-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.import-tip {
  margin: var(--space-2) 0 0;
}

.import-result {
  margin-top: var(--space-3);
}

.fail-table {
  margin-top: var(--space-2);
}
</style>
