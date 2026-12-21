<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（左筛选右主操作，member / priceAgreement 基准范式） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="客户ID" prop="clientId">
              <el-input
                v-model="query.clientId"
                class="filter-field--client"
                placeholder="客户 ID（月结/企业客户）"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" class="filter-field--status" placeholder="全部" clearable>
                <el-option :value="CreditLimitStatus.NORMAL" label="正常" />
                <el-option :value="CreditLimitStatus.FROZEN" label="冻结" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'customer:credit-limit:save'" type="primary" :icon="Plus" @click="openForm()">
            新增额度
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无授信额度配置" />
          </template>
          <el-table-column prop="clientId" label="客户ID" min-width="122" show-overflow-tooltip align="center" />
          <el-table-column label="授信额度(元)" width="105" align="center">
            <template #default="scope">
              <span v-if="scope.row.creditAmount == null" class="muted-text">不限额</span>
              <span v-else class="amount-num">{{ money(scope.row.creditAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="已用额度(元)" width="105" align="center">
            <template #default="scope">
              <span class="amount-num">{{ money(scope.row.usedAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="剩余可用(元)" width="106" align="center">
            <template #default="scope">
              <span v-if="scope.row.creditAmount == null" class="muted-text">—</span>
              <span v-else class="amount-num" :class="{ 'amount-num--over': isOver(scope.row) }">
                {{ money(remaining(scope.row)) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="账期(天)" width="79" align="center">
            <template #default="scope">{{ scope.row.termDays ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="状态" width="79" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.status === CreditLimitStatus.NORMAL ? 'success' : 'info'" effect="plain">
                {{ scope.row.status === CreditLimitStatus.NORMAL ? "正常" : "冻结" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="106" show-overflow-tooltip align="center" />
          <el-table-column label="更新时间" width="149" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.updateTime ?? "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="149" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'customer:credit-limit:update'"
                link
                type="primary"
                @click="openForm(scope.row as CustomerCreditLimitRecord)"
              >
                编辑
              </el-button>
              <el-button
                v-if="scope.row.status === CreditLimitStatus.NORMAL"
                v-hasPerm="'customer:credit-limit:status'"
                link
                type="warning"
                @click="handleChangeStatus(scope.row as CustomerCreditLimitRecord, CreditLimitStatus.FROZEN)"
              >
                冻结
              </el-button>
              <el-button
                v-else
                v-hasPerm="'customer:credit-limit:status'"
                link
                type="success"
                @click="handleChangeStatus(scope.row as CustomerCreditLimitRecord, CreditLimitStatus.NORMAL)"
              >
                启用
              </el-button>
              <el-button
                v-hasPerm="'customer:credit-limit:delete'"
                link
                type="danger"
                @click="handleRemove(scope.row as CustomerCreditLimitRecord)"
              >
                删除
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

    <!-- 新增/编辑弹窗：客户与额度 → 当前占用预览 -->
    <el-dialog
      v-model="formVisible"
      :title="form.id ? '编辑授信额度' : '新增授信额度'"
      width="520px"
      append-to-body
    >
      <div class="gen-section-title">① 客户与额度</div>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px" @submit.prevent>
        <el-form-item label="客户ID" prop="clientId">
          <el-input
            v-model="form.clientId"
            placeholder="月结/企业客户 ID"
            :disabled="Boolean(form.id)"
            @blur="loadClientSummary"
          />
        </el-form-item>
        <el-form-item label="授信额度" prop="creditAmount">
          <el-input-number v-model="form.creditAmount" :min="0" :precision="2" :step="1000" class="w-full" />
          <div class="form-tip">0 表示不给予赊销额度；未配置的客户按 N2 默认 5 万 / 30 天执行。</div>
        </el-form-item>
        <el-form-item label="账期(天)" prop="termDays">
          <el-input-number v-model="form.termDays" :min="1" :precision="0" :step="15" class="w-full" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>

      <div class="gen-section-title">② 当前占用</div>
      <div class="gen-preview">
        <div v-if="summaryLoading" class="gen-preview__line">额度占用查询中…</div>
        <div v-else-if="summaryError" class="gen-preview__line gen-preview__line--error">
          额度占用查询失败，可先保存，稍后在列表查看。
        </div>
        <template v-else-if="summary">
          <div class="gen-preview__line">
            客户 <b>{{ summary.clientId }}</b>
            <template v-if="summary.configured">
              已用 <b class="amount-num">{{ money(summary.usedAmount) }}</b> 元 / 额度
              <b class="amount-num">{{ money(summary.creditAmount) }}</b> 元
            </template>
            <span v-else class="muted-text">尚未配置额度（按默认 5 万 / 30 天执行）</span>
          </div>
        </template>
        <div v-else class="gen-preview__line muted-text">输入客户ID后自动带出该客户当前已用额度。</div>
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="formVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { Plus } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import CustomerCreditLimitAPI, {
  CreditLimitStatus,
  type CustomerCreditLimitRecord,
  type CustomerCreditLimitSummary,
} from "@/api/customer-credit-limit";

defineOptions({ name: "CustomerCreditLimit" });

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; clientId?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<CustomerCreditLimitRecord[]>([]);
const total = ref(0);

function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CustomerCreditLimitAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      clientId: query.value.clientId?.trim() || undefined,
      status: query.value.status,
    });
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态，避免残留上页结果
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

function money(value: number | null | undefined): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/** 剩余可用 = 额度 - 已用；未配置额度时无意义 */
function remaining(row: CustomerCreditLimitRecord): number | null {
  if (row.creditAmount == null) return null;
  const used = row.usedAmount ?? 0;
  return Number(row.creditAmount) - Number(used);
}

/** 已用达到或超过额度（含等于，等于时本单即会超限） */
function isOver(row: CustomerCreditLimitRecord): boolean {
  const left = remaining(row);
  return left != null && left <= 0;
}

/** ---------- 新增/编辑弹窗 ---------- */
const formVisible = ref(false);
const saving = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<Partial<CustomerCreditLimitRecord>>({});

/** 当前客户的实时额度占用（编辑回显 / 新增预览） */
const summary = ref<CustomerCreditLimitSummary | null>(null);
const summaryLoading = ref(false);
const summaryError = ref(false);

const rules: FormRules = {
  clientId: [{ required: true, message: "客户ID不能为空", trigger: "blur" }],
  creditAmount: [{ required: true, message: "授信额度不能为空", trigger: "blur" }],
};

function openForm(row?: CustomerCreditLimitRecord) {
  // 先清空再赋值，避免上次编辑残留字段带入新增
  Object.keys(form).forEach((k) => delete (form as Record<string, unknown>)[k]);
  Object.assign(form, row ?? { creditAmount: 0, termDays: 30, remark: "" });
  summary.value = null;
  summaryError.value = false;
  formVisible.value = true;
  if (row?.clientId) {
    loadClientSummary();
  }
}

/** 拉取客户当前额度占用；失败不阻塞保存 */
async function loadClientSummary() {
  const clientId = (form.clientId ?? "").trim();
  if (!clientId) {
    summary.value = null;
    summaryError.value = false;
    return;
  }
  summaryLoading.value = true;
  summaryError.value = false;
  try {
    summary.value = await CustomerCreditLimitAPI.summary(clientId);
  } catch {
    summary.value = null;
    summaryError.value = true;
  } finally {
    summaryLoading.value = false;
  }
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    const payload = {
      id: form.id,
      clientId: (form.clientId ?? "").trim(),
      creditAmount: form.creditAmount,
      termDays: form.termDays ?? 30,
      remark: form.remark || "",
    };
    if (form.id) {
      await CustomerCreditLimitAPI.update(payload);
    } else {
      await CustomerCreditLimitAPI.save(payload);
    }
    ElMessage.success("保存成功");
    formVisible.value = false;
    loadList();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

async function handleChangeStatus(row: CustomerCreditLimitRecord, status: CreditLimitStatus) {
  const action = status === CreditLimitStatus.NORMAL ? "启用" : "冻结";
  try {
    await ElMessageBox.confirm(
      `确认${action}客户 ${row.clientId} 的授信额度？`,
      `${action}确认`,
      { type: "warning", confirmButtonText: `确认${action}`, cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await CustomerCreditLimitAPI.changeStatus(row.id, status);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success(`已${action}`);
  loadList();
}

async function handleRemove(row: CustomerCreditLimitRecord) {
  try {
    await ElMessageBox.confirm(
      `确认删除客户 ${row.clientId} 的授信额度配置？删除后该客户按默认 5 万 / 30 天执行。`,
      "删除确认",
      { type: "warning", confirmButtonText: "确认删除", cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await CustomerCreditLimitAPI.remove(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("已删除");
  loadList();
}

onMounted(loadList);
</script>

<style scoped lang="scss">
/* 筛选区输入框固定宽度（原模板内联 style 收口为类） */
.filter-field--client {
  width: 200px;
}

.filter-field--status {
  width: 120px;
}

.muted-text {
  color: var(--el-text-color-secondary);
}

.amount-num {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);

  &--over {
    color: var(--el-color-danger);
  }
}

/* ---------- 弹窗分区与预览 ---------- */
.gen-section-title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);

  &:first-child {
    margin-top: 0;
  }
}

.gen-preview {
  padding: var(--space-3) var(--space-4);
  background: var(--surface-page);
  border-radius: var(--radius-md);

  &__line {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-1) var(--space-2);
    align-items: baseline;
    font-size: var(--font-aux);
    color: var(--text-body);

    b {
      font-variant-numeric: tabular-nums;
    }

    &--error {
      color: var(--state-danger);
    }
  }
}

.form-tip {
  width: 100%;
  font-size: var(--font-tip);
  line-height: 1.4;
  color: var(--text-caption);
}
</style>
