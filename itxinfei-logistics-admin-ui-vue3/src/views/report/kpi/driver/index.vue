<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-form class="kpi-search" inline>
        <el-form-item label="统计月份">
          <el-date-picker
            v-model="month"
            type="month"
            value-format="YYYY-MM"
            :clearable="false"
            placeholder="选择月份"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
          <el-button :loading="rebuilding" @click="handleRebuild">重算本月</el-button>
          <el-button
            v-hasPerm="'kpi:driver:export'"
            :loading="exporting"
            @click="handleExport"
          >
            导出 CSV
          </el-button>
        </el-form-item>
      </el-form>

      <div class="kpi-summary">
        <div class="kpi-summary__item">
          <span class="kpi-summary__label">司机数</span>
          <span class="kpi-summary__value">{{ summary ? summary.driverCount : "未归集" }}</span>
        </div>
        <div class="kpi-summary__item">
          <span class="kpi-summary__label">作业数</span>
          <span class="kpi-summary__value">{{ summary ? summary.jobCount : "未归集" }}</span>
        </div>
        <div class="kpi-summary__item kpi-summary__item--key">
          <span class="kpi-summary__label">全月准时率</span>
          <span class="kpi-summary__value">{{ formatPercent(summary?.onTimeRate) }}</span>
        </div>
        <div class="kpi-summary__item">
          <span class="kpi-summary__label">责任异常</span>
          <span class="kpi-summary__value">{{ summary ? summary.exceptionCount : "未归集" }}</span>
        </div>
        <div class="kpi-summary__item">
          <span class="kpi-summary__label">赔付合计(元)</span>
          <span class="kpi-summary__value">{{ summary ? formatMoney(summary.claimAmount) : "未归集" }}</span>
        </div>
      </div>
      <p class="kpi-note">
        归集口径：按作业创建月份归属；作废作业不计；准时率分母只含有实际到达时间的作业（没到达谈不上准时），
        分母为 0 显示"未采集"。异常只统计责任方=司机且已定责的理赔。±2σ 标记仅提示，不参与任何扣罚。
        <br />
        投诉次数：系统还没有投诉/工单模块，无可归集来源，快照里固定为 0（字段已预留，接入后自动填充）。
        <span v-if="summary?.flaggedCount"> 本月有 {{ summary.flaggedCount }} 名司机波动超过阈值。</span>
      </p>

      <el-tabs v-model="activeTab" class="kpi-tabs" @tab-change="handleTabChange">
        <el-tab-pane label="司机记分卡" name="scorecard">
          <div class="page-table-wrapper">
            <AppTable v-loading="loading" :data="rows" class="page-table" border>
              <template #empty>
                <el-empty v-if="loadError" description="加载失败">
                  <el-button type="primary" @click="handleSearch">重试</el-button>
                </el-empty>
                <el-empty v-else description="该月还没有归集结果，点上方「重算本月」">
                  <el-button type="primary" :loading="rebuilding" @click="handleRebuild">立即重算</el-button>
                </el-empty>
              </template>
              <el-table-column label="司机" min-width="150" show-overflow-tooltip align="center">
                <template #default="scope">
                  {{ scope.row.driverName || `司机 ${scope.row.driverId}` }}
                </template>
              </el-table-column>
              <el-table-column prop="jobCount" label="作业数" width="90" align="center" />
              <el-table-column prop="completedCount" label="已完成" width="90" align="center" />
              <el-table-column prop="onTimeCount" label="准时" width="80" align="center" />
              <el-table-column prop="lateCount" label="晚到" width="80" align="center" />
              <el-table-column label="准时率" width="110" align="center">
                <template #default="scope">{{ formatPercent(scope.row.onTimeRate) }}</template>
              </el-table-column>
              <el-table-column label="晚到均值(分)" width="120" align="center">
                <template #default="scope">
                  {{ scope.row.avgDelayMinutes == null ? "-" : scope.row.avgDelayMinutes }}
                </template>
              </el-table-column>
              <el-table-column prop="exceptionCount" label="责任异常" width="100" align="center" />
              <el-table-column label="赔付(元)" width="110" align="center">
                <template #default="scope">{{ formatMoney(scope.row.claimAmount) }}</template>
              </el-table-column>
              <el-table-column label="投诉(待接入)" width="120" align="center">
                <template #default="scope">{{ scope.row.complaintCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="波动" width="110" align="center">
                <template #default="scope">
                  <el-tag v-if="scope.row.sigmaFlag === 1" type="success" effect="plain">显著偏高</el-tag>
                  <el-tag v-else-if="scope.row.sigmaFlag === 2" type="danger" effect="plain">显著偏低</el-tag>
                  <span v-else class="kpi-muted">正常</span>
                </template>
              </el-table-column>
            </AppTable>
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
              @current-change="loadScorecard"
            />
          </div>
        </el-tab-pane>

        <el-tab-pane label="末端时效（派件）" name="timeliness">
          <div class="kpi-timeliness" v-loading="timelinessLoading">
            <div class="kpi-buckets">
              <div v-for="bucket in timeliness?.buckets ?? []" :key="bucket.label" class="kpi-buckets__item">
                <span class="kpi-buckets__label">{{ bucket.label }}</span>
                <span class="kpi-buckets__value">{{ bucket.count }}</span>
                <span class="kpi-buckets__sub">{{ formatPercent(bucket.ratio) }}</span>
              </div>
            </div>
            <p class="kpi-note">
              本月派件 {{ timeliness?.total?.taskCount ?? 0 }} 单，平均
              {{ timeliness?.total?.avgMinutes == null ? "未采集" : `${timeliness.total.avgMinutes} 分钟` }}，
              超 {{ timeliness?.overtimeMinutes ?? 120 }} 分钟
              {{ timeliness?.total?.overtimeCount ?? 0 }} 单（{{ formatPercent(timeliness?.total?.overtimeRate) }}）。
              {{ timeliness?.scopeNote || "" }}
            </p>

            <AppTable :data="timeliness?.rows ?? []" class="page-table" border>
              <template #empty>
                <el-empty description="该月没有可统计的派件任务（需有接单与妥投时间）" />
              </template>
              <el-table-column label="快递员" min-width="130" align="center">
                <template #default="scope">快递员 {{ scope.row.courierId }}</template>
              </el-table-column>
              <el-table-column prop="taskCount" label="派件单量" width="110" align="center" />
              <el-table-column label="平均时长(分)" width="130" align="center">
                <template #default="scope">{{ scope.row.avgMinutes }}</template>
              </el-table-column>
              <el-table-column prop="maxMinutes" label="最长(分)" width="110" align="center" />
              <el-table-column prop="overtimeCount" label="超时效单" width="110" align="center" />
              <el-table-column label="超时效占比" width="130" align="center">
                <template #default="scope">{{ formatPercent(scope.row.overtimeRate) }}</template>
              </el-table-column>
            </AppTable>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import DriverKpiAPI, {
  type CourierTimelinessResult,
  type DriverKpiRow,
  type DriverKpiSummary,
} from "@/api/kpi";

