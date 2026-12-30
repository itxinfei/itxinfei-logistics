<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（左筛选右主操作，member 基准范式） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="规则名" prop="name">
              <el-input
                v-model="query.name"
                placeholder="按规则名搜索"
                clearable
                class="field-w170"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="层级" prop="stationLevel">
              <el-select v-model="query.stationLevel" placeholder="全部层级" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in STATION_LEVEL_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="状态" prop="enabled">
              <el-select v-model="query.enabled" placeholder="全部状态" clearable class="field-w120">
                <el-option :value="1" label="启用" />
                <el-option :value="0" label="停用" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:subsidy:rule:save'" type="primary" :icon="Plus" @click="openCreate">
            新增规则
          </el-button>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="rule-tip"
        title="本期仅支持「按件」补贴：金额 = 单件金额 × 当月妥投件数。"
        description="同层级 + 同经营性质 + 生效期重叠的按件规则不允许并存（保存时由服务层校验）；网点可单独指定规则，优先级高于通用规则。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无补贴规则">
              <el-button v-hasPerm="'finance:subsidy:rule:save'" type="primary" @click="openCreate">新增规则</el-button>
            </el-empty>
          </template>
          <el-table-column prop="name" label="规则名" min-width="160" show-overflow-tooltip align="center" />
          <el-table-column label="单件金额(元/件)" width="120" align="center">
            <template #default="scope">
              <span class="amount-strong page-cell-nowrap">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="月门槛(件)" width="100" align="center">
            <template #default="scope">{{ scope.row.minCount ?? "不限" }}</template>
          </el-table-column>
          <el-table-column label="适用层级" width="95" align="center">
            <template #default="scope">{{ STATION_LEVEL_LABELS[scope.row.stationLevel ?? 0] ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="经营性质" width="115" align="center">
            <template #default="scope">{{ SUBSIDY_ORG_TYPE_LABELS[scope.row.orgType ?? 0] ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="生效期" width="175" align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.effectiveFrom || "-" }}</div>
              <div class="page-text-sub page-cell-nowrap">至 {{ scope.row.effectiveTo || "长期" }}</div>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.enabled === 1 ? 'success' : 'info'" size="small" effect="light">
                {{ scope.row.enabled === 1 ? "启用" : "停用" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="110" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button
                  v-hasPerm="'finance:subsidy:rule:save'"
                  link
                  type="primary"
                  size="small"
                  @click="openEdit(scope.row as SubsidyRuleRecord)"
                >
                  编辑
                </el-button>
                <el-button
                  v-hasPerm="'finance:subsidy:rule:remove'"
                  link
                  type="danger"
                  size="small"
                  @click="handleRemove(scope.row as SubsidyRuleRecord)"
                >
                  删除
                </el-button>
              </div>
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

    <!-- 新增/编辑弹窗：限定口径 → 金额与门槛 → 生效范围 -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑补贴规则' : '新增补贴规则'" width="620px" append-to-body @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="formRules" label-width="110px" @submit.prevent>
        <div class="form-section-title">① 规则与金额</div>
        <el-form-item label="规则名" prop="name">
          <el-input v-model="form.name" maxlength="60" show-word-limit placeholder="如：2026 年村级按件补贴" />
        </el-form-item>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="补贴类型" prop="subsidyType">
              <el-select v-model="form.subsidyType" class="w-full" disabled>
                <el-option v-for="v in SUBSIDY_TYPE_ENABLED_VALUES" :key="v" :value="v" :label="SUBSIDY_TYPE_LABELS[v]" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="单件金额" prop="amount">
              <el-input-number v-model="form.amount" :min="0" :precision="2" :step="0.5" class="w-full" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="月门槛(件)" prop="minCount">
          <el-input-number v-model="form.minCount" :min="0" :precision="0" :step="10" class="w-full" />
          <div class="form-hint">当月妥投件数低于该值不出结算单；留空表示不限。</div>
        </el-form-item>

        <div class="form-section-title">② 生效范围</div>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="适用层级" prop="stationLevel">
              <el-select v-model="form.stationLevel" class="w-full">
                <el-option
                  v-for="(label, value) in STATION_LEVEL_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="经营性质" prop="orgType">
              <el-select v-model="form.orgType" class="w-full">
                <el-option
                  v-for="(label, value) in SUBSIDY_ORG_TYPE_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="生效期" prop="effectiveRange">
          <el-date-picker
            v-model="form.effectiveRange"
            type="daterange"
            range-separator="至"
            start-placeholder="生效起"
            end-placeholder="生效止（可空=长期）"
            value-format="YYYY-MM-DD"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="启用" prop="enabled">
          <el-switch v-model="form.enabled" :active-value="1" :inactive-value="0" />
          <span class="form-hint form-hint--inline">停用后月结计算不再命中该规则</span>
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="选填" />
        </el-form-item>
      </el-form>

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
import SubsidyRuleAPI, {
  SUBSIDY_ORG_TYPE_LABELS,
  SUBSIDY_TYPE_ENABLED_VALUES,
  SUBSIDY_TYPE_LABELS,
  STATION_LEVEL_LABELS,
  type SubsidyRuleRecord,
} from "@/api/subsidy";

defineOptions({ name: "SubsidyRule" });

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; name?: string; stationLevel?: number; enabled?: number }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<SubsidyRuleRecord[]>([]);
const total = ref(0);

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await SubsidyRuleAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      name: query.value.name?.trim() || undefined,
      stationLevel: query.value.stationLevel,
      enabled: query.value.enabled,
    });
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

