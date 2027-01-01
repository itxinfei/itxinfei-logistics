<template>
  <div class="page-container">
    <el-alert
      class="schedule-hint"
      type="info"
      :closable="false"
      show-icon
      title="按机构维护智能调度定时任务：配置 cron 表达式与调度参数（距离/成本/时效/中转），可立即执行、暂停或恢复。仅「网点」与「一级转运中心」可配置任务；执行记录见「执行日志」页签。"
    />

    <el-tabs v-model="activeTab" class="schedule-tabs">
      <!-- 页签一：任务配置 -->
      <el-tab-pane label="任务配置" name="job">
        <el-card class="page-search" shadow="never">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <span class="schedule-sub">机构任务树（展开下级可查看各网点/转运中心任务）</span>
            </div>
            <div class="page-toolbar__right">
              <el-button :icon="Refresh" :loading="jobLoading" @click="loadJobs">刷新</el-button>
            </div>
          </div>
        </el-card>

        <el-card class="page-content" shadow="never">
          <div class="page-table-wrapper">
            <AppTable
              v-loading="jobLoading"
              :data="jobTree"
              class="page-table"
              row-key="id"
              :tree-props="{ children: 'children' }"
              default-expand-all
              border
            >
              <template #empty>
                <el-empty v-if="jobError" description="任务列表加载失败">
                  <el-button type="primary" @click="loadJobs">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无机构数据" />
              </template>
              <el-table-column label="机构" min-width="220" show-overflow-tooltip>
                <template #default="scope">
                  <span>{{ (scope.row as ScheduleOrgJobRow).name || "-" }}</span>
                  <el-tag class="schedule-org-tag" size="small" effect="plain">
                    {{ orgTypeLabel((scope.row as ScheduleOrgJobRow).orgType) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="任务状态" width="100" align="center">
                <template #default="scope">
                  <el-tag
                    v-if="(scope.row as ScheduleOrgJobRow).jobId"
                    :type="(scope.row as ScheduleOrgJobRow).jobStatus === 1 ? 'success' : 'warning'"
                    effect="plain"
                  >
                    {{ (scope.row as ScheduleOrgJobRow).jobStatus === 1 ? "正常" : "暂停" }}
                  </el-tag>
                  <span v-else class="schedule-muted">未配置</span>
                </template>
              </el-table-column>
              <el-table-column label="cron 表达式" width="150" align="center">
                <template #default="scope">{{ (scope.row as ScheduleOrgJobRow).cronExpression || "-" }}</template>
              </el-table-column>
              <el-table-column label="调度参数" width="110" align="center">
                <template #default="scope">{{ paramsLabel((scope.row as ScheduleOrgJobRow).params) }}</template>
              </el-table-column>
              <el-table-column label="备注" min-width="180" show-overflow-tooltip>
                <template #default="scope">{{ (scope.row as ScheduleOrgJobRow).remark || "-" }}</template>
              </el-table-column>
              <el-table-column label="操作" width="300" align="center">
                <template #default="scope">
                  <template v-if="(scope.row as ScheduleOrgJobRow).jobId">
                    <el-button
                      v-hasPerm="'dispatch:schedule:save'"
                      link
                      type="primary"
                      @click="openEdit(scope.row as ScheduleOrgJobRow)"
                    >
                      编辑
                    </el-button>
                    <el-button
                      v-hasPerm="'dispatch:schedule:run'"
                      link
                      type="primary"
                      :loading="runningId === (scope.row as ScheduleOrgJobRow).jobId"
                      @click="handleRun(scope.row as ScheduleOrgJobRow)"
                    >
                      立即执行
                    </el-button>
                    <el-button
                      v-if="(scope.row as ScheduleOrgJobRow).jobStatus === 1"
                      v-hasPerm="'dispatch:schedule:pause'"
                      link
                      type="warning"
                      @click="handleToggle(scope.row as ScheduleOrgJobRow, false)"
                    >
                      暂停
                    </el-button>
                    <el-button
                      v-else
                      v-hasPerm="'dispatch:schedule:pause'"
                      link
                      type="success"
                      @click="handleToggle(scope.row as ScheduleOrgJobRow, true)"
                    >
                      恢复
                    </el-button>
                    <el-button
                      v-hasPerm="'dispatch:schedule:delete'"
                      link
                      type="danger"
                      @click="handleDelete(scope.row as ScheduleOrgJobRow)"
                    >
                      删除
                    </el-button>
                  </template>
                  <el-button
                    v-else-if="canConfig(scope.row as ScheduleOrgJobRow)"
                    v-hasPerm="'dispatch:schedule:save'"
                    link
                    type="primary"
                    @click="openCreate(scope.row as ScheduleOrgJobRow)"
                  >
                    配置任务
                  </el-button>
                  <span v-else class="schedule-muted">-</span>
                </template>
              </el-table-column>
            </AppTable>
          </div>
        </el-card>
      </el-tab-pane>

      <!-- 页签二：执行日志 -->
      <el-tab-pane label="执行日志" name="log">
        <el-card class="page-search" shadow="never">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form inline @submit.prevent>
                <el-form-item label="机构">
                  <el-tree-select
                    v-model="logQuery.orgId"
                    :data="orgOptions"
                    class="schedule-org-select"
                    placeholder="选择机构查看执行记录"
                    check-strictly
                    clearable
                    filterable
                    @change="handleLogOrgChange"
                  />
                </el-form-item>
              </el-form>
            </div>
            <div class="page-toolbar__right">
              <el-button :icon="Refresh" :loading="logLoading" @click="loadLogs">刷新</el-button>
            </div>
          </div>
        </el-card>

        <el-card class="page-content" shadow="never">
          <div class="page-table-wrapper">
            <AppTable
              v-loading="logLoading"
              :data="logs"
              class="page-table"
              border
              highlight-current-row
              @current-change="handleSelectLog"
            >
              <template #empty>
                <el-empty v-if="!logQuery.orgId" description="先选择机构" />
                <el-empty v-else-if="logError" description="执行记录加载失败">
                  <el-button type="primary" @click="loadLogs">重试</el-button>
                </el-empty>
                <el-empty v-else description="该机构还没有调度执行记录" />
              </template>
              <el-table-column label="执行时间" width="180" align="center">
                <template #default="scope">{{ formatTime((scope.row as DispatchLogRow).createTime) }}</template>
              </el-table-column>
              <el-table-column label="结果" width="90" align="center">
                <template #default="scope">
                  <el-tag :type="(scope.row as DispatchLogRow).status === 1 ? 'success' : 'danger'" effect="plain">
                    {{ (scope.row as DispatchLogRow).status === 1 ? "成功" : "失败" }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="耗时" width="110" align="center">
                <template #default="scope">
                  {{ (scope.row as DispatchLogRow).times != null ? `${(scope.row as DispatchLogRow).times} ms` : "-" }}
                </template>
              </el-table-column>
              <el-table-column label="失败原因" min-width="300" show-overflow-tooltip>
                <template #default="scope">{{ (scope.row as DispatchLogRow).error || "-" }}</template>
              </el-table-column>
            </AppTable>
          </div>
          <div class="page-pagination">
            <el-pagination
              v-model:current-page="logQuery.page"
              v-model:page-size="logQuery.pageSize"
              :page-sizes="[10, 20, 50]"
              :total="logTotal"
              background
              layout="total, sizes, prev, pager, next"
              @size-change="handleLogSizeChange"
              @current-change="loadLogs"
            />
          </div>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <!-- 任务配置弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="form.id ? '编辑定时任务' : '配置定时任务'"
      width="560px"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px" @submit.prevent>
        <el-form-item label="机构">
          <span>{{ formOrgName || "-" }}</span>
        </el-form-item>
        <el-form-item label="cron 表达式" prop="cronExpression">
          <el-input v-model="form.cronExpression" placeholder="如 0 30 6 * * ?（秒 分 时 日 月 周）" maxlength="100" />
          <div class="schedule-tip">6 段：秒 分 时 日 月 周，如每天 06:30 执行写「0 30 6 * * ?」</div>
        </el-form-item>
        <el-form-item label="调度参数" prop="params">
          <el-select
            v-model="form.params"
            class="schedule-full"
            placeholder="选择调度策略（也可直接输入）"
            filterable
            allow-create
            default-first-option
          >
            <el-option v-for="item in PARAM_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input
            v-model="form.remark"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="如：北京枢纽-出港订单自动分类调度"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 执行详情弹窗 -->
    <el-dialog v-model="detailVisible" title="执行详情" width="760px" append-to-body>
      <div v-if="detail" class="schedule-detail-head">
        <span>执行时间：{{ formatTime(detail.createTime) }}</span>
        <span>结果：{{ detail.status === 1 ? "成功" : "失败" }}</span>
        <span>耗时：{{ detail.times != null ? `${detail.times} ms` : "-" }}</span>
      </div>
      <el-alert
        v-if="detail && detail.error"
        class="schedule-detail-error"
        type="error"
        :closable="false"
        show-icon
        :title="detail.error"
      />
      <div class="page-table-wrapper">
        <AppTable :data="detailGroups" class="page-table" border>
          <template #empty>
            <el-empty description="这次执行没有产生订单分组（本机构当次可能无待调度订单）" />
          </template>
          <el-table-column label="起点 → 终点" min-width="180" align="center">
            <template #default="scope">
              {{ (scope.row as ClassifyGroupRow).startAgency || "-" }}
              <span class="schedule-arrow">→</span>
              {{ (scope.row as ClassifyGroupRow).endAgency || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="分类" width="100" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as ClassifyGroupRow).classify || "-" }}</template>
          </el-table-column>
          <el-table-column label="件数" width="80" align="center">
            <template #default="scope">{{ (scope.row as ClassifyGroupRow).total ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="运输线路" min-width="150" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).transportLineSet) }}</template>
          </el-table-column>
          <el-table-column label="车次" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).tripsSet) }}</template>
          </el-table-column>
          <el-table-column label="车辆" min-width="100" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).truckSet) }}</template>
          </el-table-column>
          <el-table-column label="司机" min-width="100" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).driverSet) }}</template>
          </el-table-column>
        </AppTable>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { Refresh } from "@element-plus/icons-vue";
