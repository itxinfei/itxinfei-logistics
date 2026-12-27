<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选（左筛选，右侧无主操作：应付由任务交付自动生成，不提供手工新建） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="应付单号" prop="payableNo">
              <el-input
                v-model="query.payableNo"
                placeholder="应付单号（CP 开头）"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="承运商ID" prop="carrierId">
              <el-input
                v-model="query.carrierId"
                placeholder="承运商 id"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in PAYABLE_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:freight-bill:page'" link type="primary" @click="goFreightBill">
            ← 客户应收
          </el-button>
          <el-button v-hasPerm="'finance:payable:page'" :icon="Calendar" @click="openMonthly">
            月结对账
          </el-button>
        </div>
      </div>

      <!-- 口径说明：固定价属过渡态，接费率卡后此提示可撤 -->
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="payable-hint"
        title="金额口径"
        description="当前按「外协承运商每趟固定价」归集（POD-06 费率卡未建，属过渡口径）；自有车队不生成应付，其成本走司机结算。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无承运商应付（外协任务交付后自动生成）" />
          </template>
          <el-table-column prop="payableNo" label="应付单号" :min-width="isMobile ? 132 : 147" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.payableNo }}</div>
              <!-- 手机端精简列：任务、承运商、金额口径、确认时间并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">任务 {{ scope.row.tranOrderId || "-" }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ scope.row.carrierId || "-" }} · {{ scope.row.priceSource === "RATE_CARD" ? "费率卡" : "固定价" }}</div>
              <div v-if="isMobile" class="page-text-sub">{{ money(scope.row.amount) }} 元<template v-if="scope.row.confirmTime"> · 确认 {{ formatShortTime(scope.row.confirmTime) }}</template></div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="tranOrderId" label="运输任务" min-width="147" show-overflow-tooltip align="center"/>
          <el-table-column v-if="!isMobile" prop="carrierId" label="承运商ID" min-width="131" show-overflow-tooltip align="center"/>
          <el-table-column v-if="!isMobile" label="金额(元)" width="109" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="口径" width="101" align="center">
            <template #default="scope">
              <el-tag size="small" effect="plain" :type="scope.row.priceSource === 'RATE_CARD' ? 'success' : 'info'">
                {{ scope.row.priceSource === "RATE_CARD" ? "费率卡" : "固定价" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" :width="isMobile ? 76 : 93" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ PAYABLE_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="确认" min-width="132" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.confirmTime">{{ scope.row.confirmTime }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 84 : 140" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.status === PayableStatus.PENDING"
                v-hasPerm="'finance:payable:confirm'"
                link
                type="success"
                @click="openConfirm(scope.row as CarrierPayableRecord)"
              >
                确认
              </el-button>
              <el-button
                v-if="scope.row.status === PayableStatus.CONFIRMED"
                v-hasPerm="'finance:payable:write-off'"
                link
                type="primary"
                @click="handleWriteOff(scope.row as CarrierPayableRecord)"
              >
                核销
              </el-button>
              <span v-if="scope.row.status === PayableStatus.WRITTEN_OFF" class="page-text-sub">已结清</span>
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

    <!-- 月结对账单抽屉：条件 → 汇总 → 明细 → 导出（导出走后端白名单并写留痕） -->
    <el-drawer v-model="monthlyVisible" size="min(860px, 92%)" append-to-body>
      <template #header>
        <div class="drawer-header">
          <span>承运商月结对账单</span>
          <el-tag v-if="monthly" size="small" type="info" effect="plain">{{ monthly.month }}</el-tag>
        </div>
      </template>

      <el-form :model="monthlyForm" inline class="monthly-form" @submit.prevent>
        <el-form-item label="承运商ID" required>
          <el-input v-model="monthlyForm.carrierId" placeholder="承运商 id" clearable class="field-w180" />
        </el-form-item>
        <el-form-item label="月份" required>
          <el-date-picker
            v-model="monthlyForm.month"
            type="month"
            value-format="YYYY-MM"
            placeholder="选择月份"
            class="field-w150"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="monthlyLoading" @click="loadMonthly">生成对账单</el-button>
          <el-button
            v-hasPerm="'finance:payable:export'"
            :loading="exporting"
            :disabled="!monthly || monthly.payableCount === 0"
            @click="handleExport"
          >
            导出 CSV
          </el-button>
        </el-form-item>
      </el-form>

      <div v-loading="monthlyLoading">
        <template v-if="monthly">
          <el-row :gutter="12" class="monthly-cards">
            <el-col :xs="12" :sm="6">
              <div class="monthly-card">
                <div class="monthly-card__label">本月应付</div>
                <div class="monthly-card__value">{{ money(monthly.totalAmount) }}</div>
                <div class="monthly-card__hint">{{ monthly.payableCount }} 趟</div>
              </div>
            </el-col>
            <el-col :xs="12" :sm="6">
              <div class="monthly-card">
                <div class="monthly-card__label">待确认</div>
                <div class="monthly-card__value monthly-card__value--warn">{{ money(monthly.pendingAmount) }}</div>
                <div class="monthly-card__hint">{{ monthly.pendingCount }} 趟 · 需与承运商核对</div>
              </div>
            </el-col>
            <el-col :xs="12" :sm="6">
              <div class="monthly-card">
                <div class="monthly-card__label">已确认待核销</div>
                <div class="monthly-card__value">{{ money(monthly.confirmedAmount) }}</div>
                <div class="monthly-card__hint">{{ monthly.confirmedCount }} 趟</div>
              </div>
            </el-col>
            <el-col :xs="12" :sm="6">
              <div class="monthly-card">
                <div class="monthly-card__label">已核销</div>
                <div class="monthly-card__value monthly-card__value--ok">{{ money(monthly.writtenOffAmount) }}</div>
                <div class="monthly-card__hint">{{ monthly.writtenOffCount }} 趟</div>
              </div>
            </el-col>
          </el-row>

          <AppTable :data="monthly.items" border size="small" max-height="420">
            <template #empty>
              <el-empty description="该承运商本月无应付" />
            </template>
            <el-table-column prop="payableNo" label="应付单号" min-width="160" show-overflow-tooltip align="center"/>
            <el-table-column prop="tranOrderId" label="运输任务" min-width="150" show-overflow-tooltip align="center"/>
            <el-table-column label="金额(元)" width="110" align="center">
              <template #default="scope">{{ money(scope.row.amount) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="scope">
                <el-tag :type="statusTagType(scope.row.status)" effect="plain" size="small">
                  {{ PAYABLE_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生成时间" min-width="150" show-overflow-tooltip align="center">
              <template #default="scope">{{ scope.row.createTime ?? "-" }}</template>
            </el-table-column>
          </AppTable>
        </template>
        <el-empty v-else description="填承运商与月份后生成对账单" />
      </div>
    </el-drawer>

    <!-- 确认弹窗：差异说明可选填，落了就进 remark 留痕 -->
    <el-dialog v-model="confirmVisible" title="确认承运商应付" width="440px">
      <el-form :model="confirmForm" label-width="90px">
        <el-form-item label="应付单号">
          <span>{{ confirmForm.payableNo }}</span>
        </el-form-item>
        <el-form-item label="应付金额">
          <span class="amount-strong">{{ money(confirmForm.amount) }} 元</span>
        </el-form-item>
        <el-form-item label="差异说明">
          <el-input
            v-model="confirmForm.remark"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="金额与协议不符时填写原因（可空）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="confirmVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleConfirm">确认</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { formatShortTime } from "@/utils/format";
import { useRouter } from "vue-router";
import { Calendar } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import PayableAPI, {
  PayableStatus,
  PAYABLE_STATUS_LABELS,
  type CarrierPayableRecord,
  type PayableMonthlySummary,
  type PayablePageQuery,
} from "@/api/payable";

const isMobile = useIsMobile();
const loading = ref(false);
const router = useRouter();

/** 跳邻近页：客户应收账单（菜单 250），与承运商应付同属财务结算簇 */
function goFreightBill() {
  router.push({ path: "/freight-bill" });
}
const loadError = ref(false);
const list = ref<CarrierPayableRecord[]>([]);
const total = ref(0);
const submitting = ref(false);

const query = ref<PayablePageQuery>({ page: 1, pageSize: 10 });

const confirmVisible = ref(false);
const confirmForm = reactive<{ id: string; payableNo: string; amount: number; remark: string }>({
  id: "",
  payableNo: "",
  amount: 0,
  remark: "",
});

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function statusTagType(status?: number): "info" | "warning" | "success" {
  if (status === PayableStatus.CONFIRMED) {
    return "warning";
  }
  if (status === PayableStatus.WRITTEN_OFF) {
    return "success";
  }
  return "info";
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await PayableAPI.page(query.value);
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
  } catch {
    // 失败由请求拦截器统一提示；这里清空并置错误态，允许重试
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

function openConfirm(row: CarrierPayableRecord) {
  confirmForm.id = row.id;
  confirmForm.payableNo = row.payableNo;
  confirmForm.amount = row.amount;
  confirmForm.remark = "";
  confirmVisible.value = true;
}

async function handleConfirm() {
  submitting.value = true;
  try {
    await PayableAPI.confirm(confirmForm.id, confirmForm.remark || undefined);
    ElMessage.success("已确认");
    confirmVisible.value = false;
    await loadList();
  } catch {
    // 失败提示由拦截器统一处理，弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

async function handleWriteOff(row: CarrierPayableRecord) {
  try {
    await ElMessageBox.confirm(
      `确认核销应付单 ${row.payableNo}（${money(row.amount)} 元）？核销后状态不可回退。`,
      "核销确认",
      { type: "warning", confirmButtonText: "核销", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await PayableAPI.writeOff(row.id);
    ElMessage.success("已核销");
    await loadList();
  } catch {
    // 同上
  }
}

loadList();

/** ---------- 月结对账单（卡 D ④） ---------- */
/** 默认月份取本地当月：与后端 YearMonth.now() 口径一致（同一时区） */
function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

const monthlyVisible = ref(false);
const monthlyLoading = ref(false);
const exporting = ref(false);
const monthly = ref<PayableMonthlySummary | null>(null);
const monthlyForm = reactive<{ carrierId: string; month: string }>({
  carrierId: "",
  month: currentMonth(),
});

function openMonthly() {
  // 列表已按承运商筛选时直接带入，省一次输入
  monthlyForm.carrierId = query.value.carrierId?.trim() || "";
  monthlyForm.month = currentMonth();
  monthly.value = null;
  monthlyVisible.value = true;
}

async function loadMonthly() {
  const carrierId = monthlyForm.carrierId.trim();
  if (!carrierId) {
    ElMessage.warning("请填写承运商ID");
    return;
  }
  if (!monthlyForm.month) {
    ElMessage.warning("请选择月份");
    return;
  }
  monthlyLoading.value = true;
  try {
    monthly.value = await PayableAPI.monthlySummary(carrierId, monthlyForm.month);
  } catch {
    // 失败提示由请求拦截器统一弹出，保留上次结果便于对照
  } finally {
    monthlyLoading.value = false;
  }
}

async function handleExport() {
  const carrierId = monthlyForm.carrierId.trim();
  if (!carrierId || !monthlyForm.month) return;
  exporting.value = true;
  try {
    const rows = await PayableAPI.monthlyExport(carrierId, monthlyForm.month);
    if (!rows || rows.length === 0) {
      ElMessage.warning("该月无可导出的应付");
      return;
    }
    downloadCsv(rows, carrierId, monthlyForm.month);
    ElMessage.success(`已导出 ${rows.length} 行（已记录导出留痕）`);
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    exporting.value = false;
  }
}

/** 行数据 → CSV：列序由后端白名单固定，前端不再增删列 */
function downloadCsv(rows: Record<string, string>[], carrierId: string, month: string) {
  const header = Object.keys(rows[0] ?? {});
  const body = rows.map((row) =>
    header.map((key) => `"${String(row[key] ?? "").replace(/"/g, '""')}"`).join(",")
  );
  // BOM 头避免 Excel 直开中文乱码
  const csv = `\uFEFF${[header.join(","), ...body].join("\r\n")}`;
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = `承运商对账单_${carrierId}_${month}.csv`;
  link.click();
  URL.revokeObjectURL(url);
}
</script>

<style lang="scss" scoped>
.payable-hint {
  margin-bottom: var(--space-3);
}

// 金额强调：等宽数字，避免列内数字抖动（与 freightBill/driverSettlement 同款口径）
.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

/* ---------- 月结对账单抽屉 ---------- */

.drawer-header {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  font-weight: var(--font-weight-semibold);
}

.monthly-form {
  margin-bottom: var(--space-3);
}

.monthly-cards {
  margin-bottom: var(--space-4);
}

.monthly-card {
  padding: var(--space-3) var(--space-4);
  background: var(--content-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-md);
}

.monthly-card__label {
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.monthly-card__value {
  margin-top: var(--space-1);
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);
}

.monthly-card__value--warn {
  color: var(--el-color-warning);
}

.monthly-card__value--ok {
  color: var(--el-color-success);
}

.monthly-card__hint {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}
</style>
