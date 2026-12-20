<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-form class="ck-search" inline>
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
        </el-form-item>
      </el-form>

      <div class="ck-summary">
        <div class="ck-summary__item">
          <span class="ck-summary__label">承运商数</span>
          <span class="ck-summary__value">{{ summary ? summary.carrierCount : "未归集" }}</span>
        </div>
        <div class="ck-summary__item">
          <span class="ck-summary__label">承接趟次</span>
          <span class="ck-summary__value">{{ summary ? summary.taskCount : "未归集" }}</span>
        </div>
        <div class="ck-summary__item ck-summary__item--key">
          <span class="ck-summary__label">全月准时率</span>
          <span class="ck-summary__value">{{ formatPercent(summary?.onTimeRate) }}</span>
        </div>
        <div class="ck-summary__item">
          <span class="ck-summary__label">定责异常</span>
          <span class="ck-summary__value">{{ summary ? summary.exceptionCount : "未归集" }}</span>
        </div>
        <div class="ck-summary__item">
          <span class="ck-summary__label">赔付合计(元)</span>
          <span class="ck-summary__value">{{ summary ? formatMoney(summary.claimAmount) : "未归集" }}</span>
        </div>
      </div>
      <p class="ck-note">
        趟次口径 = 本月外协应付行数（一行 = 一张干线任务付给一家承运商）；准时按任务的计划/实际到达时间比较；
        异常只统计责任方=承运商且已定责的理赔；±2σ 仅提示，不参与扣罚，也不改结算金额。
        <span v-if="summary?.flaggedCount"> 本月有 {{ summary.flaggedCount }} 家承运商波动超过阈值。</span>
      </p>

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
          <el-table-column label="承运商" min-width="170" show-overflow-tooltip align="center">
            <template #default="scope">
              {{ scope.row.carrierName || `承运商 ${scope.row.carrierId}` }}
            </template>
          </el-table-column>
          <el-table-column prop="taskCount" label="承接趟次" width="110" align="center" />
          <el-table-column prop="onTimeCount" label="准时" width="90" align="center" />
          <el-table-column prop="lateCount" label="晚到" width="90" align="center" />
          <el-table-column label="准时率" width="110" align="center">
            <template #default="scope">{{ formatPercent(scope.row.onTimeRate) }}</template>
          </el-table-column>
          <el-table-column prop="exceptionCount" label="定责异常" width="110" align="center" />
          <el-table-column label="异常定责率" width="120" align="center">
            <template #default="scope">{{ formatPercent(scope.row.exceptionRate) }}</template>
          </el-table-column>
          <el-table-column label="赔付(元)" width="120" align="center">
            <template #default="scope">{{ formatMoney(scope.row.claimAmount) }}</template>
          </el-table-column>
          <el-table-column label="波动" width="110" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.sigmaFlag === 1" type="success" effect="plain">显著偏高</el-tag>
              <el-tag v-else-if="scope.row.sigmaFlag === 2" type="danger" effect="plain">显著偏低</el-tag>
              <span v-else class="ck-muted">正常</span>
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
          @current-change="loadList"
        />
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { CarrierKpiAPI, type CarrierKpiRow, type CarrierKpiSummary } from "@/api/kpi";

defineOptions({ name: "ReportKpiCarrier" });

/**
 * 承运商绩效（《79》卡 F ②）。
 *
 * 数据链：oms 应付（哪张任务付给哪家）→ work 任务时间（准时与否）→ oms 理赔（责任方=承运商）。
 * 聚合在 web-manager 完成后写入 base 快照，本页只读快照；点「重算本月」触发重新聚合。
 *
 * 关键取舍：计入统计的是"有外协应付的任务"，没有应付记录说明这趟不是外协承运的，
 * 不该进承运商绩效，否则会把自有车队的迟到自己算到承运商头上。
 */

const month = ref(currentMonth());
const loading = ref(false);
const loadError = ref(false);
const rebuilding = ref(false);
const rows = ref<CarrierKpiRow[]>([]);
const total = ref(0);
const summary = ref<CarrierKpiSummary | null>(null);
const query = reactive({ page: 1, pageSize: 10 });

function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CarrierKpiAPI.page({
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

function handleSearch() {
  query.page = 1;
  loadList();
}

function handleSizeChange() {
  query.page = 1;
  loadList();
}

async function handleRebuild() {
  rebuilding.value = true;
  try {
    const res = await CarrierKpiAPI.rebuild(month.value);
    ElMessage.success(`重算完成，共 ${res?.carrierCount ?? 0} 家承运商`);
    await loadList();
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

function formatMoney(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

onMounted(loadList);
</script>

<style scoped>
.ck-search {
  margin-bottom: var(--space-3);
}

.ck-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}

.ck-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.ck-summary__item--key {
  background: var(--brand-tint);
  border-color: var(--brand-tint);
}

.ck-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ck-summary__value {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.ck-note {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  line-height: 1.7;
  color: var(--text-caption);
}

.ck-muted {
  font-size: var(--font-tip);
  color: var(--text-placeholder);
}
</style>
