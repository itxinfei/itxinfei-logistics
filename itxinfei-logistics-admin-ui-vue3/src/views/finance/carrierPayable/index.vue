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
        <el-table v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无承运商应付（外协任务交付后自动生成）" />
          </template>
          <el-table-column prop="payableNo" label="应付单号" min-width="170" show-overflow-tooltip />
          <el-table-column prop="tranOrderId" label="运输任务" min-width="170" show-overflow-tooltip />
          <el-table-column prop="carrierId" label="承运商ID" min-width="150" show-overflow-tooltip />
          <el-table-column label="金额(元)" width="120" align="right">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="口径" width="110" align="center">
            <template #default="scope">
              <el-tag size="small" effect="plain" :type="scope.row.priceSource === 'RATE_CARD' ? 'success' : 'info'">
                {{ scope.row.priceSource === "RATE_CARD" ? "费率卡" : "固定价" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ PAYABLE_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="确认" min-width="150" show-overflow-tooltip>
            <template #default="scope">
              <span v-if="scope.row.confirmTime">{{ scope.row.confirmTime }}</span>
              <span v-else class="page-text-sub">-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="140" align="center">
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
        </el-table>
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
import { ElMessage, ElMessageBox } from "element-plus";
import PayableAPI, {
  PayableStatus,
  PAYABLE_STATUS_LABELS,
  type CarrierPayableRecord,
  type PayablePageQuery,
} from "@/api/payable";

const loading = ref(false);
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
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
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
</script>

<style lang="scss" scoped>
.payable-hint {
  margin-bottom: var(--space-3);
}

// 金额强调：等宽数字，避免列内数字抖动（与 freightBill/driverSettlement 同款口径）
.amount-strong {
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}
</style>
