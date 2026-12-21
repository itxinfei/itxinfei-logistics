<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-form class="cv-search" inline>
        <el-form-item label="归集区间">
          <el-date-picker
            v-model="range"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始"
            end-placeholder="结束"
          />
        </el-form-item>
        <el-form-item label="等级">
          <el-select v-model="query.level" placeholder="全部等级" clearable>
            <el-option v-for="lv in 5" :key="lv" :value="lv" :label="`L${lv}`" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button :loading="rebuilding" @click="handleRebuild">重新归集</el-button>
        </el-form-item>
      </el-form>

      <!-- 等级分布：来自最后一次归集的返回值；没有归集时显示"未归集" -->
      <div class="cv-summary">
        <div v-for="lv in 5" :key="lv" class="cv-summary__item">
          <span class="cv-summary__label">L{{ lv }} 客户</span>
          <span class="cv-summary__value">
            {{ levelStat(lv) ? `${levelStat(lv)?.clientCount} 家` : "未归集" }}
          </span>
          <span class="cv-summary__sub">
            {{ levelStat(lv) ? `应收 ${formatMoney(levelStat(lv)?.totalAmount)}` : "-" }}
          </span>
        </div>
      </div>
      <p class="cv-note">
        口径：金额 = 结算单应收合计（客户维度）；单均 = 金额 ÷ 单数；等级按阈值
        {{ thresholdText }} 换算（阈值在 oms 配置 report.customer-credit.thresholds，可改配置不改代码）。
      </p>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border @row-click="openTrend">
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="还没有归集结果，点上方「重新归集」">
              <el-button type="primary" :loading="rebuilding" @click="handleRebuild">立即归集</el-button>
            </el-empty>
          </template>
          <el-table-column prop="clientId" label="客户" min-width="134" show-overflow-tooltip align="center" />
          <el-table-column label="等级" width="89" align="center">
            <template #default="scope">
              <el-tag effect="plain" :type="levelTag(scope.row.level)">L{{ scope.row.level }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="应收合计(元)" width="134" align="center">
            <template #default="scope">{{ formatMoney(scope.row.totalAmount) }}</template>
          </el-table-column>
          <el-table-column prop="orderCount" label="单数" width="89" align="center" />
          <el-table-column label="单均(元)" width="115" align="center">
            <template #default="scope">{{ formatMoney(scope.row.avgAmount) }}</template>
          </el-table-column>
          <el-table-column label="统计区间" width="189" align="center">
            <template #default="scope">
              {{ scope.row.statStart || "-" }} ~ {{ scope.row.statEnd || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="归集时间" width="161" align="center">
            <template #default="scope">{{ formatTime(scope.row.computeTime) }}</template>
          </el-table-column>
          <el-table-column label="" width="89" align="center">
            <template #default="scope">
              <el-button type="primary" link @click.stop="openTrend(scope.row as CustomerCreditRow)">
                趋势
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

    <!-- 单客户按月趋势 -->
    <el-drawer v-model="trendVisible" :title="`客户趋势 · ${trendClientId}`" size="420px">
      <div v-loading="trendLoading" class="cv-trend">
        <template v-if="trend?.points?.length">
          <div v-for="p in trend.points" :key="p.month" class="cv-trend__row">
            <span class="cv-trend__month">{{ p.month }}</span>
            <div class="cv-trend__bar-wrap">
              <!-- 宽度用 SVG 的 width 呈现属性表达任意百分比，避免逐行写内联 style -->
              <svg
                class="cv-trend__bar"
                :width="barWidth(p.amount)"
                height="100%"
                preserveAspectRatio="none"
                aria-hidden="true"
              >
                <rect width="100%" height="100%" rx="5" fill="var(--brand)" />
              </svg>
            </div>
            <span class="cv-trend__amount">{{ formatMoney(p.amount) }}</span>
            <span class="cv-trend__count">{{ p.orderCount }} 单</span>
          </div>
        </template>
        <el-empty v-else description="该客户近月没有结算单" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import CustomerCreditAPI, {
  type CustomerCreditRebuildResult,
  type CustomerCreditRow,
  type CustomerCreditTrendResult,
} from "@/api/customer-credit";

defineOptions({ name: "ReportCustomerValue" });

/**
 * 客户价值 RPT-07（《79》卡 E ⑤）。
 *
 * 两步走：先「重新归集」把区间数据算成快照（覆盖式，一个客户一行），再在列表里看结果；
 * 点行看该客户近 6 个月应收趋势。
 *
 * 口径：金额取结算单 receivable_amount（客户、应收方向），等级阈值由 oms 配置下发，
 * 页面不自己分级 —— 否则前后端两套阈值必然漂移。
 */

const loading = ref(false);
const loadError = ref(false);
const rebuilding = ref(false);
const list = ref<CustomerCreditRow[]>([]);
const total = ref(0);
const range = ref<[string, string] | undefined>();
const query = reactive({ page: 1, pageSize: 10, level: undefined as number | undefined });
const thresholds = ref<number[]>([]);
/** 最近一次归集的等级分布（本次会话内可见；刷新页面后为空，属预期） */
const rebuildResult = ref<CustomerCreditRebuildResult | null>(null);

const thresholdText = computed(() => {
  if (!thresholds.value.length) return "（未获取）";
  return thresholds.value.map((t, i) => `L${i + 1}≥${Number(t)}`).join(" / ");
});

function levelStat(level: number) {
  return rebuildResult.value?.levels?.find((l) => l.level === level);
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await CustomerCreditAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      level: query.level,
    });
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
    thresholds.value = res?.thresholds ?? [];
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

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange() {
  query.page = 1;
  loadList();
}

async function handleRebuild() {
  rebuilding.value = true;
  try {
    rebuildResult.value = await CustomerCreditAPI.rebuild({
      startDate: range.value?.[0],
      endDate: range.value?.[1],
    });
    if (rebuildResult.value?.thresholds) {
      thresholds.value = rebuildResult.value.thresholds;
    }
    ElMessage.success(`归集完成，共 ${rebuildResult.value?.clientCount ?? 0} 个客户`);
    handleSearch();
  } catch {
    // 失败提示由请求拦截器统一弹出
  } finally {
    rebuilding.value = false;
  }
}

/* ---------------- 趋势抽屉 ---------------- */
const trendVisible = ref(false);
const trendLoading = ref(false);
const trendClientId = ref("");
const trend = ref<CustomerCreditTrendResult | null>(null);

async function openTrend(row: CustomerCreditRow) {
  trendClientId.value = row.clientId;
  trendVisible.value = true;
  trendLoading.value = true;
  trend.value = null;
  try {
    trend.value = await CustomerCreditAPI.trend(row.clientId, 6);
  } catch {
    trend.value = null;
  } finally {
    trendLoading.value = false;
  }
}

/** 条形宽度按当月最大值归一，最小留 2% 让 0 值可见 */
function barWidth(amount: number): string {
  const max = Math.max(...(trend.value?.points ?? []).map((p) => Number(p.amount)), 0);
  if (!max) return "2%";
  return `${Math.max(2, (Number(amount) / max) * 100).toFixed(1)}%`;
}

/* ---------------- 格式化 ---------------- */
function formatMoney(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return value.replace("T", " ").slice(0, 16);
}

function levelTag(level: number): "success" | "primary" | "info" | "warning" {
  if (level >= 5) return "success";
  if (level >= 4) return "primary";
  if (level >= 3) return "warning";
  return "info";
}

onMounted(loadList);
</script>

<style scoped>
.cv-search {
  margin-bottom: var(--space-3);
}

.cv-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}

.cv-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.cv-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.cv-summary__value {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.cv-summary__sub {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.cv-note {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.cv-trend {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 120px;
}

.cv-trend__row {
  display: grid;
  grid-template-columns: 70px minmax(0, 1fr) 90px 56px;
  gap: var(--space-2);
  align-items: center;
}

.cv-trend__month {
  font-size: var(--font-tip);
  font-variant-numeric: tabular-nums;
  color: var(--text-caption);
}

.cv-trend__bar-wrap {
  height: 10px;
  overflow: hidden;
  background: var(--fill-hover);
  border-radius: var(--radius-round);
}

.cv-trend__bar {
  display: block;
  height: 100%;
  background: var(--brand);
  border-radius: var(--radius-round);
}

.cv-trend__amount {
  font-size: var(--font-tip);
  font-variant-numeric: tabular-nums;
  color: var(--text-body);
  text-align: right;
}

.cv-trend__count {
  font-size: var(--font-tip);
  color: var(--text-caption);
  text-align: right;
}
</style>