import OrgAPI, { orgTreeToOptions, orgTypeLabel, type OrgNode } from "@/api/org";
import ScheduleAPI, { type ScheduleJobForm, type ScheduleOrgJobRow } from "@/api/schedule";
import DispatchOpsAPI, {
  type ClassifyGroupRow,
  type DispatchLogDetail,
  type DispatchLogRow,
} from "@/api/dispatch-ops";

defineOptions({ name: "DispatchSchedule" });

interface OrgOption {
  value: string;
  label: string;
  children?: OrgOption[];
}

const PARAM_OPTIONS = [
  { value: "distance", label: "距离优先（distance）" },
  { value: "cost", label: "成本优先（cost）" },
  { value: "estimatedTime", label: "时效优先（estimatedTime）" },
  { value: "transfer", label: "中转优先（transfer）" },
];

const CONFIGURABLE_ORG_TYPES = [2, 4]; // 2=一级转运中心 4=网点（与 dispatch 侧 ORG_TYPE 白名单一致）

const activeTab = ref("job");

// ---------- 任务配置 ----------
const jobLoading = ref(false);
const jobError = ref(false);
const jobTree = ref<ScheduleOrgJobRow[]>([]);

const dialogVisible = ref(false);
const submitting = ref(false);
const formRef = ref<FormInstance>();
const formOrgName = ref("");
const form = reactive<ScheduleJobForm>({ id: undefined, businessId: "", cronExpression: "", params: "", remark: "" });
const rules: FormRules = {
  cronExpression: [
    { required: true, message: "请填写 cron 表达式", trigger: "blur" },
    {
      validator: (_rule, value, callback) => {
        const text = String(value || "").trim();
        const parts = text.split(/\s+/).filter(Boolean);
        if (parts.length === 6 || parts.length === 7) callback();
        else callback(new Error("cron 表达式需为 6 段（秒 分 时 日 月 周）或 7 段"));
      },
      trigger: "blur",
    },
  ],
};

