<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab" class="profit-tabs" @tab-change="handleTabChange">
        <!-- ===================== 月度汇总 ===================== -->
        <el-tab-pane label="月度汇总" name="month">
          <div v-loading="monthLoading" class="profit-pane">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              title="利润口径：收入取趟关联订单运费合计，成本取 work_task_cost 趟成本合计；毛利＝收入−成本，毛利率＝毛利÷收入。仅含运输直接成本，不含期间费用、税与资金成本。"
            />

            <div class="profit-cards">
              <div class="profit-card">
                <span class="profit-card__label">近 200 趟收入</span>
                <span class="profit-card__value">{{ money(monthTotal.income) }}</span>
              </div>
              <div class="profit-card">
                <span class="profit-card__label">近 200 趟成本</span>
                <span class="profit-card__value">{{ money(monthTotal.cost) }}</span>
              </div>
              <div class="profit-card">
                <span class="profit-card__label">近 200 趟毛利</span>
                <span class="profit-card__value" :class="profitClass(monthTotal.profit)">
                  {{ money(monthTotal.profit) }}
                </span>
              </div>
              <div class="profit-card">
                <span class="profit-card__label">综合毛利率</span>
                <span class="profit-card__value">{{ monthTotal.marginRate }}</span>
              </div>
              <div class="profit-card">
                <span class="profit-card__label">统计趟次</span>
                <span class="profit-card__value">{{ monthTotal.tripCount }}</span>
              </div>
            </div>

            <div class="page-table-wrapper">
              <AppTable :data="monthRows" class="page-table" border>
                <template #empty>
                  <el-empty v-if="monthError" description="月度汇总加载失败">
                    <el-button type="primary" @click="loadMonth">重试</el-button>
                  </el-empty>
                  <el-empty v-else description="近 200 趟暂无利润数据" />
                </template>
                <el-table-column prop="month" label="月份" width="120" align="center" />
                <el-table-column prop="tripCount" label="趟次数" width="100" align="center" />
                <el-table-column label="收入(元)" min-width="140" align="center">
                  <template #default="{ row }">{{ money(row.income) }}</template>
                </el-table-column>
                <el-table-column label="成本(元)" min-width="140" align="center">
                  <template #default="{ row }">{{ money(row.cost) }}</template>
                </el-table-column>
                <el-table-column label="毛利(元)" min-width="140" align="center">
                  <template #default="{ row }">
                    <span :class="profitClass(row.profit)">{{ money(row.profit) }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="毛利率" width="110" align="center">
                  <template #default="{ row }">
                    <span :class="profitClass(row.profit)">{{ row.marginRate || "-" }}</span>
                  </template>
                </el-table-column>
              </AppTable>
            </div>
            <p class="profit-note">
              汇总与排行按最近 200 个运输趟次取数后按月分组；卡片合计为该窗口内口径，非全量历史财务账。
            </p>
          </div>
        </el-tab-pane>

        <!-- ===================== 利润排行 ===================== -->
        <el-tab-pane label="利润排行" name="rank">
          <div v-loading="rankLoading" class="profit-pane">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              title="按趟毛利排序取盈利 Top5 与亏损 Bottom5（同一近 200 趟窗口）。点击趟次ID可跳转分摊工作台重算与核对。"
            />
            <el-row :gutter="12" class="profit-rank-row">
              <el-col :xs="24" :xl="12">
                <div class="profit-subtitle">盈利 Top5</div>
                <div class="page-table-wrapper">
                  <AppTable :data="rank?.top ?? []" class="page-table" border>
                    <template #empty>
                      <el-empty v-if="rankError" description="排行加载失败">
                        <el-button type="primary" @click="loadRank">重试</el-button>
                      </el-empty>
                      <el-empty v-else description="暂无盈利趟次" />
                    </template>
                    <el-table-column type="index" label="排名" width="56" align="center" />
                    <el-table-column label="趟次ID" min-width="168" align="center">
                      <template #default="{ row }">
                        <el-button
                          type="primary"
                          link
                          class="page-cell-nowrap"
                          @click="goAllocation(row.taskId)"
                        >
                          {{ row.taskId }}
                        </el-button>
                        <div class="page-text-sub page-cell-nowrap">{{ row.month || "-" }}</div>
                      </template>
                    </el-table-column>
                    <el-table-column label="收入(元)" width="100" align="center">
                      <template #default="{ row }">{{ money(row.income) }}</template>
                    </el-table-column>
                    <el-table-column label="成本(元)" width="100" align="center">
                      <template #default="{ row }">{{ money(row.cost) }}</template>
                    </el-table-column>
                    <el-table-column label="毛利(元)" width="100" align="center">
                      <template #default="{ row }">
                        <span :class="profitClass(row.profit)">{{ money(row.profit) }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="毛利率" width="96" align="center">
                      <template #default="{ row }">
                        <span :class="profitClass(row.profit)">{{ row.marginRate || "-" }}</span>
                      </template>
                    </el-table-column>
                  </AppTable>
                </div>
              </el-col>
              <el-col :xs="24" :xl="12">
                <div class="profit-subtitle">亏损 Bottom5</div>
                <div class="page-table-wrapper">
                  <AppTable :data="rank?.bottom ?? []" class="page-table" border>
                    <template #empty>
                      <el-empty v-if="rankError" description="排行加载失败">
                        <el-button type="primary" @click="loadRank">重试</el-button>
                      </el-empty>
                      <el-empty v-else description="暂无亏损趟次" />
                    </template>
                    <el-table-column type="index" label="排名" width="56" align="center" />
                    <el-table-column label="趟次ID" min-width="168" align="center">
                      <template #default="{ row }">
                        <el-button
                          type="primary"
                          link
                          class="page-cell-nowrap"
                          @click="goAllocation(row.taskId)"
                        >
                          {{ row.taskId }}
                        </el-button>
                        <div class="page-text-sub page-cell-nowrap">{{ row.month || "-" }}</div>
                      </template>
                    </el-table-column>
                    <el-table-column label="收入(元)" width="100" align="center">
                      <template #default="{ row }">{{ money(row.income) }}</template>
                    </el-table-column>
                    <el-table-column label="成本(元)" width="100" align="center">
                      <template #default="{ row }">{{ money(row.cost) }}</template>
                    </el-table-column>
                    <el-table-column label="毛利(元)" width="100" align="center">
                      <template #default="{ row }">
                        <span :class="profitClass(row.profit)">{{ money(row.profit) }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="毛利率" width="96" align="center">
                      <template #default="{ row }">
                        <span :class="profitClass(row.profit)">{{ row.marginRate || "-" }}</span>
                      </template>
                    </el-table-column>
                  </AppTable>
                </div>
              </el-col>
            </el-row>
          </div>
        </el-tab-pane>

        <!-- ===================== 趟次利润 ===================== -->
        <el-tab-pane label="趟次利润" name="task">
          <div class="profit-pane">
            <div class="page-toolbar">
              <div class="page-toolbar__left">
                <el-form inline @submit.prevent>
                  <el-form-item label="趟次ID">
                    <el-input
                      v-model="taskIdInput"
                      class="field-w260"
                      placeholder="运输趟次主键（work_task_transport）"
                      clearable
                      @keyup.enter="loadTaskProfit"
                    />
                  </el-form-item>
                  <el-form-item>
                    <el-button type="primary" :loading="taskLoading" @click="loadTaskProfit">查询</el-button>
                  </el-form-item>
                </el-form>
              </div>
              <div class="page-toolbar__right">
                <el-button :disabled="!taskProfit" @click="goAllocation(taskProfit?.taskId)">
                  打开分摊工作台
                </el-button>
              </div>
            </div>

            <div v-loading="taskLoading">
              <template v-if="taskProfit">
                <el-descriptions :column="3" border>
                  <el-descriptions-item label="趟次ID">{{ taskProfit.taskId }}</el-descriptions-item>
                  <el-descriptions-item label="关联订单数">{{ taskProfit.orderCount ?? "-" }}</el-descriptions-item>
                  <el-descriptions-item label="毛利率">{{ taskProfit.marginRate || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="趟收入(元)">{{ money(taskProfit.income) }}</el-descriptions-item>
                  <el-descriptions-item label="趟成本(元)">{{ money(taskProfit.cost) }}</el-descriptions-item>
                  <el-descriptions-item label="趟毛利(元)">
                    <span :class="profitClass(taskProfit.profit)">{{ money(taskProfit.profit) }}</span>
                  </el-descriptions-item>
                </el-descriptions>

                <div class="profit-subtitle">趟成本明细（work_task_cost）</div>
                <div class="page-table-wrapper">
                  <AppTable :data="taskProfit.costItems ?? []" class="page-table" border>
                    <template #empty>
                      <el-empty description="该趟次暂无成本录入，成本合计按 0 计算" />
                    </template>
                    <el-table-column label="成本类型" width="110" align="center">
                      <template #default="{ row }">{{ costTypeLabel(row.costType) }}</template>
                    </el-table-column>
                    <el-table-column label="金额(元)" width="140" align="center">
                      <template #default="{ row }">{{ money(row.amount) }}</template>
                    </el-table-column>
                    <el-table-column prop="occurTime" label="发生时间" min-width="170" align="center" show-overflow-tooltip>
                      <template #default="{ row }">{{ row.occurTime || "-" }}</template>
                    </el-table-column>
                    <el-table-column prop="operator" label="录入人" width="120" align="center" show-overflow-tooltip>
                      <template #default="{ row }">{{ row.operator || "-" }}</template>
                    </el-table-column>
                    <el-table-column prop="remark" label="备注" min-width="180" align="center" show-overflow-tooltip>
                      <template #default="{ row }">{{ row.remark || "-" }}</template>
                    </el-table-column>
                  </AppTable>
                </div>
              </template>
              <el-empty v-else-if="taskError" description="趟次利润加载失败">
                <el-button type="primary" @click="loadTaskProfit">重试</el-button>
              </el-empty>
              <el-empty v-else description="输入趟次ID后查询单趟收入、成本、毛利与成本明细" />
            </div>
          </div>
        </el-tab-pane>

        <!-- ===================== 订单利润 ===================== -->
        <el-tab-pane label="订单利润" name="order">
          <div class="profit-pane">
            <div class="page-toolbar">
              <div class="page-toolbar__left">
                <el-form inline @submit.prevent>
                  <el-form-item label="订单ID">
                    <el-input
                      v-model="orderIdInput"
                      class="field-w260"
                      placeholder="运输订单主键（work_transport_order）"
                      clearable
                      @keyup.enter="loadOrderProfit"
                    />
                  </el-form-item>
                  <el-form-item>
                    <el-button type="primary" :loading="orderLoading" @click="loadOrderProfit">查询</el-button>
                  </el-form-item>
                </el-form>
              </div>
            </div>

            <div v-loading="orderLoading">
              <template v-if="orderProfit">
                <el-alert
                  v-if="orderProfit.allocationDegraded === 1"
                  type="warning"
                  :closable="false"
                  show-icon
                  :title="`本订单分摊发生降级：${orderProfit.allocationDegradeReason || '权重数据缺失，已按均摊计算'}`"
                />
                <el-alert
                  v-else-if="orderProfit.allocationPersisted === false"
                  type="info"
                  :closable="false"
                  show-icon
                  title="当前订单成本为实时均摊结果，尚未生成分摊批次落库；请到「趟次成本分摊」工作台重算并保存。"
                />
                <el-descriptions :column="3" border>
                  <el-descriptions-item label="订单ID">{{ orderProfit.orderId }}</el-descriptions-item>
                  <el-descriptions-item label="所属趟次">{{ orderProfit.taskTransportId || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="毛利率">{{ orderProfit.marginRate || "-" }}</el-descriptions-item>
                  <el-descriptions-item label="订单收入(元)">{{ money(orderProfit.income) }}</el-descriptions-item>
                  <el-descriptions-item label="分摊成本(元)">{{ money(orderProfit.cost) }}</el-descriptions-item>
                  <el-descriptions-item label="订单毛利(元)">
                    <span :class="profitClass(orderProfit.profit)">{{ money(orderProfit.profit) }}</span>
                  </el-descriptions-item>
                  <el-descriptions-item label="分摊策略">
                    {{ strategyLabel(orderProfit.allocationStrategy) }}
                  </el-descriptions-item>
                  <el-descriptions-item label="分摊批次">{{ orderProfit.allocationBatchNo || "未持久化" }}</el-descriptions-item>
                  <el-descriptions-item label="持久化状态">
                    <el-tag :type="orderProfit.allocationPersisted ? 'success' : 'info'" effect="plain">
                      {{ orderProfit.allocationPersisted ? "已落库" : "实时计算" }}
                    </el-tag>
                  </el-descriptions-item>
                  <el-descriptions-item label="分摊口径说明" :span="3">
                    {{ orderProfit.allocation || "暂无说明" }}
                  </el-descriptions-item>
                </el-descriptions>

                <div class="profit-subtitle">订单跨趟分摊明细</div>
                <div class="page-table-wrapper">
                  <AppTable :data="orderAllocations" class="page-table" border>
                    <template #empty>
                      <el-empty description="该订单暂无分摊批次明细" />
                    </template>
                    <el-table-column label="趟次ID" min-width="150" align="center">
                      <template #default="{ row }">
                        <span class="page-cell-nowrap">{{ row.taskTransportId || "-" }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="策略/比例" width="112" align="center">
                      <template #default="{ row }">
                        <div class="basis-cell">
                          <span>{{ strategyLabel(row.strategy) }}</span>
                          <span class="page-text-sub page-cell-nowrap">{{ ratioText(row.shareRatio) }}</span>
                        </div>
                      </template>
                    </el-table-column>
                    <el-table-column label="分摊金额(元)" width="118" align="center">
                      <template #default="{ row }">{{ money(row.shareAmount) }}</template>
                    </el-table-column>
                    <el-table-column label="权重依据" width="120" align="center">
                      <template #default="{ row }">
                        <div class="basis-cell">
                          <span>{{ basisView(row).main }}</span>
                          <span v-if="basisView(row).sub" class="page-text-sub page-cell-nowrap">
                            {{ basisView(row).sub }}
                          </span>
                        </div>
                      </template>
                    </el-table-column>
                    <el-table-column label="批次号" min-width="166" align="center">
                      <template #default="{ row }">
                        <span class="page-cell-nowrap">{{ row.batchNo }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="降级" width="104" align="center">
                      <template #default="{ row }">
                        <el-tooltip
                          v-if="row.degraded === 1"
                          :content="row.degradeReason || '权重数据缺失，已降级均摊'"
                          placement="top"
                        >
                          <el-tag type="warning" effect="plain">已降级</el-tag>
                        </el-tooltip>
                        <el-tag v-else type="success" effect="plain">正常</el-tag>
                      </template>
                    </el-table-column>
                  </AppTable>
                </div>
              </template>
              <el-empty v-else-if="orderError" description="订单利润加载失败">
                <el-button type="primary" @click="loadOrderProfit">重试</el-button>
              </el-empty>
              <el-empty v-else description="输入订单ID后查询订单收入、分摊成本、毛利与跨趟分摊明细" />
            </div>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import ProfitAPI, {
  STRATEGY_LABELS,
  TASK_COST_TYPE_LABELS,
  type AllocationItem,
  type MonthProfit,
  type OrderProfit,
  type ProfitRanking,
  type TaskProfit,
} from "@/api/profit";
import { formatAmount } from "@/utils/format";

defineOptions({ name: "FinanceProfitOverview" });

/**
 * 成本利润总览（C26 前端 · 页面一）
 * 四个页签：月度汇总（近 200 趟）/ 利润排行 Top5+Bottom5 / 单趟利润 / 单订单利润。
 * 口径与后端 ProfitServiceImpl 对齐：毛利不建表、不写结算、不触发资金；
 * 金额单位均为元，后端 BigDecimal 序列化为 number/string，展示统一走 formatAmount。
 */

const router = useRouter();
const activeTab = ref<"month" | "rank" | "task" | "order">("month");
const loaded = ref<Record<string, boolean>>({ month: false, rank: false, task: false, order: false });

function money(value: number | string | null | undefined): string {
  return formatAmount(value);
}

function ratioText(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "-";
  const num = Number(value);
  if (!Number.isFinite(num)) return "-";
  return `${(num * 100).toFixed(2)}%`;
}

function basisText(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "-";
  return formatAmount(value);
}

/** 权重依据列：EQUAL 分母是订单数；RATIO 分母是比例合计；指标策略展示权重值/合计 */
function trimNumber(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "-";
  const num = Number(value);
  if (!Number.isFinite(num)) return String(value);
  return String(num);
}

function basisView(row: AllocationItem): { main: string; sub: string } {
  if (row.strategy === "EQUAL") {
    const count = trimNumber(row.basisTotal);
    return { main: "按订单均分", sub: count === "-" ? "" : `共 ${count} 单` };
  }
  if (row.strategy === "RATIO") {
    return {
      main: "人工比例",
      sub:
        row.basisTotal === null || row.basisTotal === undefined || row.basisTotal === ""
          ? "按配置比例"
          : `合计 ${ratioText(row.basisTotal)}`,
    };
  }
  return {
    main: basisText(row.basisValue),
    sub:
      row.basisTotal === null || row.basisTotal === undefined || row.basisTotal === ""
        ? ""
        : `合计 ${basisText(row.basisTotal)}`,
  };
}

function strategyLabel(code?: string | null): string {
  if (!code) return "-";
  return STRATEGY_LABELS[code] || code;
}

function costTypeLabel(code?: string | null): string {
  if (!code) return "其他";
  return TASK_COST_TYPE_LABELS[code] || code;
}

function profitClass(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "";
  const num = Number(value);
  if (!Number.isFinite(num) || num === 0) return "";
  return num < 0 ? "profit-negative" : "profit-positive";
}

/* ---------------- 月度汇总 ---------------- */
const monthLoading = ref(false);
const monthError = ref(false);
const monthRows = ref<MonthProfit[]>([]);

const monthTotal = computed(() => {
  const rows = monthRows.value;
  const income = rows.reduce((sum, r) => sum + Number(r.income || 0), 0);
  const cost = rows.reduce((sum, r) => sum + Number(r.cost || 0), 0);
  const profit = income - cost;
  const tripCount = rows.reduce((sum, r) => sum + Number(r.tripCount || 0), 0);
  const marginRate = income > 0 ? `${((profit / income) * 100).toFixed(2)}%` : "-";
  return { income, cost, profit, tripCount, marginRate };
});

async function loadMonth() {
  monthLoading.value = true;
  monthError.value = false;
  try {
    monthRows.value = (await ProfitAPI.summary()) ?? [];
    loaded.value.month = true;
  } catch {
    monthError.value = true;
    monthRows.value = [];
  } finally {
    monthLoading.value = false;
  }
}

/* ---------------- 利润排行 ---------------- */
const rankLoading = ref(false);
const rankError = ref(false);
const rank = ref<ProfitRanking | null>(null);

async function loadRank() {
  rankLoading.value = true;
  rankError.value = false;
  try {
    rank.value = await ProfitAPI.ranking();
    loaded.value.rank = true;
  } catch {
    rankError.value = true;
    rank.value = null;
  } finally {
    rankLoading.value = false;
  }
}

/* ---------------- 趟次利润 ---------------- */
const taskIdInput = ref("");
const taskLoading = ref(false);
const taskError = ref(false);
const taskProfit = ref<TaskProfit | null>(null);

async function loadTaskProfit() {
  const taskId = taskIdInput.value.trim();
  if (!taskId) {
    ElMessage.warning("请输入趟次ID");
    return;
  }
  taskLoading.value = true;
  taskError.value = false;
  try {
    taskProfit.value = await ProfitAPI.taskProfit(taskId);
    loaded.value.task = true;
  } catch {
    taskError.value = true;
    taskProfit.value = null;
  } finally {
    taskLoading.value = false;
  }
}

/* ---------------- 订单利润 ---------------- */
const orderIdInput = ref("");
const orderLoading = ref(false);
const orderError = ref(false);
const orderProfit = ref<OrderProfit | null>(null);
const orderAllocations = ref<AllocationItem[]>([]);

async function loadOrderProfit() {
  const orderId = orderIdInput.value.trim();
  if (!orderId) {
    ElMessage.warning("请输入订单ID");
    return;
  }
  orderLoading.value = true;
  orderError.value = false;
  try {
    const [profit, allocations] = await Promise.all([
      ProfitAPI.orderProfit(orderId),
      ProfitAPI.orderAllocation(orderId).catch(() => [] as AllocationItem[]),
    ]);
    orderProfit.value = profit;
    orderAllocations.value = allocations ?? [];
    loaded.value.order = true;
  } catch {
    orderError.value = true;
    orderProfit.value = null;
    orderAllocations.value = [];
  } finally {
    orderLoading.value = false;
  }
}

/* ---------------- 跨页跳转 / 页签懒加载 ---------------- */
function goAllocation(taskId?: string | null) {
  if (!taskId) return;
  router.push({ path: "/finance-profit-allocation", query: { taskId: String(taskId) } });
}

function handleTabChange(name: string | number) {
  const key = String(name);
  if (loaded.value[key]) return;
  if (key === "rank") loadRank();
  if (key === "task") loadTaskProfit();
  if (key === "order") loadOrderProfit();
}

onMounted(loadMonth);
</script>

<style lang="scss" scoped>
.profit-pane {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.profit-cards {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
}

.profit-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);

  &__label {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  &__value {
    font-size: var(--font-title);
    font-weight: var(--font-weight-semibold);
    font-variant-numeric: tabular-nums;
    color: var(--text-title);
  }
}

.profit-subtitle {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.profit-rank-row {
  row-gap: var(--space-3);
}

.basis-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-1);
}

.profit-note {
  margin: 0;
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.profit-positive {
  color: var(--state-success);
}

.profit-negative {
  color: var(--state-danger);
}

@media (max-width: 1279px) {
  .profit-cards {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