function money(value: number | null | undefined): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

/** ---------- 新增/编辑弹窗 ---------- */
const formVisible = ref(false);
const saving = ref(false);
const formRef = ref<FormInstance>();

const form = reactive<{
  id?: string;
  name: string;
  subsidyType: number;
  amount: number;
  minCount?: number;
  stationLevel: number;
  orgType: number;
  effectiveRange: [string, string] | undefined;
  enabled: number;
  remark: string;
}>({
  id: undefined,
  name: "",
  subsidyType: SUBSIDY_TYPE_ENABLED_VALUES[0],
  amount: 0,
  minCount: undefined,
  stationLevel: 0,
  orgType: 0,
  effectiveRange: undefined,
  enabled: 1,
  remark: "",
});

/** 生效期起必填、止可空（长期）；止不得早于起 */
const formRules: FormRules = {
  name: [{ required: true, message: "请填写规则名", trigger: "blur" }],
  amount: [{ required: true, message: "请填写单件金额", trigger: "change" }],
  effectiveRange: [
    {
      validator: (_rule, value: [string, string] | undefined, callback) => {
        if (!value?.[0]) {
          callback(new Error("请选择生效起"));
          return;
        }
        if (value[1] && value[1] < value[0]) {
          callback(new Error("生效止不得早于生效起"));
          return;
        }
        callback();
      },
      trigger: "change",
    },
  ],
};

function resetForm() {
  form.id = undefined;
  form.name = "";
  form.subsidyType = SUBSIDY_TYPE_ENABLED_VALUES[0];
  form.amount = 0;
  form.minCount = undefined;
  form.stationLevel = 0;
  form.orgType = 0;
  form.effectiveRange = undefined;
  form.enabled = 1;
  form.remark = "";
  formRef.value?.clearValidate();
}

function openCreate() {
  resetForm();
  formVisible.value = true;
}

async function openEdit(row: SubsidyRuleRecord) {
  resetForm();
  formVisible.value = true;
  form.id = row.id;
  form.name = row.name;
  form.subsidyType = row.subsidyType ?? SUBSIDY_TYPE_ENABLED_VALUES[0];
  form.amount = Number(row.amount ?? 0);
  form.minCount = row.minCount ?? undefined;
  form.stationLevel = row.stationLevel ?? 0;
  form.orgType = row.orgType ?? 0;
  form.effectiveRange = row.effectiveFrom
    ? [row.effectiveFrom, row.effectiveTo ?? ""]
    : undefined;
  form.enabled = row.enabled ?? 0;
  form.remark = row.remark ?? "";
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid || !form.effectiveRange?.[0]) return;
  saving.value = true;
  try {
    await SubsidyRuleAPI.save({
      id: form.id,
      name: form.name.trim(),
      subsidyType: form.subsidyType,
      amount: form.amount,
      minCount: form.minCount ?? null,
      stationLevel: form.stationLevel,
      orgType: form.orgType,
      effectiveFrom: form.effectiveRange[0],
      effectiveTo: form.effectiveRange[1] || null,
      enabled: form.enabled,
      remark: form.remark.trim() || undefined,
    });
    ElMessage.success(form.id ? "规则已更新" : "规则已创建");
    formVisible.value = false;
    loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出；互斥冲突等业务校验错误也走同一出口
  } finally {
    saving.value = false;
  }
}

async function handleRemove(row: SubsidyRuleRecord) {
  try {
    await ElMessageBox.confirm(
      `确认删除规则「${row.name}」？删除后历史结算单仍保留快照，但后续月结不再命中。`,
      "删除补贴规则",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  try {
    await SubsidyRuleAPI.remove(row.id);
    ElMessage.success("规则已删除");
    loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

onMounted(loadList);
</script>

<style scoped lang="scss">
.rule-tip {
  margin-bottom: var(--space-3);
}

/* ---------- 弹窗分区 ---------- */
.form-section-title {
  margin: var(--space-2) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);

  &:first-child {
    margin-top: 0;
  }
}

.form-hint {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);

  &--inline {
    margin-left: var(--space-2);
  }
}

/* ---------- 金额列 ---------- */
.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-primary);
}
</style>
