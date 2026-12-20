<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-form class="ut-search" inline>
        <el-form-item label="统计区间">
          <el-date-picker
            v-model="range"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始"
            end-placeholder="结束"
            :clearable="false"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="load">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="ut-summary">
        <div class="ut-summary__item">
          <span class="ut-summary__label">参与车辆</span>
          <span class="ut-summary__value">{{ data ? data.total.truckCount : "未采集" }}</span>
        </div>
        <div class="ut-summary__item">
          <span class="ut-summary__label">总趟次</span>
          <span class="ut-summary__value">{{ data ? data.total.totalTrips : "未采集" }}</span>
        </div>
        <div class="ut-summary__item">
          <span class="ut-summary__label">空载趟次</span>
          <span class="ut-summary__value">{{ data ? data.total.emptyTrips : "未采集" }}</span>
        </div>
        <div class="ut-summary__item ut-summary__item--key">
          <span class="ut-summary__label">空驶趟次率</span>
          <span class="ut-summary__value">{{ formatPercent(data?.total?.emptyRate) }}</span>
        </div>
        <div class="ut-summary__item">
          <span class="ut-summary__label">有效运营里程</span>
          <span class="ut-summary__value ut-summary__value--muted">未采集</span>
        </div>
      </div>
      <p class="ut-note">
        {{
          data?.scopeNote ||
          "空驶趟次率 = 空载趟次 ÷ 总趟次（空载取 loading_status=1）。有效运营里程无 GPS 里程数据源，不作为验收依据。"
        }}
      </p>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="data?.rows ?? []" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="load">重试</el-button>
            </el-empty>
            <el-empty v-else description="该区间没有运输任务" />
          </template>
          <el-table-column label="车牌" width="130" align="center">
            <template #default="scope">{{ scope.row.truckPlate || "-" }}</template>
          </el-table-column>
          <el-table-column prop="totalTrips" label="总趟次" width="100" align="center" />
          <el-table-column prop="emptyTrips" label="空载趟次" width="110" align="center" />
          <el-table-column label="空驶趟次率" width="130" align="center">
            <template #default="scope">
              <span :class="{ 'ut-danger': Number(scope.row.emptyRate) >= 0.5 }">
                {{ formatPercent(scope.row.emptyRate) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="维保次数" width="110" align="center">
            <template #default="scope">{{ scope.row.maintainCount ?? 0 }}</template>
          </el-table-column>
          <el-table-column label="维修费用(元)" width="130" align="center">
            <template #default="scope">{{ formatMoney(scope.row.maintainAmount) }}</template>
          </el-table-column>
          <el-table-column label="有效运营里程(km)" min-width="150" align="center">
            <template #default>
              <span class="ut-muted">未采集</span>
            </template>
          </el-table-column>
        </AppTable>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import UtilizationReportAPI, { type UtilizationResult } from "@/api/utilization-report";

defineOptions({ name: "ReportUtilization" });

/**
 * 车辆利用率 RPT-06（《79》卡 E ④）。
 *
 * 指标口径逐字照《20》§5.7：
 * - 空驶趟次率 = 空载趟次数 ÷ 总趟次数，空载取 work_task_transport.loading_status=1；
 * - 统计范围排除已取消任务（status=5）；
 * - 有效运营里程：无 GPS 里程数据源，整列固定"未采集"，不做假数据、不进验收。
 */

const loading = ref(false);
const loadError = ref(false);
const data = ref<UtilizationResult | null>(null);
const range = ref<[string, string]>(currentMonthRange());

/** 默认统计本月：月初 → 今天 */
function currentMonthRange(): [string, string] {
  const now = new Date();
  const first = new Date(now.getFullYear(), now.getMonth(), 1);
  const fmt = (d: Date) =>
    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  return [fmt(first), fmt(now)];
}

async function load() {
  if (!range.value?.[0] || !range.value?.[1]) {
    ElMessage.warning("请选择统计区间");
    return;
  }
  loading.value = true;
  loadError.value = false;
  try {
    data.value = await UtilizationReportAPI.report({
      startDate: range.value[0],
      endDate: range.value[1],
    });
  } catch {
    loadError.value = true;
    data.value = null;
  } finally {
    loading.value = false;
  }
}

function reset() {
  range.value = currentMonthRange();
  load();
}

function formatPercent(value?: number | null): string {
  if (value == null) return "未采集";
  return `${(Number(value) * 100).toFixed(2)}%`;
}

function formatMoney(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

onMounted(load);
</script>

<style scoped>
.ut-search {
  margin-bottom: var(--space-3);
}

.ut-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}

.ut-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.ut-summary__item--key {
  background: var(--brand-tint);
  border-color: var(--brand-tint);
}

.ut-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ut-summary__value {
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--text-title);
}

.ut-summary__value--muted {
  color: var(--text-caption);
}

.ut-note {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ut-danger {
  font-weight: var(--font-weight-semibold);
  color: var(--state-danger);
}

.ut-muted {
  color: var(--text-caption);
}
</style>