// ---------- 执行日志 ----------
const orgOptions = ref<OrgOption[]>([]);
const logQuery = reactive({ orgId: "", page: 1, pageSize: 10 });
const logLoading = ref(false);
const logError = ref(false);
const logs = ref<DispatchLogRow[]>([]);
const logTotal = ref(0);

const detailVisible = ref(false);
const detail = ref<DispatchLogDetail | null>(null);
const detailGroups = computed<ClassifyGroupRow[]>(() => detail.value?.orderClassifyLogDTOS ?? []);

const runningId = ref("");

function canConfig(row: ScheduleOrgJobRow): boolean {
  return CONFIGURABLE_ORG_TYPES.includes(Number(row.orgType));
}

function paramsLabel(value?: string): string {
  if (!value) return "-";
  const hit = PARAM_OPTIONS.find((item) => item.value === value);
  return hit ? hit.label : value;
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

function joinText(list?: string[]): string {
  if (!list || !list.length) return "-";
  return list.join(" / ");
}

async function loadJobs() {
  jobLoading.value = true;
  jobError.value = false;
  try {
    const list = await ScheduleAPI.page();
    jobTree.value = Array.isArray(list) ? list : [];
  } catch {
    jobError.value = true;
    jobTree.value = [];
  } finally {
    jobLoading.value = false;
  }
}

function openCreate(row: ScheduleOrgJobRow) {
  form.id = undefined;
  form.businessId = row.id;
  form.cronExpression = "0 30 6 * * ?";
  form.params = "distance";
  form.remark = "";
  formOrgName.value = row.name || "";
  dialogVisible.value = true;
  formRef.value?.clearValidate();
}

async function openEdit(row: ScheduleOrgJobRow) {
  if (!row.jobId) return;
  formOrgName.value = row.name || "";
  try {
    const info = await ScheduleAPI.info(row.jobId);
    form.id = info?.id || row.jobId;
    form.businessId = info?.businessId || row.id;
    form.cronExpression = info?.cronExpression || row.cronExpression || "";
    form.params = info?.params || row.params || "";
    form.remark = info?.remark || row.remark || "";
    dialogVisible.value = true;
    formRef.value?.clearValidate();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  }
}

async function submitForm() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  submitting.value = true;
  try {
    await ScheduleAPI.saveOrUpdate({ ...form });
    ElMessage.success(form.id ? "任务已更新" : "任务已创建");
    dialogVisible.value = false;
    await loadJobs();
  } catch {
    // 失败提示由 request 拦截器统一弹出，保留弹窗便于修改
  } finally {
    submitting.value = false;
  }
}

