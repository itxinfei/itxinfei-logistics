<template>
  <div class="page-container">
    <el-alert
      class="ops-hint"
      type="info"
      :closable="false"
      show-icon
      title="这里看「每个机构每次智能调度到底做了什么」：分成哪些货组、走了哪条线路、派了哪个车次车辆司机、哪些订单被排除。要推翻重跑点右上角「人工干预重跑」，必须先选理由，理由与操作人会进合规留痕台账。"
    />

    <el-card class="page-search" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form inline @submit.prevent>
            <el-form-item label="机构">
              <el-tree-select
                v-model="query.orgId"
                :data="orgOptions"
                class="ops-org-select"
                placeholder="选择机构（调度以机构为任务粒度）"
                check-strictly
                clearable
                filterable
                @change="handleOrgChange"
              />
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button :icon="Refresh" :loading="logLoading" @click="refreshAll">刷新</el-button>
          <el-button
            v-hasPerm="'dispatch:ops:rerun'"
            type="primary"
            :icon="VideoPlay"
            :disabled="!query.orgId"
            @click="openIntervene"
          >
            人工干预重跑
          </el-button>
        </div>
      </div>
    </el-card>

    <!-- 阶段 0：执行记录。先看「跑没跑成功、多久、为什么失败」，点一行再看阶段结果 -->
    <el-card class="page-content" shadow="never">
      <template #header>
        <span class="ops-title">执行记录</span>
        <span class="ops-sub">点一行查看这一次的阶段结果</span>
      </template>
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
            <el-empty v-if="!query.orgId" description="先选择机构" />
            <el-empty v-else-if="logError" description="加载失败">
              <el-button type="primary" @click="loadLogs">重试</el-button>
            </el-empty>
            <el-empty v-else description="该机构还没有调度执行记录（未到调度时间或未配置任务）" />
          </template>
          <el-table-column label="执行时间" width="170" align="center">
            <template #default="scope">{{ formatTime((scope.row as DispatchLogRow).createTime) }}</template>
          </el-table-column>
          <el-table-column label="结果" width="90" align="center">
            <template #default="scope">
              <el-tag :type="(scope.row as DispatchLogRow).status === 1 ? 'success' : 'danger'" effect="plain">
                {{ (scope.row as DispatchLogRow).status === 1 ? "成功" : "失败" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="100" align="center">
            <template #default="scope">
              {{ (scope.row as DispatchLogRow).times != null ? `${(scope.row as DispatchLogRow).times} ms` : "-" }}
            </template>
          </el-table-column>
          <el-table-column label="失败原因" min-width="320" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as DispatchLogRow).error || "-" }}</template>
          </el-table-column>
        </AppTable>
      </div>
      <div class="page-pagination">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50]"
          :total="logTotal"
          background
          layout="total, sizes, prev, pager, next"
          @size-change="handleSizeChange"
          @current-change="loadLogs"
        />
      </div>
    </el-card>

    <!-- 阶段 1+2：订单分类 + 路线规划（dispatch 按 jobLogId 回放当次真实写入，不重算） -->
    <el-card v-if="detail" v-loading="detailLoading" class="page-content" shadow="never">
      <template #header>
        <span class="ops-title">阶段结果 · 订单分组与选路</span>
        <span class="ops-sub">
          执行于 {{ formatTime(detail.createTime) }}，共 {{ groups.length }} 个货组
        </span>
      </template>
      <div class="page-table-wrapper">
        <AppTable :data="groups" class="page-table" border>
          <template #empty>
            <el-empty description="这次执行没有产生订单分组（本机构当次可能无待调度订单）" />
          </template>
          <el-table-column label="起点 → 终点" min-width="190" align="center">
            <template #default="scope">
              {{ (scope.row as ClassifyGroupRow).startAgency || "-" }}
              <span class="ops-arrow">→</span>
              {{ (scope.row as ClassifyGroupRow).endAgency || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="分类" width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as ClassifyGroupRow).classify || "-" }}</template>
          </el-table-column>
          <el-table-column label="件数" width="80" align="center">
            <template #default="scope">{{ (scope.row as ClassifyGroupRow).total ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="途经机构" min-width="170" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).lineSet) }}</template>
          </el-table-column>
          <el-table-column label="运输线路" min-width="170" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).transportLineSet) }}</template>
          </el-table-column>
          <el-table-column label="车次" min-width="130" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).tripsSet) }}</template>
          </el-table-column>
          <el-table-column label="车辆" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).truckSet) }}</template>
          </el-table-column>
          <el-table-column label="司机" min-width="110" show-overflow-tooltip align="center">
            <template #default="scope">{{ joinText((scope.row as ClassifyGroupRow).driverSet) }}</template>
          </el-table-column>
        </AppTable>
      </div>
    </el-card>

    <!-- 阶段 3：被排除的订单，这是「为什么这批货没被派出去」的答案 -->
    <el-card class="page-content" shadow="never">
      <template #header>
        <span class="ops-title">被排除的订单（异常调度单）</span>
        <span class="ops-sub">待处理 {{ pendingCount }} 条 · 修完基础数据后可直接干预重跑</span>
      </template>
      <div class="page-table-wrapper">
        <AppTable v-loading="exceptionLoading" :data="exceptions" class="page-table" border>
          <template #empty>
            <el-empty :description="query.orgId ? '该机构没有被排除的订单' : '先选择机构'" />
          </template>
          <el-table-column label="订单ID" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as DispatchExceptionRow).orderId || "-" }}</template>
          </el-table-column>
          <el-table-column label="排除原因" min-width="260" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as DispatchExceptionRow).reason || "-" }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="scope">
              <el-tag :type="(scope.row as DispatchExceptionRow).status === 0 ? 'warning' : 'info'" effect="plain">
                {{ (scope.row as DispatchExceptionRow).status === 0 ? "待处理" : "已处理" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="登记时间" width="170" align="center">
            <template #default="scope">{{ formatTime((scope.row as DispatchExceptionRow).createTime) }}</template>
          </el-table-column>
          <el-table-column label="处理备注" min-width="160" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as DispatchExceptionRow).remark || "-" }}</template>
          </el-table-column>
        </AppTable>
      </div>
    </el-card>

    <!-- 合规留痕：谁、什么时候、以什么理由推翻了调度结论 -->
    <el-card class="page-content" shadow="never">
      <template #header>
        <span class="ops-title">人工干预留痕</span>
        <span class="ops-sub">写入合规台账（oms_decision_log，类型 DISPATCH_INTERVENE），留存不少于 3 年</span>
      </template>
      <div class="page-table-wrapper">
        <AppTable v-loading="recordLoading" :data="records" class="page-table" border>
          <template #empty>
            <el-empty description="该机构还没有人工干预记录" />
          </template>
          <el-table-column label="时间" width="170" align="center">
            <template #default="scope">{{ formatTime((scope.row as InterveneRecord).operateTime) }}</template>
          </el-table-column>
          <el-table-column label="理由" width="150" align="center">
            <template #default="scope">{{ (scope.row as InterveneRecord).reasonLabel || "-" }}</template>
          </el-table-column>
          <el-table-column label="备注" min-width="240" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as InterveneRecord).reasonDetail || "-" }}</template>
          </el-table-column>
          <el-table-column label="操作人ID" width="190" align="center">
            <template #default="scope">{{ (scope.row as InterveneRecord).operator ?? "-" }}</template>
          </el-table-column>
        </AppTable>
      </div>
    </el-card>

    <el-dialog
      v-model="interveneVisible"
      title="人工干预重跑"
      width="560px"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-alert
        class="ops-hint"
        type="warning"
        :closable="false"
        show-icon
        title="重跑是对该机构「订单分类 → 路线规划 → 配载 → 确认落库」整链再执行一次（幂等：已有配载方案与运输任务会复用，不会重复建单）。理由与操作人写入合规留痕，留痕失败则本次重跑被拒绝。"
      />
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px" @submit.prevent>
        <el-form-item label="机构">
          <span>{{ currentOrgName || "-" }}</span>
        </el-form-item>
        <el-form-item label="重跑范围" prop="scope">
          <el-radio-group v-model="form.scope">
            <el-radio value="ALL">整链重跑</el-radio>
            <el-radio value="EXCEPTION">仅清理待处理异常单</el-radio>
          </el-radio-group>
          <div class="ops-tip">选「仅清理待处理异常单」时，若该机构当前没有待处理异常单，后端直接拒绝，不空跑。</div>
        </el-form-item>
        <el-form-item label="干预理由" prop="reasonEnum">
          <el-select v-model="form.reasonEnum" class="ops-full" placeholder="必选（合规留痕白名单）">
            <el-option v-for="item in reasons" :key="item.code" :label="item.label" :value="item.code" />
          </el-select>
        </el-form-item>
        <el-form-item label="补充备注">
          <el-input
            v-model="form.note"
            type="textarea"
            :rows="3"
            maxlength="200"
            show-word-limit
            placeholder="如：司机临时请假，改派三号车"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="interveneVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitIntervene">确认重跑</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import { Refresh, VideoPlay } from "@element-plus/icons-vue";
