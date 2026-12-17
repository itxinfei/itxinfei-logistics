<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-alert
        class="rule-hint"
        type="info"
        :closable="false"
        show-icon
        title="计费规则由 Drools 脚本驱动，保存后立即热重载，无需重启服务；脚本编译失败会自动回滚为上一版，当前计费不受影响。"
      />

      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="关键词">
              <el-input
                v-model="query.keyword"
                placeholder="规则标识 / 版本"
                clearable
                class="field-w200"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:charge-rule:reload'" :loading="reloading" @click="handleReload">
            重新加载规则
          </el-button>
          <el-button v-hasPerm="'finance:charge-rule:save'" type="primary" :icon="Plus" @click="openForm()">
            新增规则
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无计费规则" />
          </template>
          <el-table-column prop="ruleKey" label="规则标识" width="120" align="center"/>
          <el-table-column prop="version" label="版本" width="100" align="center"/>
          <!-- 列宽预算：1280 档内容区 1014px，其余固定列合计 700px，摘要列上限约 300px，超预算会把操作列挤出 -->
          <el-table-column label="脚本摘要" min-width="240" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as ChargeRuleSummary).contentPreview || "-" }}</template>
          </el-table-column>
          <el-table-column label="脚本长度" width="110" align="center">
            <template #default="scope">{{ (scope.row as ChargeRuleSummary).contentLength }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag
                :type="scope.row.status === ChargeRuleStatus.ENABLED ? 'success' : 'info'"
                effect="plain"
              >
                {{ scope.row.status === ChargeRuleStatus.ENABLED ? "启用" : "停用" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="更新时间" width="170" align="center">
            <template #default="scope">{{ formatTime((scope.row as ChargeRuleSummary).updateTime) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'finance:charge-rule:detail'"
                link
                type="primary"
                @click="openForm(scope.row as ChargeRuleSummary)"
              >
                编辑
              </el-button>
              <el-button
                v-hasPerm="'finance:charge-rule:delete'"
                link
                type="danger"
                @click="handleDelete(scope.row as ChargeRuleSummary)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <el-dialog
      v-model="formVisible"
      :title="form.id ? '编辑计费规则' : '新增计费规则'"
      width="900px"
      top="6vh"
      append-to-body
      :close-on-click-modal="false"
    >
      <!-- 编辑态先拉详情，加载期给出 loading，避免用户对着空表单误填 -->
      <el-form ref="formRef" v-loading="formLoading" :model="form" :rules="rules" label-width="90px" @submit.prevent>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="规则标识" prop="ruleKey">
              <el-input v-model="form.ruleKey" maxlength="100" placeholder="如 tms" :disabled="!!form.id" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="版本" prop="version">
              <el-input v-model="form.version" maxlength="20" placeholder="如 1.0.0" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="状态">
              <el-radio-group v-model="form.status">
                <el-radio :value="ChargeRuleStatus.ENABLED">启用</el-radio>
                <el-radio :value="ChargeRuleStatus.DISABLED">停用</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="规则脚本" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            class="rule-editor"
            :autosize="{ minRows: 18, maxRows: 26 }"
            placeholder="Drools DRL 脚本，package rules; ..."
            spellcheck="false"
          />
          <div class="form-tip">保存即热重载；脚本编译失败会自动回滚为上一版，页面会明确提示本次是否生效。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">保存并生效</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { Plus } from "@element-plus/icons-vue";
import ChargeRuleAPI, {
  ChargeRuleStatus,
  type ChargeRuleDetail,
  type ChargeRuleSummary,
} from "@/api/charge-rule";

defineOptions({ name: "ChargeRule" });

const loading = ref(false);
const loadError = ref(false);
const list = ref<ChargeRuleSummary[]>([]);
const total = ref(0);
const query = reactive({ page: 1, pageSize: 10, keyword: "" });

const reloading = ref(false);
const saving = ref(false);
const formLoading = ref(false);
const formVisible = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<ChargeRuleDetail>({ ruleKey: "tms", version: "1.0.0", status: ChargeRuleStatus.ENABLED, content: "" });

const rules: FormRules = {
  ruleKey: [{ required: true, message: "请输入规则标识", trigger: "blur" }],
  version: [{ required: true, message: "请输入版本号", trigger: "blur" }],
  content: [{ required: true, message: "请输入 DRL 规则脚本", trigger: "blur" }],
};

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await ChargeRuleAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      keyword: query.keyword || undefined,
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
  query.page = 1;
  loadList();
}

function handleReset() {
  query.page = 1;
  query.pageSize = 10;
  query.keyword = "";
  loadList();
}

async function openForm(row?: ChargeRuleSummary) {
  Object.assign(form, {
    id: undefined,
    ruleKey: "tms",
    version: "1.0.0",
    status: ChargeRuleStatus.ENABLED,
    content: "",
  });
  formVisible.value = true;
  formRef.value?.clearValidate();
  if (!row) return;
  formLoading.value = true;
  try {
    const detail = await ChargeRuleAPI.detail(row.id);
    Object.assign(form, detail, { id: row.id, status: detail?.status ?? ChargeRuleStatus.ENABLED });
  } catch {
    // 失败提示由请求拦截器统一弹出，此处仅关闭弹窗，避免展示残缺表单
    formVisible.value = false;
  } finally {
    formLoading.value = false;
  }
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    const res = await ChargeRuleAPI.save({ ...form });
    if (res?.reloaded) {
      ElMessage.success(res.message || "已保存并生效");
      formVisible.value = false;
      loadList();
    } else {
      // 编译失败不回滚弹窗，保留用户输入便于就地修正
      ElMessage.warning(res?.message || "规则脚本编译失败，已回滚为上一版，请修正后重新保存");
    }
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    saving.value = false;
  }
}

async function handleDelete(row: ChargeRuleSummary) {
  try {
    await ElMessageBox.confirm(
      `确认删除规则「${row.ruleKey} ${row.version}」？删除后会立即热重载，计费按剩余规则执行。`,
      "删除确认",
      { type: "warning" },
    );
  } catch {
    // 用户取消
    return;
  }
  try {
    await ChargeRuleAPI.remove(row.id);
    ElMessage.success("已删除并热重载");
    loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

async function handleReload() {
  reloading.value = true;
  try {
    await ChargeRuleAPI.reload();
    ElMessage.success("规则已重新加载");
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    reloading.value = false;
  }
}

onMounted(loadList);
</script>

<style scoped lang="scss">
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */
.field-w200 {
  width: 200px;
}

.rule-hint {
  margin-bottom: var(--space-4);
}

.rule-editor :deep(textarea) {
  font-family: var(--font-mono, "JetBrains Mono", Consolas, monospace);
  font-size: var(--font-aux);
  line-height: 1.6;
  tab-size: 2;
}

.form-tip {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  line-height: 1.5;
  color: var(--text-placeholder);
}
</style>