async function handleRun(row: ScheduleOrgJobRow) {
  if (!row.jobId) return;
  try {
    await ElMessageBox.confirm(
      `确认立即执行「${row.name || "该机构"}」的调度任务？执行结果会写入执行日志。`,
      "立即执行",
      { type: "warning", confirmButtonText: "执行", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  runningId.value = row.jobId;
  try {
    await ScheduleAPI.run(row.jobId);
    ElMessage.success("已触发执行，可在「执行日志」查看结果");
  } catch {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    runningId.value = "";
  }
}

async function handleToggle(row: ScheduleOrgJobRow, resume: boolean) {
  if (!row.jobId) return;
  try {
    if (resume) await ScheduleAPI.resume(row.jobId);
    else await ScheduleAPI.pause(row.jobId);
    ElMessage.success(resume ? "任务已恢复" : "任务已暂停");
    await loadJobs();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  }
}

async function handleDelete(row: ScheduleOrgJobRow) {
  if (!row.jobId) return;
  try {
    await ElMessageBox.confirm(`确认删除「${row.name || "该机构"}」的调度任务？删除后该机构不再参与自动调度。`, "删除任务", {
      type: "warning",
      confirmButtonText: "删除",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  try {
    await ScheduleAPI.remove([row.jobId]);
    ElMessage.success("任务已删除");
    await loadJobs();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  }
}

async function loadOrgs() {
  try {
    const tree = await OrgAPI.getTree();
    orgOptions.value = orgTreeToOptions((tree ?? []) as OrgNode[]) as OrgOption[];
  } catch {
    orgOptions.value = [];
  }
}

async function loadLogs() {
  if (!logQuery.orgId) {
    logs.value = [];
    logTotal.value = 0;
    return;
  }
  logLoading.value = true;
  logError.value = false;
  try {
    const res = await DispatchOpsAPI.page({
      page: logQuery.page,
      pageSize: logQuery.pageSize,
      orgId: logQuery.orgId,
    });
    logs.value = res?.items ?? [];
    logTotal.value = Number(res?.counts ?? 0);
  } catch {
    logError.value = true;
    logs.value = [];
    logTotal.value = 0;
  } finally {
    logLoading.value = false;
  }
}

function handleLogOrgChange() {
  logQuery.page = 1;
  detail.value = null;
  loadLogs();
}

function handleLogSizeChange() {
  logQuery.page = 1;
  loadLogs();
}

async function handleSelectLog(row: DispatchLogRow | null) {
  if (!row) return;
  detail.value = null;
  try {
    detail.value = await DispatchOpsAPI.logDetail(row.id);
    detailVisible.value = true;
  } catch {
    detail.value = null;
  }
}

onMounted(async () => {
  await Promise.all([loadJobs(), loadOrgs()]);
});
</script>

<style scoped>
.schedule-hint {
  flex-shrink: 0;
}

.schedule-tabs {
  flex: 1;
  min-height: 0;
}

.schedule-org-select {
  width: 280px;
}

.schedule-org-tag {
  margin-left: var(--space-2);
}

.schedule-sub {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.schedule-muted {
  color: var(--el-text-color-placeholder);
}

.schedule-tip {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.schedule-full {
  width: 100%;
}

.schedule-detail-head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  margin-bottom: var(--space-3);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.schedule-detail-error {
  margin-bottom: var(--space-3);
}

.schedule-arrow {
  margin: 0 var(--space-1);
  color: var(--el-text-color-placeholder);
}
</style>
