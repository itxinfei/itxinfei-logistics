<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="关键字" prop="keyword">
              <el-input
                v-model="query.keyword"
                placeholder="回单号 / 付款方"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in OFFLINE_PAYMENT_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="结算单" prop="settlementOrderId">
              <el-select
                v-model="query.settlementOrderId"
                placeholder="全部"
                clearable
                filterable
                class="field-w180"
              >
                <el-option
                  v-for="opt in settlementOptions"
                  :key="opt.id"
                  :value="opt.id"
                  :label="settlementLabel(opt)"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
              <el-button
                v-hasPerm="'finance:offline-payment:submit'"
                type="success"
                @click="openSubmit"
              >
                录款
              </el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="offline-hint"
        title="对公转账到账登记与结算单核销"
        description="回单号同租户唯一，重复录款幂等返回；核销后同事务累加结算单已结算金额，争议不计入核销。复核规则、单笔上限与必填项由参数配置控制。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无对公到账记录" />
          </template>
          <el-table-column prop="receiptNo" label="对公回单号" min-width="160" show-overflow-tooltip />
          <el-table-column prop="payerName" label="付款方" min-width="150" show-overflow-tooltip />
          <el-table-column label="到账金额(元)" width="130" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="关联结算单" min-width="150" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.settlementOrderId">{{ settlementLabelById(scope.row.settlementOrderId) }}</span>
              <span v-else class="page-text-sub">未关联</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ OFFLINE_PAYMENT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="录款时间" min-width="160" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.createTime">{{ scope.row.createTime }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="核销信息" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">
              <template v-if="scope.row.status === OfflinePaymentStatus.PENDING">
                <span class="page-text-sub">待财务核销</span>
              </template>
              <template v-else>
                <div>{{ scope.row.confirmTime || "-" }}</div>
                <div v-if="scope.row.remark" class="page-text-sub">备注：{{ scope.row.remark }}</div>
              </template>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="180" align="center">
            <template #default="scope">
              <template v-if="scope.row.status === OfflinePaymentStatus.PENDING">
                <el-button
                  v-if="!scope.row.settlementOrderId"
                  v-hasPerm="'finance:offline-payment:bind'"
                  link
                  type="primary"
                  @click="openBind(scope.row as OfflinePaymentRecord)"
                >
                  关联
                </el-button>
                <el-button
                  v-hasPerm="'finance:offline-payment:confirm'"
                  link
                  type="success"
                  @click="handleConfirm(scope.row as OfflinePaymentRecord)"
                >
                  核销
                </el-button>
                <el-button
                  v-hasPerm="'finance:offline-payment:dispute'"
                  link
                  type="danger"
                  @click="openDispute(scope.row as OfflinePaymentRecord)"
                >
                  争议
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

    <!-- 录款弹窗 -->
    <el-dialog v-model="submitVisible" title="对公到账录款" width="480px">
      <el-form :model="submitForm" label-width="100px">
        <el-form-item label="回单号" required>
          <el-input v-model="submitForm.receiptNo" maxlength="80" placeholder="银行对公回单号" />
        </el-form-item>
        <el-form-item label="付款方" required>
          <el-input v-model="submitForm.payerName" maxlength="150" placeholder="付款单位名称" />
        </el-form-item>
        <el-form-item label="到账金额" required>
          <el-input-number
            v-model="submitForm.amount"
            :min="0.01"
            :precision="2"
            :step="100"
            controls-position="right"
            class="amount-input"
          />
          <span class="unit">元</span>
        </el-form-item>
        <el-form-item label="关联结算单">
          <el-select
            v-model="submitForm.settlementOrderId"
            placeholder="请选择未结算应收单"
            clearable
            filterable
            class="dialog-select"
          >
            <el-option
              v-for="opt in settlementOptions"
              :key="opt.id"
              :value="opt.id"
              :label="settlementLabel(opt)"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="submitForm.remark" type="textarea" :rows="2" maxlength="255" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="submitVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleSubmit">提交录款</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 关联结算单弹窗 -->
    <el-dialog v-model="bindVisible" title="关联结算单" width="460px">
      <el-form label-width="100px">
        <el-form-item label="回单号">
          <span>{{ bindForm.receiptNo }}</span>
        </el-form-item>
        <el-form-item label="结算单" required>
          <el-select
            v-model="bindForm.settlementOrderId"
            placeholder="请选择未结算应收单"
            filterable
            class="dialog-select"
          >
            <el-option
              v-for="opt in settlementOptions"
              :key="opt.id"
              :value="opt.id"
              :label="settlementLabel(opt)"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="bindVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handleBind">保存关联</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 争议弹窗：原因必填 -->
    <el-dialog v-model="disputeVisible" title="标记有争议" width="460px">
      <el-form label-width="100px">
        <el-form-item label="回单号">
          <span>{{ disputeForm.receiptNo }}</span>
        </el-form-item>
        <el-form-item label="到账金额">
          <span class="amount-strong">{{ money(disputeForm.amount) }} 元</span>
        </el-form-item>
        <el-form-item label="争议原因" required>
          <el-input
            v-model="disputeForm.remark"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="例如：银行回单金额与结算单不符、付款方不一致（必填）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="disputeVisible = false">取消</el-button>
          <el-button type="danger" :loading="submitting" @click="handleDispute">提交争议</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import OfflinePaymentAPI, {
  OfflinePaymentStatus,
  OFFLINE_PAYMENT_STATUS_LABELS,
  type OfflinePaymentQuery,
  type OfflinePaymentRecord,
  type SettlementOption,
} from "@/api/offline-payment";