import OrgAPI, { orgTreeToOptions, type OrgNode } from "@/api/org";
import DispatchOpsAPI, {
  type ClassifyGroupRow,
  type DispatchExceptionRow,
  type DispatchLogDetail,
  type DispatchLogRow,
  type InterveneForm,
  type InterveneReasonOption,
  type InterveneRecord,
} from "@/api/dispatch-ops";

defineOptions({ name: "DispatchOps" });

interface OrgOption {
  value: string;
  label: string;
  children?: OrgOption[];
}

const orgOptions = ref<OrgOption[]>([]);
const query = reactive({ orgId: "", page: 1, pageSize: 10 });

const logLoading = ref(false);
const logError = ref(false);
const logs = ref<DispatchLogRow[]>([]);
const logTotal = ref(0);

const detailLoading = ref(false);
const detail = ref<DispatchLogDetail | null>(null);
const groups = computed<ClassifyGroupRow[]>(() => detail.value?.orderClassifyLogDTOS ?? []);

const exceptionLoading = ref(false);
const exceptions = ref<DispatchExceptionRow[]>([]);
const pendingCount = ref(0);

const recordLoading = ref(false);
const records = ref<InterveneRecord[]>([]);

const reasons = ref<InterveneReasonOption[]>([]);
const interveneVisible = ref(false);
const submitting = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<InterveneForm>({ orgId: "", scope: "ALL", reasonEnum: "", note: "" });
const rules: FormRules = {
  scope: [{ required: true, message: "请选择重跑范围", trigger: "change" }],
  reasonEnum: [{ required: true, message: "请选择干预理由", trigger: "change" }],
};