defineOptions({ name: "ReportKpiDriver" });

/**
 * 司机绩效 PER-01 + 末端时效 DIS-04（《79》卡 F ①③）。
 *
 * 两步走：先按月重算生成快照（覆盖式），再读快照看数。
 * 页面不自己算比率与 σ —— 口径只在后端一份，否则前后端迟早对不上。
 * "未采集"与 0 严格区分：没数据的比率显示"未采集"，绝不显示 0%。
 */

const month = ref(currentMonth());
const loading = ref(false);
const loadError = ref(false);
const rebuilding = ref(false);
const exporting = ref(false);
const activeTab = ref("scorecard");
const rows = ref<DriverKpiRow[]>([]);
const total = ref(0);
const summary = ref<DriverKpiSummary | null>(null);
const query = reactive({ page: 1, pageSize: 10 });

const timeliness = ref<CourierTimelinessResult | null>(null);
const timelinessLoading = ref(false);

function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

async function loadScorecard() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await DriverKpiAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      month: month.value,
    });
    rows.value = res?.data ?? [];
    total.value = res?.counts ?? 0;
    summary.value = res?.summary ?? null;
  } catch {
    loadError.value = true;
    rows.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

async function loadTimeliness() {
  timelinessLoading.value = true;
  try {
    timeliness.value = await DriverKpiAPI.courierTimeliness(month.value);
  } catch {
    timeliness.value = null;
  } finally {
    timelinessLoading.value = false;
  }
}

function handleSearch() {
  query.page = 1;
  if (activeTab.value === "scorecard") {
    loadScorecard();
  } else {
    loadTimeliness();
  }
}

function handleSizeChange() {
  query.page = 1;
  loadScorecard();
}

function handleTabChange(name: string | number) {
  if (name === "timeliness" && !timeliness.value) {
    loadTimeliness();
  }
}

async function handleRebuild() {
  rebuilding.value = true;
  try {
    const res = await DriverKpiAPI.rebuild(month.value);
    ElMessage.success(`重算完成，共 ${res?.driverCount ?? 0} 名司机`);
    await loadScorecard();
  } catch {
    // 失败提示由请求拦截器统一处理
  } finally {
    rebuilding.value = false;
  }
}

function formatPercent(value?: number | null): string {
  if (value == null) return "未采集";
  return `${Number(value).toFixed(2)}%`;
}

/** 导出当月全量司机的绩效（《79》卡 F ④，给司机结算做参考，不改结算金额） */
async function handleExport() {
  exporting.value = true;
  try {
    const list = await DriverKpiAPI.exportRows(month.value);
    if (!list || list.length === 0) {
      ElMessage.warning("该月还没有归集结果，先点「重算本月」");
      return;
    }
    downloadScorecardCsv(list, month.value);
    ElMessage.success(`已导出 ${list.length} 名司机的绩效`);
  } catch {
    // 失败提示由请求拦截器统一处理
  } finally {
    exporting.value = false;
  }
}

/** 行数组 → CSV（BOM 头保证 Excel 中文不乱码），与决策留痕导出同写法 */
function downloadScorecardCsv(list: DriverKpiRow[], statMonth: string) {
  const header = [
    "统计月份",
    "司机ID",
    "司机姓名",
    "作业数",
    "已完成",
    "准时",
    "晚到",
    "准时率(%)",
    "晚到均值(分)",
    "责任异常",
    "赔付(元)",
    "投诉次数",
    "波动标记",
  ];
  const sigmaLabel = (flag: number) => (flag === 1 ? "显著偏高" : flag === 2 ? "显著偏低" : "正常");
  const body = list.map((row) =>
    [
      row.statMonth || statMonth,
      row.driverId,
      row.driverName ?? "",
      row.jobCount,
      row.completedCount,
      row.onTimeCount,
      row.lateCount,
      row.onTimeRate == null ? "" : Number(row.onTimeRate).toFixed(2),
      row.avgDelayMinutes == null ? "" : row.avgDelayMinutes,
      row.exceptionCount,
      Number(row.claimAmount ?? 0).toFixed(2),
      row.complaintCount ?? 0,
      sigmaLabel(row.sigmaFlag),
    ]
      .map((cell) => `"${String(cell).replace(/"/g, '""')}"`)
      .join(","),
  );
  const csv = `\uFEFF${[header.join(","), ...body].join("\r\n")}`;
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = `司机绩效_${statMonth}.csv`;
  link.click();
  URL.revokeObjectURL(url);
}

function formatMoney(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

onMounted(loadScorecard);
</script>

<style scoped>
.kpi-search {
  margin-bottom: var(--space-3);
}

.kpi-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}

.kpi-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.kpi-summary__item--key {
  background: var(--brand-tint);
  border-color: var(--brand-tint);
}

.kpi-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.kpi-summary__value {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.kpi-note {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  line-height: 1.7;
  color: var(--text-caption);
}

.kpi-tabs {
  margin-top: var(--space-2);
}

.kpi-muted {
  font-size: var(--font-tip);
  color: var(--text-placeholder);
}

.kpi-timeliness {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 160px;
}

.kpi-buckets {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
}

.kpi-buckets__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--surface-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.kpi-buckets__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.kpi-buckets__value {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.kpi-buckets__sub {
  font-size: var(--font-tip);
  color: var(--text-caption);
}
</style>
