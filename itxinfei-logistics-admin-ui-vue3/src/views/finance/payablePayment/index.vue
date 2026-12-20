<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="付款单号" prop="paymentNo">
              <el-input
                v-model="query.paymentNo"
                placeholder="付款单号（PP 开头）"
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
                  v-for="(label, value) in PAYABLE_PAYMENT_STATUS_LABELS"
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
          <el-button v-hasPerm="'finance:payable-bill:page'" link type="primary" @click="goBill">
            ← 对账单
          </el-button>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="payment-hint"
        title="审批通过≠打款"
        description="「已批准」只是允许付款；系统不接支付通道，实际打款在线下对公完成，财务凭银行回单号在系统登记后才算「已支付」。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无付款单（在对账单详情里申请付款）" />
          </template>
          <el-table-column prop="paymentNo" label="付款单号" min-width="170" show-overflow-tooltip align="center"/>
          <el-table-column prop="billId" label="对账单id" min-width="170" show-overflow-tooltip align="center"/>
          <el-table-column prop="carrierId" label="承运商ID" min-width="140" show-overflow-tooltip align="center"/>
          <el-table-column label="付款金额(元)" width="130" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ PAYABLE_PAYMENT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="申请时间" min-width="160" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.applyTime">{{ scope.row.applyTime }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="打款登记" min-width="200" show-overflow-tooltip align="center">
            <template #default="scope">
              <template v-if="scope.row.status === PayablePaymentStatus.PAID">
                <div>{{ scope.row.payTime }}</div>
                <div class="page-text-sub">回单号：{{ scope.row.payVoucher }}</div>
              </template>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="160" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.status === PayablePaymentStatus.APPLYING"
                v-hasPerm="'finance:payable-payment:approve'"
                link
                type="success"
                @click="handleApprove(scope.row as PayablePaymentRecord)"
              >
                批准
              </el-button>
              <el-button
                v-if="scope.row.status === PayablePaymentStatus.APPROVED"
                v-hasPerm="'finance:payable-payment:pay'"
                link
                type="primary"
                @click="openPay(scope.row as PayablePaymentRecord)"
              >
                打款登记
              </el-button>
              <el-button
                v-if="scope.row.status === PayablePaymentStatus.APPLYING || scope.row.status === PayablePaymentStatus.APPROVED"
                v-hasPerm="'finance:payable-payment:cancel'"
                link
                type="danger"
                @click="handleCancel(scope.row as PayablePaymentRecord)"
              >
                作废
              </el-button>
              <span v-if="scope.row.status === PayablePaymentStatus.PAID" class="page-text-sub">已支付</span>
              <span v-else-if="scope.row.status === PayablePaymentStatus.CANCELLED" class="page-text-sub">已作废</span>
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

    <!-- 线下打款登记弹窗：必须填银行回单号，否则不算支付凭据 -->
    <el-dialog v-model="payVisible" title="线下打款登记" width="440px">
      <el-form :model="payForm" label-width="90px">
        <el-form-item label="付款单号">
          <span>{{ payForm.paymentNo }}</span>
        </el-form-item>
        <el-form-item label="付款金额">
          <span class="amount-strong">{{ money(payForm.amount) }} 元</span>
        </el-form-item>
        <el-form-item label="银行回单号" required>
          <el-input
            v-model="payForm.payVoucher"
            placeholder="线下对公转账的银行回单号"
            clearable
            maxlength="64"
            show-word-limit
          />
        </el-form-item>
      </el-form>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="请确认线下已完成对公转账再登记，登记后不可撤销。"
      />
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="payVisible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="handlePay">确认已打款</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import PayablePaymentAPI, {
  PayablePaymentStatus,
  PAYABLE_PAYMENT_STATUS_LABELS,
  type PayablePaymentPageQuery,
  type PayablePaymentRecord,
} from "@/api/payable/payment";

const router = useRouter();

const loading = ref(false);
const loadError = ref(false);
const list = ref<PayablePaymentRecord[]>([]);
const total = ref(0);
const submitting = ref(false);

const query = ref<PayablePaymentPageQuery>({ page: 1, pageSize: 10 });

const payVisible = ref(false);
const payForm = reactive<{ id: string; paymentNo: string; amount: number; payVoucher: string }>({
  id: "",
  paymentNo: "",
  amount: 0,
  payVoucher: "",
});

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function statusTagType(status?: number): "info" | "warning" | "success" | "danger" {
  if (status === PayablePaymentStatus.PAID) {
    return "success";
  }
  if (status === PayablePaymentStatus.APPROVED) {
    return "warning";
  }
  if (status === PayablePaymentStatus.CANCELLED) {
    return "danger";
  }
  return "info";
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await PayablePaymentAPI.page(query.value);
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

async function handleApprove(row: PayablePaymentRecord) {
  try {
    await ElMessageBox.confirm(`批准付款单 ${row.paymentNo}（${money(row.amount)} 元）？`, "批准确认", {
      type: "warning",
      confirmButtonText: "批准",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  try {
    await PayablePaymentAPI.approve(row.id);
    ElMessage.success("已批准，等待线下打款登记");
    await loadList();
  } catch {
    // 失败提示由拦截器统一弹出
  }
}

function openPay(row: PayablePaymentRecord) {
  payForm.id = row.id;
  payForm.paymentNo = row.paymentNo;
  payForm.amount = row.amount;
  payForm.payVoucher = "";
  payVisible.value = true;
}

async function handlePay() {
  const voucher = payForm.payVoucher.trim();
  if (!voucher) {
    ElMessage.warning("请填写银行回单号");
    return;
  }
  submitting.value = true;
  try {
    await PayablePaymentAPI.pay(payForm.id, voucher);
    ElMessage.success("已登记线下打款，付款单完成");
    payVisible.value = false;
    await loadList();
  } catch {
    // 同上，弹窗保持打开便于重试
  } finally {
    submitting.value = false;
  }
}

async function handleCancel(row: PayablePaymentRecord) {
  try {
    await ElMessageBox.confirm(
      `作废付款单 ${row.paymentNo}？作废后该对账单可重新申请付款。`,
      "作废确认",
      { type: "warning", confirmButtonText: "作废", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await PayablePaymentAPI.cancel(row.id);
    ElMessage.success("付款单已作废");
    await loadList();
  } catch {
    // 同上
  }
}

function goBill() {
  router.push({ path: "/carrier-payable-bill" });
}

loadList();
</script>

<style lang="scss" scoped>
.payment-hint {
  margin-bottom: var(--space-3);
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

.field-w180 {
  width: 180px;
}
</style>
