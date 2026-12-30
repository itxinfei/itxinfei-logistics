<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="对账单号" prop="billNo">
              <el-input
                v-model="query.billNo"
                placeholder="对账单号（PB 开头）"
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
                  v-for="(label, value) in PAYABLE_BILL_STATUS_LABELS"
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
          <el-button v-hasPerm="'finance:payable-payment:page'" link type="primary" @click="goPayment">
            付款单 →
          </el-button>
          <el-button v-hasPerm="'finance:payable-bill:generate'" type="primary" :icon="DocumentAdd" @click="openGenerate">
            生成对账单
          </el-button>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="bill-hint"
        title="对账单是付款的凭据"
        description="按承运商 + 账期归集「已确认且未归集」的应付；确认后金额不再随明细漂移，如需调整请走差异行（仅待确认态可改）。月结锁定后本单全冻（差异增删、付款申请一律拒绝），需反锁并填写原因才能继续。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无对账单（点右上角「生成对账单」按承运商+账期归集）" />
          </template>
          <el-table-column prop="billNo" label="对账单号" min-width="153" show-overflow-tooltip align="center"/>
          <el-table-column prop="carrierId" label="承运商ID" min-width="129" show-overflow-tooltip align="center"/>
          <el-table-column prop="periodMonth" label="账期" width="95" align="center"/>
          <el-table-column label="账单总额(元)" width="121" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.totalAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="差异合计(元)" width="112" align="center">
            <template #default="scope">
              <span :class="scope.row.diffAmount ? 'amount-diff' : 'page-text-sub'">
                {{ scope.row.diffAmount ? money(scope.row.diffAmount) : "0.00" }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="95" align="center">
            <template #default="scope">
              <el-tag :type="billStatusTagType(scope.row.status)" effect="plain">
                {{ PAYABLE_BILL_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="锁状态" width="132" align="center">
            <template #default="scope">
              <el-tooltip
                v-if="scope.row.lockStatus === PayableBillLockStatus.LOCKED"
                :content="lockHint(scope.row)"
                placement="top"
              >
                <el-tag type="danger" effect="plain">已锁</el-tag>
              </el-tooltip>
              <span v-else class="page-text-sub">未锁</span>
            </template>
          </el-table-column>
          <el-table-column label="确认时间" min-width="146" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.confirmTime">{{ scope.row.confirmTime }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="217" align="center">
            <template #default="scope">
              <el-button link type="primary" @click="openDetail(scope.row as CarrierPayableBillRecord)">
                详情
              </el-button>
              <el-button
                v-if="scope.row.status === PayableBillStatus.PENDING"
                v-hasPerm="'finance:payable-bill:confirm'"
                link
                type="success"
                @click="openConfirm(scope.row as CarrierPayableBillRecord)"
              >
                确认
              </el-button>
              <el-button
                v-if="
                  scope.row.status === PayableBillStatus.CONFIRMED &&
                  scope.row.lockStatus !== PayableBillLockStatus.LOCKED
                "
                v-hasPerm="'finance:payable-bill:lock'"
                link
                type="warning"
                :loading="lockingId === scope.row.id"
                @click="handleLock(scope.row as CarrierPayableBillRecord)"
              >
                锁定
              </el-button>
              <el-button
                v-if="scope.row.lockStatus === PayableBillLockStatus.LOCKED"
                v-hasPerm="'finance:payable-bill:lock'"
                link
                type="primary"
                :loading="unlockingId === scope.row.id"
                @click="handleUnlock(scope.row as CarrierPayableBillRecord)"
              >
                反锁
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

    <!-- 生成对账单弹窗 -->
    <el-dialog v-model="generateVisible" title="生成对账单" width="420px">
      <el-form :model="generateForm" label-width="90px">
        <el-form-item label="承运商ID" required>
          <el-input v-model="generateForm.carrierId" placeholder="承运商 id" clearable class="field-w180" />
        </el-form-item>
        <el-form-item label="账期" required>
          <el-date-picker
            v-model="generateForm.month"
            type="month"
            value-format="YYYY-MM"
            placeholder="选择账期"
            class="field-w150"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="generateVisible = false">取消</el-button>
          <el-button type="primary" :loading="generating" @click="handleGenerate">生成</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 确认弹窗：备注可选，落了进 remark 留痕 -->
    <el-dialog v-model="confirmVisible" title="确认对账单" width="440px">
      <el-form :model="confirmForm" label-width="90px">
        <el-form-item label="对账单号">
          <span>{{ confirmForm.billNo }}</span>
        </el-form-item>
        <el-form-item label="账单总额">
          <span class="amount-strong">{{ money(confirmForm.totalAmount) }} 元</span>
        </el-form-item>
        <el-form-item label="备注">
          <el-input
            v-model="confirmForm.remark"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="与承运商核对说明（可空）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="confirmVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleConfirmBill">确认</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 详情抽屉：账单头 + 归集应付明细 + 差异行管理（仅待确认态可加/删差异） -->
    <el-drawer v-model="detailVisible" size="min(900px, 94%)" append-to-body>
      <template #header>
        <div class="drawer-header">
          <span>对账单详情</span>
          <el-tag v-if="detail" size="small" :type="billStatusTagType(detail.bill.status)" effect="plain">
            {{ PAYABLE_BILL_STATUS_LABELS[detail.bill.status] ?? detail.bill.status }}
          </el-tag>
        </div>
      </template>

      <div v-loading="detailLoading">
        <template v-if="detail">
          <el-alert
            v-if="isBillLocked(detail.bill)"
            type="warning"
            :closable="false"
            show-icon
            class="bill-hint"
            title="对账单已锁定（已关账）"
            :description="lockDesc(detail.bill)"
          />
          <el-row :gutter="12" class="bill-cards">
            <el-col :xs="12" :sm="6">
              <div class="bill-card">
                <div class="bill-card__label">对账单号</div>
                <div class="bill-card__value bill-card__value--text">{{ detail.bill.billNo }}</div>
              </div>
            </el-col>
            <el-col :xs="12" :sm="6">
              <div class="bill-card">
                <div class="bill-card__label">账期</div>
                <div class="bill-card__value bill-card__value--text">{{ detail.bill.periodMonth }}</div>
              </div>
            </el-col>
            <el-col :xs="12" :sm="6">
              <div class="bill-card">
                <div class="bill-card__label">账单总额(元)</div>
                <div class="bill-card__value amount-strong">{{ money(detail.bill.totalAmount) }}</div>
              </div>
            </el-col>
            <el-col :xs="12" :sm="6">
              <div class="bill-card">
                <div class="bill-card__label">差异合计(元)</div>
                <div class="bill-card__value" :class="detail.bill.diffAmount ? 'amount-diff' : ''">
                  {{ money(detail.bill.diffAmount) }}
                </div>
              </div>
            </el-col>
          </el-row>

          <div class="section-title">归集应付明细（{{ detail.items.length }} 行）</div>
          <AppTable :data="detail.items" border size="small" max-height="280" class="section-table">
            <template #empty>
              <el-empty description="无归集明细" />
            </template>
            <el-table-column prop="payableNo" label="应付单号" min-width="160" show-overflow-tooltip align="center"/>
            <el-table-column prop="tranOrderId" label="运输任务" min-width="150" show-overflow-tooltip align="center"/>
            <el-table-column label="金额(元)" width="110" align="center">
              <template #default="scope">{{ money(scope.row.amount) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="90" align="center">
              <template #default="scope">
                <el-tag :type="payableStatusTagType(scope.row.status)" effect="plain" size="small">
                  {{ PAYABLE_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生成时间" min-width="150" show-overflow-tooltip align="center">
              <template #default="scope">{{ scope.row.createTime ?? "-" }}</template>
            </el-table-column>
          </AppTable>

          <div class="section-title">差异行（{{ detail.diffs.length }} 行）</div>
          <AppTable :data="detail.diffs" border size="small" max-height="240" class="section-table">
            <template #empty>
              <el-empty description="无差异行（如需调整账单金额，在下方追加）" />
            </template>
            <el-table-column label="金额(元)" width="110" align="center">
              <template #default="scope">
                <span :class="scope.row.amount >= 0 ? 'amount-diff' : 'amount-strong'">
                  {{ money(scope.row.amount) }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="原因" width="150" align="center">
              <template #default="scope">
                {{ PAYABLE_BILL_DIFF_REASON_LABELS[scope.row.reason] ?? scope.row.reason }}
              </template>
            </el-table-column>
            <el-table-column prop="remark" label="说明" min-width="160" show-overflow-tooltip align="center"/>
            <el-table-column v-if="detail.bill.status === PayableBillStatus.PENDING && !isBillLocked(detail.bill)" label="操作" width="90" align="center">
              <template #default="scope">
                <el-button
                  v-hasPerm="'finance:payable-bill:diff'"
                  link
                  type="danger"
                  @click="handleRemoveDiff(scope.row as PayableBillDiffRecord)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>
          </AppTable>

          <template v-if="detail.bill.status === PayableBillStatus.PENDING && !isBillLocked(detail.bill)">
            <div class="section-title">追加差异（正数补付 / 负数扣回）</div>
            <el-form :model="diffForm" inline class="diff-form" @submit.prevent>
              <el-form-item label="关联应付">
                <el-input
                  v-model="diffForm.payableId"
                  placeholder="整单级可留空"
                  clearable
                  class="field-w140"
                />
              </el-form-item>
              <el-form-item label="金额(元)" required>
                <el-input
                  v-model="diffForm.amount"
                  placeholder="如 -50.00"
                  clearable
                  class="field-w140"
                />
              </el-form-item>
              <el-form-item label="原因" required>
                <el-select v-model="diffForm.reason" placeholder="选择原因" class="field-w160">
                  <el-option
                    v-for="(label, value) in PAYABLE_BILL_DIFF_REASON_LABELS"
                    :key="value"
                    :value="value"
                    :label="label"
                  />
                </el-select>
              </el-form-item>
              <el-form-item label="说明">
                <el-input v-model="diffForm.remark" placeholder="选填" clearable class="field-w180" />
              </el-form-item>
              <el-form-item>
                <el-button
                  v-hasPerm="'finance:payable-bill:diff'"
                  type="primary"
                  :loading="diffSubmitting"
                  @click="handleAddDiff"
                >
                  追加并重算
                </el-button>
              </el-form-item>
            </el-form>
          </template>

          <div class="drawer-footer">
            <el-button @click="detailVisible = false">关闭</el-button>
            <el-button
              v-if="detail.bill.status === PayableBillStatus.CONFIRMED"
              v-hasPerm="'finance:payable-payment:apply'"
              type="primary"
              :loading="payApplying"
              :disabled="isBillLocked(detail.bill)"
              @click="handleApplyPayment"
            >
              申请付款
            </el-button>
          </div>
        </template>
        <el-empty v-else description="暂无数据" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { DocumentAdd } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import PayableBillAPI, {
  PayableBillStatus,
  PayableBillLockStatus,
  PAYABLE_BILL_STATUS_LABELS,
  PAYABLE_BILL_DIFF_REASON_LABELS,
  type CarrierPayableBillRecord,
  type PayableBillDetail,
  type PayableBillDiffRecord,
  type PayableBillDiffPayload,
  type PayableBillPageQuery,
} from "@/api/payable/bill";
import PayablePaymentAPI from "@/api/payable/payment";
import {
  PayableStatus,
  PAYABLE_STATUS_LABELS,
} from "@/api/payable";

const router = useRouter();

const loading = ref(false);
const loadError = ref(false);
const list = ref<CarrierPayableBillRecord[]>([]);
const total = ref(0);
const submitting = ref(false);

const query = ref<PayableBillPageQuery>({ page: 1, pageSize: 10 });

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function billStatusTagType(status?: number): "info" | "warning" | "success" {
  if (status === PayableBillStatus.CONFIRMED) {
    return "warning";
  }
  if (status === PayableBillStatus.PAID) {
    return "success";
  }
  return "info";
}

function payableStatusTagType(status?: number): "info" | "warning" | "success" {
  if (status === PayableStatus.CONFIRMED) {
    return "warning";
  }
  if (status === PayableStatus.WRITTEN_OFF) {
    return "success";
  }
  return "info";
}

/** ---------- 月结锁定 / 反锁（《139》D-71② A 钱路闭环）---------- */
const lockingId = ref("");
const unlockingId = ref("");

function isBillLocked(bill?: CarrierPayableBillRecord | null): boolean {
  return !!bill && bill.lockStatus === PayableBillLockStatus.LOCKED;
}

/** 列表「已锁」标签的悬浮说明：锁定人 + 锁定时间 */
function lockHint(row: CarrierPayableBillRecord): string {
  const by = row.lockBy ?? "-";
  const time = row.lockTime ?? "-";
  return `锁定人 ${by} · ${time}`;
}

/** 详情抽屉的锁定提示：含最近一次反锁留痕 */
function lockDesc(bill: CarrierPayableBillRecord): string {
  const base = isBillLocked(bill)
    ? `锁定人 ${bill.lockBy ?? "-"} · ${bill.lockTime ?? "-"}`
    : "";
  const history = bill.unlockReason
    ? `；上次反锁原因：${bill.unlockReason}${bill.unlockBy ? `（${bill.unlockBy} ${bill.unlockTime ?? ""}）` : ""}`
    : "";
  return `${base}${history}。锁定期间差异增删与付款申请均被拒绝，如需调整请先反锁并填写原因。`;
}

async function handleLock(row: CarrierPayableBillRecord) {
  try {
    await ElMessageBox.confirm(
      `锁定后本单全冻：差异增删、付款申请一律拒绝。确认锁定对账单 ${row.billNo}？`,
      "月结锁定",
      { type: "warning", confirmButtonText: "锁定", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  lockingId.value = row.id;
  try {
    await PayableBillAPI.lock(row.id);
    ElMessage.success("对账单已锁定");
    if (detailVisible.value && detail.value?.bill.id === row.id) {
      await loadDetail(row.id);
    }
    await loadList();
  } catch {
    // 失败提示由拦截器统一弹出（状态变更/未确认等场景后端已给明确文案）
  } finally {
    lockingId.value = "";
  }
}

async function handleUnlock(row: CarrierPayableBillRecord) {
  let reason = "";
  try {
    const res = await ElMessageBox.prompt(
      `反锁后恢复差异调整与付款申请，请填写反锁原因（必填，留痕操作人与时间）`,
      "反锁对账单",
      {
        inputPlaceholder: "如：承运商反馈单价口径需重核",
        inputValidator: (value: string) => !!value.trim() || "反锁原因必填",
        confirmButtonText: "反锁",
        cancelButtonText: "取消",
        type: "warning",
      }
    );
    reason = res.value.trim();
  } catch {
    return;
  }
  unlockingId.value = row.id;
  try {
    await PayableBillAPI.unlock(row.id, reason);
    ElMessage.success("对账单已反锁");
    if (detailVisible.value && detail.value?.bill.id === row.id) {
      await loadDetail(row.id);
    }
    await loadList();
  } catch {
    // 同上
  } finally {
    unlockingId.value = "";
  }
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await PayableBillAPI.page(query.value);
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

/** ---------- 生成对账单 ---------- */
function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

const generateVisible = ref(false);
const generating = ref(false);
const generateForm = reactive<{ carrierId: string; month: string }>({
  carrierId: "",
  month: currentMonth(),
});

function openGenerate() {
  generateForm.carrierId = query.value.carrierId?.trim() || "";
  generateForm.month = currentMonth();
  generateVisible.value = true;
}

async function handleGenerate() {
  const carrierId = generateForm.carrierId.trim();
  if (!carrierId) {
    ElMessage.warning("请填写承运商ID");
    return;
  }
  if (!generateForm.month) {
    ElMessage.warning("请选择账期");
    return;
  }
  generating.value = true;
  try {
    const bill = await PayableBillAPI.generate(carrierId, generateForm.month);
    ElMessage.success(`对账单 ${bill.billNo} 已生成`);
    generateVisible.value = false;
    await loadList();
  } catch {
    // 失败提示由拦截器统一弹出（无可归集行等场景后端已给明确文案）
  } finally {
    generating.value = false;
  }
}

/** ---------- 确认 ---------- */
const confirmVisible = ref(false);
const confirmForm = reactive<{ id: string; billNo: string; totalAmount: number; remark: string }>({
  id: "",
  billNo: "",
  totalAmount: 0,
  remark: "",
});

function openConfirm(row: CarrierPayableBillRecord) {
  confirmForm.id = row.id;
  confirmForm.billNo = row.billNo;
  confirmForm.totalAmount = row.totalAmount;
  confirmForm.remark = "";
  confirmVisible.value = true;
}

async function handleConfirmBill() {
  submitting.value = true;
  try {
    await PayableBillAPI.confirm(confirmForm.id, confirmForm.remark || undefined);
    ElMessage.success("对账单已确认");
    confirmVisible.value = false;
    if (detailVisible.value && detail.value) {
      await loadDetail(detail.value.bill.id);
    }
    await loadList();
  } catch {
    // 同上，弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

/** ---------- 详情 + 差异 ---------- */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<PayableBillDetail | null>(null);
const diffSubmitting = ref(false);
const diffForm = reactive<PayableBillDiffPayload>({
  payableId: "",
  amount: "",
  reason: "",
  remark: "",
});

async function loadDetail(id: string) {
  detailLoading.value = true;
  try {
    detail.value = await PayableBillAPI.detail(id);
  } catch {
    detail.value = null;
  } finally {
    detailLoading.value = false;
  }
}

function openDetail(row: CarrierPayableBillRecord) {
  detail.value = null;
  diffForm.payableId = "";
  diffForm.amount = "";
  diffForm.reason = undefined;
  diffForm.remark = "";
  detailVisible.value = true;
  void loadDetail(row.id);
}

async function handleAddDiff() {
  const bill = detail.value?.bill;
  if (!bill) return;
  if (!diffForm.amount.trim()) {
    ElMessage.warning("请填写差异金额");
    return;
  }
  if (!diffForm.reason) {
    ElMessage.warning("请选择差异原因");
    return;
  }
  diffSubmitting.value = true;
  try {
    await PayableBillAPI.addDiff(bill.id, {
      payableId: diffForm.payableId?.trim() || undefined,
      amount: diffForm.amount.trim(),
      reason: diffForm.reason,
      remark: diffForm.remark || undefined,
    });
    ElMessage.success("差异已追加并重算总额");
    diffForm.amount = "";
    diffForm.remark = "";
    await loadDetail(bill.id);
    await loadList();
  } catch {
    // 同上
  } finally {
    diffSubmitting.value = false;
  }
}

async function handleRemoveDiff(row: PayableBillDiffRecord) {
  try {
    await ElMessageBox.confirm(
      `删除该差异行（${money(row.amount)} 元）并将重算账单总额？`,
      "删除差异",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await PayableBillAPI.removeDiff(row.id);
    ElMessage.success("差异行已删除并重算总额");
    if (detail.value) {
      await loadDetail(detail.value.bill.id);
    }
    await loadList();
  } catch {
    // 同上
  }
}

/** ---------- 申请付款 ---------- */
const payApplying = ref(false);

async function handleApplyPayment() {
  const bill = detail.value?.bill;
  if (!bill) return;
  payApplying.value = true;
  try {
    const payment = await PayablePaymentAPI.apply(bill.id);
    ElMessage.success(`付款单 ${payment.paymentNo} 已申请，待财务批准`);
  } catch {
    // 失败提示由拦截器统一弹出（未确认/重复申请等场景后端已给明确文案）
  } finally {
    payApplying.value = false;
  }
}

/** 跳付款单页 */
function goPayment() {
  router.push({ path: "/payable-payment" });
}

loadList();
</script>

<style lang="scss" scoped>
.bill-hint {
  margin-bottom: var(--space-3);
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

.amount-diff {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-warning);
}

.drawer-header {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  font-weight: var(--font-weight-semibold);
}

.bill-cards {
  margin-bottom: var(--space-4);
}

.bill-card {
  padding: var(--space-3) var(--space-4);
  background: var(--content-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-md);
}

.bill-card__label {
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.bill-card__value {
  margin-top: var(--space-1);
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);
}

.bill-card__value--text {
  font-size: var(--font-sub);
  word-break: break-all;
}

.section-title {
  margin: var(--space-4) 0 var(--space-2);
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.section-table {
  width: 100%;
}

.diff-form {
  margin-top: var(--space-2);
}

.drawer-footer {
  display: flex;
  gap: var(--space-2);
  justify-content: flex-end;
  margin-top: var(--space-4);
}
</style>