/** 当前选中机构名（弹窗里回显，避免用户选错机构重跑） */
const currentOrgName = computed(() => findOrgName(orgOptions.value, query.orgId));

function findOrgName(nodes: OrgOption[], id: string): string {
  for (const node of nodes) {
    if (node.value === id) return node.label;
    if (node.children?.length) {
      const hit = findOrgName(node.children, id);
      if (hit) return hit;
    }
  }
  return "";
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

function joinText(list?: string[]): string {
  if (!list || !list.length) return "-";
  return list.join(" / ");
}

function handleSizeChange(): void {
  query.page = 1;
  loadLogs();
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
  if (!query.orgId) {
    logs.value = [];
    logTotal.value = 0;
    return;
  }
  logLoading.value = true;
  logError.value = false;
  try {
    const res = await DispatchOpsAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      orgId: query.orgId,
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

async function loadExceptions() {
  if (!query.orgId) {
    exceptions.value = [];
    pendingCount.value = 0;
    return;
  }
  exceptionLoading.value = true;
  try {
    const res = await DispatchOpsAPI.exceptionPage({ page: 1, pageSize: 20, orgId: query.orgId });
    exceptions.value = res?.records ?? [];
    pendingCount.value = exceptions.value.filter((item) => item.status === 0).length;
  } catch {
    exceptions.value = [];
    pendingCount.value = 0;
  } finally {
    exceptionLoading.value = false;
  }
}

async function loadRecords() {
  if (!query.orgId) {
    records.value = [];
    return;
  }
  recordLoading.value = true;
  try {
    records.value = await DispatchOpsAPI.records({ orgId: query.orgId, limit: 10 });
  } catch {
    records.value = [];
  } finally {
    recordLoading.value = false;
  }
}

async function loadReasons() {
  try {
    reasons.value = await DispatchOpsAPI.reasons();
  } catch {
    reasons.value = [];
  }
}

async function handleSelectLog(row: DispatchLogRow | null) {
  if (!row) return;
  detail.value = null;
  detailLoading.value = true;
  try {
    detail.value = await DispatchOpsAPI.logDetail(row.id);
  } catch {
    detail.value = null;
  } finally {
    detailLoading.value = false;
  }
}

function handleOrgChange() {
  query.page = 1;
  detail.value = null;
  refreshAll();
}

function refreshAll() {
  loadLogs();
  loadExceptions();
  loadRecords();
}

function openIntervene() {
  if (!query.orgId) return;
  form.orgId = query.orgId;
  form.scope = pendingCount.value > 0 ? "EXCEPTION" : "ALL";
  form.reasonEnum = "";
  form.note = "";
  interveneVisible.value = true;
  formRef.value?.clearValidate();
  if (!reasons.value.length) loadReasons();
}

async function submitIntervene() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  submitting.value = true;
  try {
    const receipt = await DispatchOpsAPI.rerun({ ...form });
    const ok = receipt?.logStatus === 1;
    ElMessage({
      type: ok ? "success" : "warning",
      duration: 6000,
      message: ok
        ? `重跑完成（${receipt?.triggerCostMs ?? 0} ms），待处理异常单 ${receipt?.pendingExceptionBefore ?? 0} → ${receipt?.pendingExceptionAfter ?? 0}`
        : `已触发重跑但本次执行失败：${receipt?.logError || "详见执行记录"}`,
    });
    interveneVisible.value = false;
    refreshAll();
  } catch {
    // 失败提示由 request 拦截器统一弹出；保留弹窗与已填内容，便于改理由后重试
  } finally {
    submitting.value = false;
  }
}

onMounted(async () => {
  await loadOrgs();
  await loadReasons();
});
</script>

<style scoped>
.ops-hint {
  flex-shrink: 0;
}

.ops-org-select {
  width: 260px;
}

.ops-title {
  font-weight: var(--font-weight-semibold);
}

.ops-sub {
  margin-left: var(--space-2);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.ops-arrow {
  margin: 0 var(--space-1);
  color: var(--el-text-color-placeholder);
}

.ops-tip {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.ops-full {
  width: 100%;
}
</style>
