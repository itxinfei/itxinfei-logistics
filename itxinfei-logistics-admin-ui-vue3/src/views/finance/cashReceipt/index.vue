<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="订单ID" prop="orderId">
              <el-input
                v-model="query.orderId"
                placeholder="订单 id"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="司机ID" prop="driverId">
              <el-input
                v-model="query.driverId"
                placeholder="司机 sys_user.id"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in CASH_RECEIPT_STATUS_LABELS"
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
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="cash-hint"
        title="司机现场收现金后在司机端上报并上传凭证，财务在此核对。"
        description="确认后状态不可再改；凭证存疑可标记「有争议」并必须填写原因，线下与司机核实后另行处理。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无现金收款登记" />
          </template>
          <el-table-column prop="orderId" label="订单ID" min-width="150" show-overflow-tooltip align="center" />
          <el-table-column prop="driverId" label="司机ID" min-width="120" show-overflow-tooltip align="center" />
          <el-table-column label="收款金额(元)" width="120" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="凭证" width="90" align="center">
            <template #default="scope">
              <el-image
                v-if="scope.row.photoUrl"
                :src="resolveCashPhoto(scope.row.photoUrl)"
                :preview-src-list="[resolveCashPhoto(scope.row.photoUrl)]"
                preview-teleported
                fit="cover"
                class="thumb"
              />
              <span v-else class="page-text-sub">无</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ CASH_RECEIPT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="上报时间" min-width="160" show-overflow-tooltip align="center">
            <template #default="scope">
              <span v-if="scope.row.createTime">{{ scope.row.createTime }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="核对信息" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">
              <template v-if="scope.row.status === CashReceiptStatus.PENDING">
                <span class="page-text-sub">待财务核对</span>
              </template>
              <template v-else>
                <div>{{ scope.row.confirmTime || "-" }}</div>
                <div v-if="scope.row.remark" class="page-text-sub">备注：{{ scope.row.remark }}</div>
              </template>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center" fixed="right">
            <template #default="scope">
              <template v-if="scope.row.status === CashReceiptStatus.PENDING">
                <el-button
                  v-hasPerm="'finance:cash-receipt:confirm'"
                  link
                  type="success"
                  @click="handleConfirm(scope.row as CashReceiptRecord)"
                >
                  确认
                </el-button>
                <el-button
                  v-hasPerm="'finance:cash-receipt:dispute'"
                  link
                  type="danger"
                  @click="openDispute(scope.row as CashReceiptRecord)"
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

    <!-- 争议弹窗：原因必填 -->
    <el-dialog v-model="disputeVisible" title="标记有争议" width="460px">
      <el-form label-width="92px">
        <el-form-item label="订单ID">
          <span>{{ disputeForm.orderId }}</span>
        </el-form-item>
        <el-form-item label="收款金额">
          <span class="amount-strong">{{ money(disputeForm.amount) }} 元</span>
        </el-form-item>
        <el-form-item label="争议原因" required>
          <el-input
            v-model="disputeForm.remark"
            type="textarea"
            :rows="3"
            maxlength="255"
            show-word-limit
            placeholder="例如：凭证金额与订单不符、未实际收到现金（必填）"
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
import CashReceiptAPI, {
  CashReceiptStatus,
  CASH_RECEIPT_STATUS_LABELS,
  resolveCashPhoto,
  type CashReceiptQuery,
  type CashReceiptRecord,
} from "@/api/cash-receipt";

const loading = ref(false);
const loadError = ref(false);
const list = ref<CashReceiptRecord[]>([]);
const total = ref(0);
const submitting = ref(false);

const query = ref<CashReceiptQuery>({ page: 1, pageSize: 10 });

const disputeVisible = ref(false);
const disputeForm = reactive<{ id: string; orderId: string; amount: number | string; remark: string }>({
  id: "",
  orderId: "",
  amount: 0,
  remark: "",
});

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function statusTagType(status?: number): "info" | "success" | "danger" {
  if (status === CashReceiptStatus.CONFIRMED) return "success";
  if (status === CashReceiptStatus.DISPUTED) return "danger";
  return "info";
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CashReceiptAPI.page(query.value);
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

async function handleConfirm(row: CashReceiptRecord) {
  try {
    await ElMessageBox.confirm(
      `确认订单 ${row.orderId} 的现金收款 ${money(row.amount)} 元已到账？确认后不可再修改。`,
      "确认收款",
      { type: "success", confirmButtonText: "确认到账", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await CashReceiptAPI.confirm(row.id);
    ElMessage.success("已确认收款");
    await loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出
  }
}

function openDispute(row: CashReceiptRecord) {
  disputeForm.id = row.id;
  disputeForm.orderId = String(row.orderId);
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
    await CashReceiptAPI.dispute(disputeForm.id, remark);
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
</script>

<style lang="scss" scoped>
.cash-hint {
  margin-bottom: var(--space-3);
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}

.thumb {
  width: 44px;
  height: 44px;
  border-radius: var(--radius-sm, 4px);
  cursor: pointer;
}
</style>