const loading = ref(false);
const loadError = ref(false);
const list = ref<OfflinePaymentRecord[]>([]);
const total = ref(0);
const submitting = ref(false);
const settlementOptions = ref<SettlementOption[]>([]);

const query = ref<OfflinePaymentQuery>({ page: 1, pageSize: 10 });

const submitVisible = ref(false);
const submitForm = reactive<{
  receiptNo: string;
  payerName: string;
  amount: number;
  settlementOrderId?: string;
  remark: string;
}>({ receiptNo: "", payerName: "", amount: 0, settlementOrderId: undefined, remark: "" });

const bindVisible = ref(false);
const bindForm = reactive<{ id: string; receiptNo: string; settlementOrderId?: string }>({
  id: "",
  receiptNo: "",
  settlementOrderId: undefined,
});

const disputeVisible = ref(false);
const disputeForm = reactive<{ id: string; receiptNo: string; amount: number | string; remark: string }>({
  id: "",
  receiptNo: "",
  amount: 0,
  remark: "",
});

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function statusTagType(status?: number): "info" | "success" | "danger" {
  if (status === OfflinePaymentStatus.CONFIRMED) return "success";
  if (status === OfflinePaymentStatus.DISPUTED) return "danger";
  return "info";
}

function settlementLabel(opt: SettlementOption): string {
  const no = opt.orderNo || opt.id;
  return `${no}（应收 ${money(opt.receivableAmount)} / 已结 ${money(opt.settledAmount)}）`;
}

function settlementLabelById(id: string): string {
  const hit = settlementOptions.value.find((o) => String(o.id) === String(id));
  return hit ? settlementLabel(hit) : String(id);
}

async function loadSettlementOptions() {
  try {
    settlementOptions.value = (await OfflinePaymentAPI.settlementOptions()) || [];
  } catch {
    settlementOptions.value = [];
  }
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await OfflinePaymentAPI.page(query.value);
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

function openSubmit() {
  submitForm.receiptNo = "";
  submitForm.payerName = "";
  submitForm.amount = 0;
  submitForm.settlementOrderId = undefined;
  submitForm.remark = "";
  loadSettlementOptions();
  submitVisible.value = true;
}

async function handleSubmit() {
  if (!submitForm.receiptNo.trim() || !submitForm.payerName.trim() || !(submitForm.amount > 0)) {
    ElMessage.warning("请填写回单号、付款方与到账金额");
    return;
  }
  submitting.value = true;
  try {
    await OfflinePaymentAPI.submit({
      receiptNo: submitForm.receiptNo.trim(),
      payerName: submitForm.payerName.trim(),
      amount: submitForm.amount,
      settlementOrderId: submitForm.settlementOrderId || undefined,
      remark: submitForm.remark.trim() || undefined,
    });
    ElMessage.success("录款成功");
    submitVisible.value = false;
    await loadList();
  } catch {
    // 弹窗保持打开便于重试，失败提示由请求拦截器统一弹出
  } finally {
    submitting.value = false;
  }
}

function openBind(row: OfflinePaymentRecord) {
  bindForm.id = row.id;
  bindForm.receiptNo = row.receiptNo;
  bindForm.settlementOrderId = undefined;
  loadSettlementOptions();
  bindVisible.value = true;
}

async function handleBind() {
  if (!bindForm.settlementOrderId) {
    ElMessage.warning("请选择关联结算单");
    return;
  }
  submitting.value = true;
  try {
    await OfflinePaymentAPI.bind(bindForm.id, bindForm.settlementOrderId);
    ElMessage.success("已关联结算单");
    bindVisible.value = false;
    await loadList();
  } catch {
    // 弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

async function handleConfirm(row: OfflinePaymentRecord) {
  if (!row.settlementOrderId) {
    ElMessage.warning("请先关联结算单再核销");
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确认对公回单 ${row.receiptNo} 到账 ${money(row.amount)} 元并核销关联结算单？核销后不可再修改。`,
      "确认核销",
      { type: "success", confirmButtonText: "确认核销", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await OfflinePaymentAPI.confirm(row.id);
    ElMessage.success("已核销并更新结算单");
    await loadList();
    await loadSettlementOptions();
  } catch {
    // 失败提示由请求拦截器统一弹出
  }
}

function openDispute(row: OfflinePaymentRecord) {
  disputeForm.id = row.id;
  disputeForm.receiptNo = row.receiptNo;
  disputeForm.amount = row.amount;
  disputeForm.remark = "";
  disputeVisible.value = true;
}

async function handleDispute() {
  const remark = disputeForm.remark.trim();
  if (!remark) {
    ElMessage.warning("请填写争议原因");
    return;
  }
  submitting.value = true;
  try {
    await OfflinePaymentAPI.dispute(disputeForm.id, remark);
    ElMessage.success("已标记争议");
    disputeVisible.value = false;
    await loadList();
  } catch {
    // 弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

loadList();
loadSettlementOptions();
</script>

<style lang="scss" scoped>
.offline-hint {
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

.unit {
  margin-left: var(--space-2);
  color: var(--el-text-color-secondary);
}

.dialog-select {
  width: 100%;
}
</style>
