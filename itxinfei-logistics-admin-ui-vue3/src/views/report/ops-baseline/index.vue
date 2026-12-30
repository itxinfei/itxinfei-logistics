<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="loadAll">
            <el-form-item label="统计月份">
              <el-date-picker
                v-model="query.month"
                type="month"
                value-format="YYYY-MM"
                placeholder="选择月份"
                :clearable="false"
              />
            </el-form-item>
            <el-form-item>
              <el-button
                v-hasPerm="'kpi:ops:report'"
                type="primary"
                :loading="reportLoading"
                @click="loadAll"
              >
                查询
              </el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="运营基线口径与「未采集」说明"
        description="数据由每日 03:10 的定时任务按日落快照（base_ops_kpi_day），本表按月汇总：计数类求和，比率与时长类按样本数加权平均。无有效数据的指标显示「未采集」，不以 0 代替；结算准确率为对账差异笔数占比，越低越好。"
      />

      <el-empty v-if="reportError" description="月报加载失败">
        <el-button type="primary" @click="loadAll">重试</el-button>
      </el-empty>

      <div v-else v-loading="reportLoading" class="ops-summary">
        <div
          v-for="card in cards"
          :key="card.code"
          class="ops-summary__item"
          :class="{ 'is-empty': card.value == null, 'is-lower-better': card.lowerBetter }"
        >
          <span class="ops-summary__label">{{ card.name }}</span>
          <span class="ops-summary__value">{{ formatMetric(card) }}</span>
          <el-tooltip
            v-if="card.scopeNote"
            :content="card.scopeNote"
            placement="top"
            :show-after="200"
          >
            <span class="ops-summary__meta">
              样本 {{ card.sampleCount }} · 覆盖 {{ card.daysCovered }} 天
              <template v-if="card.lowerBetter">· 越低越好</template>
            </span>
          </el-tooltip>
          <span v-else class="ops-summary__meta">
            样本 {{ card.sampleCount }} · 覆盖 {{ card.daysCovered }} 天
            <template v-if="card.lowerBetter">· 越低越好</template>
          </span>
        </div>
      </div>

      <div class="ops-day-header">
        <span class="ops-day-title">日快照明细</span>
        <el-button
          v-hasPerm="'kpi:ops:day'"
          link
          type="primary"
          :loading="dayLoading"
          @click="loadDay"
        >
          刷新
        </el-button>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="dayLoading" :data="pagedRows" class="page-table" border>
          <template #empty>
            <el-empty v-if="dayError" description="日快照加载失败">
              <el-button type="primary" @click="loadDay">重试</el-button>
            </el-empty>
            <el-empty v-else description="该月暂无日快照，请确认定时任务已执行" />
          </template>
          <el-table-column prop="statDate" label="日期" width="110" align="center" />
          <el-table-column label="指标" width="160" align="center">
            <template #default="scope">{{ metricName(scope.row.metricCode) }}</template>
          </el-table-column>
          <el-table-column label="数值" width="130" align="center">
            <template #default="scope">
              <span :class="{ 'ops-value-empty': scope.row.metricValue == null }">
                {{ formatDayValue(scope.row) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="sampleCount" label="样本数" width="90" align="center" />
          <el-table-column prop="unit" label="单位" width="80" align="center" />
          <el-table-column
            prop="scopeNote"
            label="口径备注"
            min-width="240"
            align="center"
            show-overflow-tooltip
          >
            <template #default="scope">
              <span class="ops-note">{{ scope.row.scopeNote || "-" }}</span>
            </template>
          </el-table-column>
        </AppTable>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="dayPage"
          v-model:page-size="dayPageSize"
          :page-sizes="[20, 50, 100]"
          :total="dayRows.length"
          background
          layout="total, sizes, prev, pager, next"
          @size-change="handleSizeChange"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import OpsKpiAPI, {
  OPS_KPI_METRICS,
  toMetricCards,
  type OpsKpiCard,
  type OpsKpiDayRow,
  type OpsKpiReport,
} from "@/api/ops-kpi";

defineOptions({ name: "ReportOpsBaseline" });

/**
 * 运营基线月报（批 0 · 0.2 看板，先内部用）。
 *
 * 只读展示：月报指标清单（《55》附录 B.1/B.1.1 全量 + 两项实现扩展，共 13 项）+ 该月日快照明细。
 * 「未采集」是本页的核心口径——后端只返回有数据的指标，缺失项由固定清单补齐，
 * 一律显示「未采集」，禁止以 0 冒充（《55》附录 B.1.1 / D-64②）。
 */

const query = reactive({ month: currentMonth() });

const reportLoading = ref(false);
const reportError = ref(false);
const cards = ref<OpsKpiCard[]>(toMetricCards(null));

const dayLoading = ref(false);
const dayError = ref(false);
const dayRows = ref<OpsKpiDayRow[]>([]);
const dayPage = ref(1);
const dayPageSize = ref(20);

const metricMeta = new Map(OPS_KPI_METRICS.map((item) => [item.code, item]));

/** 默认当前月 */
function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

/** 该月首日与末日（含），供日快照查询 */
function monthRange(month: string): { start: string; end: string } {
  const [year, m] = month.split("-").map(Number);
  const last = new Date(year, m, 0).getDate();
  return { start: `${month}-01`, end: `${month}-${String(last).padStart(2, "0")}` };
}

async function loadReport() {
  reportLoading.value = true;
  reportError.value = false;
  try {
    const report: OpsKpiReport = await OpsKpiAPI.report(query.month);
    cards.value = toMetricCards(report);
  } catch {
    reportError.value = true;
    cards.value = toMetricCards(null);
  } finally {
    reportLoading.value = false;
  }
}

async function loadDay() {
  dayLoading.value = true;
  dayError.value = false;
  try {
    const range = monthRange(query.month);
    const rows = await OpsKpiAPI.day({ startDate: range.start, endDate: range.end });
    dayRows.value = Array.isArray(rows) ? rows : [];
    dayPage.value = 1;
  } catch {
    dayError.value = true;
    dayRows.value = [];
  } finally {
    dayLoading.value = false;
  }
}

async function loadAll() {
  await Promise.all([loadReport(), loadDay()]);
}

function handleSizeChange() {
  dayPage.value = 1;
}

const pagedRows = computed(() => {
  const start = (dayPage.value - 1) * dayPageSize.value;
  return dayRows.value.slice(start, start + dayPageSize.value);
});

function metricName(code: string): string {
  return metricMeta.get(code)?.name ?? code;
}

/** 月报卡片取值：计数类月合计，其余按样本加权均值；null 即未采集 */
function formatMetric(card: OpsKpiCard): string {
  if (card.value == null) return "未采集";
  return `${formatNumber(card.value, card.unit)}${card.unit === "%" ? "%" : ` ${card.unit}`}`;
}

function formatDayValue(row: OpsKpiDayRow): string {
  if (row.metricValue == null) return "未采集";
  return `${formatNumber(row.metricValue, row.unit)}${row.unit === "%" ? "%" : ` ${row.unit}`}`;
}

function formatNumber(value: number, unit: string): string {
  const num = Number(value);
  if (!Number.isFinite(num)) return "-";
  // 计数类为整数（笔），比率/时长保留两位小数
  return unit === "笔" ? Math.round(num).toLocaleString("zh-CN") : num.toFixed(2);
}

onMounted(loadAll);
</script>

<style scoped>
.ops-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  align-content: start;
}

.ops-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--surface-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.ops-summary__item.is-empty {
  background: var(--fill-hover);
}

.ops-summary__item.is-lower-better .ops-summary__label {
  color: var(--state-warning);
}

.ops-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ops-summary__value {
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--text-title);
}

.ops-summary__item.is-empty .ops-summary__value {
  font-size: var(--font-sub);
  color: var(--text-placeholder);
}

.ops-summary__meta {
  font-size: var(--font-tip);
  line-height: 1.6;
  color: var(--text-placeholder);
}

.ops-day-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.ops-day-title {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.ops-value-empty {
  color: var(--text-placeholder);
}

.ops-note {
  color: var(--text-caption);
}

/* 窄屏（手机）两列，避免卡片被挤成不可读的细条 */
@media (max-width: 767px) {
  .ops-summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
