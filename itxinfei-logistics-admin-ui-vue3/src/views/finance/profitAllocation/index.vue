<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- ===================== 查询工具条 ===================== -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form inline @submit.prevent>
            <el-form-item label="趟次ID">
              <el-input
                v-model="taskIdInput"
                class="field-w260"
                placeholder="运输趟次主键（work_task_transport）"
                clearable
                @keyup.enter="loadTask()"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="loadTask()">查询</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:profit:config'" :disabled="!currentTaskId" @click="openConfig">
            策略配置
          </el-button>
          <el-button
            v-hasPerm="'finance:profit:allocate'"
            type="primary"
            :disabled="!currentTaskId"
            @click="openRecalc"
          >
            重算分摊
          </el-button>
        </div>
      </div>

      <!-- ===================== 未查询引导 ===================== -->
      <el-empty v-if="!queried && !loading" description="输入运输趟次ID，查询或重算 C26 成本分摊批次" />

      <!-- ===================== 结果区 ===================== -->
      <div v-else v-loading="loading" class="alloc-pane">
        <el-alert
          v-if="loadError"
          type="error"
          :closable="false"
          show-icon
          title="分摊数据加载失败"
          description="请确认趟次ID正确且该趟次存在关联订单与成本数据。"
        >
          <el-button type="primary" size="small" @click="loadTask()">重试</el-button>
        </el-alert>

        <template v-else>
          <div class="alloc-cards">
            <div class="alloc-card">
              <span class="alloc-card__label">趟成本合计(元)</span>
              <span class="alloc-card__value">{{ money(totalCost) }}</span>
            </div>
            <div class="alloc-card">
              <span class="alloc-card__label">分摊订单数</span>
              <span class="alloc-card__value">{{ orderCount }}</span>
            </div>
            <div class="alloc-card">
              <span class="alloc-card__label">已分摊合计(元)</span>
              <span class="alloc-card__value">{{ money(allocatedSum) }}</span>
            </div>
            <div class="alloc-card">
              <span class="alloc-card__label">尾差(元)</span>
              <span class="alloc-card__value" :class="diffClass">{{ money(diffAmount) }}</span>
            </div>
            <div class="alloc-card">
              <span class="alloc-card__label">当前策略</span>
              <span class="alloc-card__value alloc-card__value--text">
                {{ strategyLabel(currentStrategy) }}
              </span>
            </div>
            <div class="alloc-card">
              <span class="alloc-card__label">最新批次号</span>
              <span class="alloc-card__value alloc-card__value--batch" :title="batchNo">{{ batchNo }}</span>
            </div>
          </div>

          <el-alert
            v-if="hasDegraded"
            type="warning"
            :closable="false"
            show-icon
            :title="`本批次发生策略降级：${degradeReason || '权重数据缺失，已按均摊计算'}`"
          />
          <el-alert
            v-else-if="items.length > 0"
            type="success"
            :closable="false"
            show-icon
            title="本批次分摊未降级；最大余数法按分吸收尾差，同趟各订单分摊金额合计等于趟成本。"
          />

          <div class="page-table-wrapper">
            <AppTable :data="items" class="page-table" border>
              <template #empty>
                <el-empty description="该趟次尚未生成分摊批次">
                  <el-button
                    v-hasPerm="'finance:profit:allocate'"
                    type="primary"
                    :loading="recalcLoading"
                    @click="openRecalc"
                  >
                    按策略重算分摊
                  </el-button>
                </el-empty>
              </template>
              <el-table-column label="订单 / 运单" min-width="176" align="center">
                <template #default="{ row }">
                  <el-button
                    type="primary"
                    link
                    class="page-cell-nowrap"
                    @click="openOrderDrawer(row.orderId)"
                  >
                    {{ row.orderId }}
                  </el-button>
                  <div v-if="row.transportOrderId" class="page-text-sub page-cell-nowrap">
                    {{ row.transportOrderId }}
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="分摊策略" width="92" align="center">
                <template #default="{ row }">{{ strategyLabel(row.strategy) }}</template>
              </el-table-column>
              <el-table-column label="分摊比例" width="88" align="center">
                <template #default="{ row }">{{ ratioText(row.shareRatio) }}</template>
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
              <el-table-column label="降级标记" width="104" align="center">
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
              <el-table-column label="操作" width="92" align="center">
                <template #default="{ row }">
                  <el-button type="primary" link @click="openOrderDrawer(row.orderId)">订单详情</el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <p class="alloc-note">
            重算采用「软删旧批次 + 插入新批次」幂等覆盖，不重复累加；分摊仅做趟成本向订单的内部归集，不生成结算单、不触发资金。
          </p>
        </template>
      </div>

      <!-- ===================== 重算对话框 ===================== -->
      <el-dialog v-model="recalcVisible" title="重算趟次成本分摊" width="520px" append-to-body>
        <el-form label-width="92px">
          <el-form-item label="趟次ID">
            <span class="alloc-dialog-id">{{ currentTaskId }}</span>
          </el-form-item>
          <el-form-item label="分摊策略">
            <el-select v-model="recalcStrategy" class="field-w260" placeholder="按已保存策略执行">
              <el-option label="按已保存策略（无配置则均摊）" value="" />
              <el-option
                v-for="opt in strategyOptions"
                :key="opt.value"
                :label="opt.label"
                :value="opt.value"
              />
            </el-select>
          </el-form-item>
          <el-alert
            :type="recalcEffectiveStrategy === 'RATIO' ? 'warning' : 'info'"
            :closable="false"
            show-icon
            :title="strategyHint(recalcEffectiveStrategy)"
          />
          <el-alert
            v-if="isMetricStrategy(recalcEffectiveStrategy)"
            class="alloc-dialog-alert"
            type="warning"
            :closable="false"
            show-icon
            title="订单级里程/时长/重量/体积数据当前未采集，本次重算将自动降级为均摊，并在批次与明细上标注原因。"
          />
          <el-alert
            v-else-if="recalcEffectiveStrategy === 'RATIO'"
            class="alloc-dialog-alert"
            type="warning"
            :closable="false"
            show-icon
            title="需先在「策略配置 → 本趟配置」中为趟内全部订单保存合计 100% 的人工比例；缺失或合计偏差超 0.1 个百分点将降级均摊。"
          />
        </el-form>
        <template #footer>
          <el-button @click="recalcVisible = false">取消</el-button>
          <el-button type="primary" :loading="recalcLoading" @click="confirmRecalc">确认重算</el-button>
        </template>
      </el-dialog>

      <!-- ===================== 配置对话框 ===================== -->
      <el-dialog v-model="configVisible" title="分摊策略与人工比例配置" width="780px" append-to-body>
        <el-tabs v-model="configTab">
          <!-- 本趟配置 -->
          <el-tab-pane label="本趟配置" name="task">
            <el-form label-width="92px" v-loading="configLoading">
              <el-form-item label="趟次ID">
                <span class="alloc-dialog-id">{{ currentTaskId }}</span>
              </el-form-item>
              <el-form-item label="分摊策略">
                <el-select v-model="taskConfig.strategy" class="field-w260">
                  <el-option
                    v-for="opt in strategyOptions"
                    :key="opt.value"
                    :label="opt.label"
                    :value="opt.value"
                  />
                </el-select>
              </el-form-item>
              <el-form-item>
                <el-alert
                  :type="taskConfig.strategy === 'RATIO' ? 'warning' : 'info'"
                  :closable="false"
                  show-icon
                  :title="strategyHint(taskConfig.strategy)"
                />
              </el-form-item>

              <template v-if="taskConfig.strategy === 'RATIO'">
                <el-form-item label="人工比例">
                  <div class="ratio-editor">
                    <div class="ratio-editor__head">
                      <span>订单ID</span>
                      <span>比例(%)</span>
                      <span>操作</span>
                    </div>
                    <div v-for="(row, idx) in taskConfig.ratios" :key="idx" class="ratio-editor__row">
                      <el-input v-model="row.orderId" class="field-w260" placeholder="订单ID（雪花数字）" clearable />
                      <el-input-number
                        v-model="row.percent"
                        class="field-w140"
                        :min="0"
                        :max="100"
                        :precision="2"
                        :controls="false"
                        placeholder="如 30.00"
                      />
                      <el-button type="danger" link @click="removeRatioRow(idx)">删除</el-button>
                    </div>
                    <div class="ratio-editor__foot">
                      <el-button @click="addRatioRow">添加订单</el-button>
                      <span class="ratio-editor__sum" :class="ratioSumClass">
                        合计 {{ ratioSumText }}（需等于 100.00%，容差 0.10 个百分点）
                      </span>
                    </div>
                    <p class="alloc-note">
                      比例按订单维度配置；保存后需在「重算分摊」中选择人工比例（或按已保存策略）执行，新批次才会生效。
                    </p>
                  </div>
                </el-form-item>
              </template>

              <el-form-item label="备注">
                <el-input
                  v-model="taskConfig.remark"
                  type="textarea"
                  :rows="2"
                  maxlength="200"
                  show-word-limit
                  placeholder="可选：配置原因、审批依据等"
                />
              </el-form-item>
            </el-form>
          </el-tab-pane>

          <!-- 租户默认 -->
          <el-tab-pane label="租户默认策略" name="global">
            <el-form label-width="92px" v-loading="configLoading">
              <el-alert
                type="info"
                :closable="false"
                show-icon
                title="未配置本趟策略的趟次按租户默认策略执行；人工比例（RATIO）必须配置到具体趟次，不能作为全局默认。"
              />
              <el-form-item label="默认策略" class="alloc-dialog-alert">
                <el-select v-model="globalConfig.strategy" class="field-w260">
                  <el-option
                    v-for="opt in globalStrategyOptions"
                    :key="opt.value"
                    :label="opt.label"
                    :value="opt.value"
                  />
                </el-select>
              </el-form-item>
              <el-form-item label="备注">
                <el-input
                  v-model="globalConfig.remark"
                  type="textarea"
                  :rows="2"
                  maxlength="200"
                  show-word-limit
                  placeholder="可选：默认策略说明"
                />
              </el-form-item>
            </el-form>
          </el-tab-pane>
        </el-tabs>

        <template #footer>
          <el-button @click="configVisible = false">取消</el-button>
          <el-button type="primary" :loading="configSaving" @click="saveCurrentConfig">保存配置</el-button>
        </template>
      </el-dialog>

      <!-- ===================== 订单详情抽屉 ===================== -->
      <el-drawer v-model="drawerVisible" title="订单分摊详情" size="min(600px, 94%)" append-to-body>
        <div v-loading="drawerLoading" class="drawer-pane">
          <template v-if="drawerProfit">
            <el-descriptions :column="drawerColumn" border>
              <el-descriptions-item label="订单ID">{{ drawerProfit.orderId }}</el-descriptions-item>
              <el-descriptions-item label="所属趟次">{{ drawerProfit.taskTransportId || "-" }}</el-descriptions-item>
              <el-descriptions-item label="订单收入(元)">{{ money(drawerProfit.income) }}</el-descriptions-item>
              <el-descriptions-item label="分摊成本(元)">{{ money(drawerProfit.cost) }}</el-descriptions-item>
              <el-descriptions-item label="订单毛利(元)">
                <span :class="profitClass(drawerProfit.profit)">{{ money(drawerProfit.profit) }}</span>
              </el-descriptions-item>
              <el-descriptions-item label="毛利率">{{ drawerProfit.marginRate || "-" }}</el-descriptions-item>
              <el-descriptions-item label="分摊策略">{{ strategyLabel(drawerProfit.allocationStrategy) }}</el-descriptions-item>
              <el-descriptions-item label="批次号">{{ drawerProfit.allocationBatchNo || "未持久化" }}</el-descriptions-item>
              <el-descriptions-item label="降级原因" :span="2">
                {{ drawerProfit.allocationDegradeReason || "无" }}
              </el-descriptions-item>
            </el-descriptions>

            <div class="profit-subtitle">跨趟分摊明细</div>
            <div class="page-table-wrapper">
              <AppTable :data="drawerAllocations" class="page-table" border>
                <template #empty>
                  <el-empty description="该订单暂无分摊批次" />
                </template>
                <el-table-column label="趟次ID" min-width="140" align="center">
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
                <el-table-column label="金额(元)" width="108" align="center">
                  <template #default="{ row }">{{ money(row.shareAmount) }}</template>
                </el-table-column>
                <el-table-column label="批次号" min-width="160" align="center">
                  <template #default="{ row }">
                    <span class="page-cell-nowrap">{{ row.batchNo }}</span>
                  </template>
                </el-table-column>
              </AppTable>
            </div>
          </template>
          <el-empty v-else-if="!drawerLoading" description="未查询到该订单利润数据" />
        </div>
      </el-drawer>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import { useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import ProfitAPI, {
  AllocationStrategy,
  STRATEGY_HINTS,
  STRATEGY_LABELS,
  type AllocationItem,
  type OrderProfit,
  type ShareConfig,
  type TaskProfit,
} from "@/api/profit";
import { formatAmount } from "@/utils/format";

defineOptions({ name: "FinanceProfitAllocation" });

/**
 * 趟次成本分摊工作台（C26 前端 · 页面二）
 * 流程：输入趟次 → 查批次/趟利润/配置 → 重算（六策略，缺权重自动降级均摊）
 *      → 本趟 RATIO 人工比例配置 / 租户默认策略配置 → 订单维度抽屉钻取。
 * 边界：只做内部成本归集与配置，不写结算单、不触发资金；不做月结与指标采集。
 */

const route = useRoute();

const strategyOptions = Object.values(AllocationStrategy).map((value) => ({
  value,
  label: STRATEGY_LABELS[value],
}));

/** 租户默认不允许 RATIO（后端 saveConfig 同样拒绝） */
const globalStrategyOptions = strategyOptions.filter((opt) => opt.value !== AllocationStrategy.RATIO);

function money(value: number | string | null | undefined): string {
  return formatAmount(value);
}

function strategyLabel(code?: string | null): string {
  if (!code) return "-";
  return STRATEGY_LABELS[code] || code;
}

function strategyHint(code?: string | null): string {
  if (!code) return STRATEGY_HINTS[AllocationStrategy.EQUAL];
  return STRATEGY_HINTS[code] || STRATEGY_HINTS[AllocationStrategy.EQUAL];
}

function isMetricStrategy(code?: string | null): boolean {
  return (
    code === AllocationStrategy.MILEAGE ||
    code === AllocationStrategy.DURATION ||
    code === AllocationStrategy.WEIGHT ||
    code === AllocationStrategy.VOLUME
  );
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
  if (row.strategy === AllocationStrategy.EQUAL) {
    const count = trimNumber(row.basisTotal);
    return { main: "按订单均分", sub: count === "-" ? "" : `共 ${count} 单` };
  }
  if (row.strategy === AllocationStrategy.RATIO) {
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

function profitClass(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === "") return "";
  const num = Number(value);
  if (!Number.isFinite(num) || num === 0) return "";
  return num < 0 ? "alloc-negative" : "alloc-positive";
}

/* ---------------- 查询 ---------------- */
const taskIdInput = ref("");
const currentTaskId = ref<string | null>(null);
const queried = ref(false);
const loading = ref(false);
const loadError = ref(false);
const items = ref<AllocationItem[]>([]);
const taskProfit = ref<TaskProfit | null>(null);
const configs = ref<ShareConfig[]>([]);

const taskHeadConfig = computed(() =>
  configs.value.find((c) => c.taskTransportId != null && c.orderId == null),
);
const globalHeadConfig = computed(() =>
  configs.value.find((c) => c.taskTransportId == null && c.orderId == null),
);

const totalCost = computed(() => {
  if (taskProfit.value?.cost !== null && taskProfit.value?.cost !== undefined) {
    return Number(taskProfit.value.cost);
  }
  return allocatedSum.value;
});

const allocatedSum = computed(() =>
  items.value.reduce((sum, row) => sum + Number(row.shareAmount || 0), 0),
);

const diffAmount = computed(() => {
  if (items.value.length === 0) return null;
  return Number((totalCost.value - allocatedSum.value).toFixed(2));
});

const orderCount = computed(() => new Set(items.value.map((r) => String(r.orderId))).size);
const batchNo = computed(() => items.value[0]?.batchNo || "未生成");
const currentStrategy = computed(
  () => items.value[0]?.strategy || taskHeadConfig.value?.strategy || AllocationStrategy.EQUAL,
);
const hasDegraded = computed(() => items.value.some((r) => r.degraded === 1));
const degradeReason = computed(() => items.value.find((r) => r.degraded === 1)?.degradeReason || "");

const diffClass = computed(() => {
  if (diffAmount.value === null) return "";
  return Math.abs(diffAmount.value) > 0.005 ? "alloc-negative" : "alloc-positive";
});

async function loadTask(rawId?: string) {
  const taskId = (rawId ?? taskIdInput.value).trim();
  if (!taskId) {
    ElMessage.warning("请输入趟次ID");
    return;
  }
  taskIdInput.value = taskId;
  currentTaskId.value = taskId;
  queried.value = true;
  loading.value = true;
  loadError.value = false;
  try {
    const allocations = await ProfitAPI.taskAllocation(taskId);
    items.value = allocations ?? [];
    const [profit, configRows] = await Promise.all([
      ProfitAPI.taskProfit(taskId).catch(() => null),
      ProfitAPI.listShareConfig(taskId).catch(() => [] as ShareConfig[]),
    ]);
    taskProfit.value = profit;
    configs.value = configRows ?? [];
  } catch {
    loadError.value = true;
    items.value = [];
    taskProfit.value = null;
    configs.value = [];
  } finally {
    loading.value = false;
  }
}

/* ---------------- 重算 ---------------- */
const recalcVisible = ref(false);
const recalcLoading = ref(false);
const recalcStrategy = ref<string>("");

const recalcEffectiveStrategy = computed(
  () =>
    recalcStrategy.value ||
    taskHeadConfig.value?.strategy ||
    AllocationStrategy.EQUAL,
);

function openRecalc() {
  if (!currentTaskId.value) return;
  recalcStrategy.value = "";
  recalcVisible.value = true;
}

async function confirmRecalc() {
  if (!currentTaskId.value) return;
  recalcLoading.value = true;
  try {
    const result = await ProfitAPI.allocateTask(
      currentTaskId.value,
      recalcStrategy.value || undefined,
    );
    if (result.degraded) {
      ElMessage.warning(`已重算但发生降级：${result.degradeReason || "权重缺失，按均摊执行"}`);
    } else {
      ElMessage.success(
        `重算完成：批次 ${result.batchNo}，${result.orderCount} 单，合计 ${money(result.allocatedSum)} 元`,
      );
    }
    recalcVisible.value = false;
    await loadTask(currentTaskId.value);
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    recalcLoading.value = false;
  }
}

/* ---------------- 配置 ---------------- */
interface RatioRow {
  orderId: string;
  percent: number | undefined;
}

const configVisible = ref(false);
const configTab = ref<"task" | "global">("task");
const configLoading = ref(false);
const configSaving = ref(false);
const taskConfig = ref<{ strategy: string; remark: string; ratios: RatioRow[] }>({
  strategy: AllocationStrategy.EQUAL,
  remark: "",
  ratios: [],
});
const globalConfig = ref<{ strategy: string; remark: string }>({
  strategy: AllocationStrategy.EQUAL,
  remark: "",
});

const ratioSum = computed(() =>
  taskConfig.value.ratios.reduce((sum, row) => sum + (Number(row.percent) || 0), 0),
);
const ratioSumText = computed(() => ratioSum.value.toFixed(2));
const ratioSumClass = computed(() =>
  Math.abs(ratioSum.value - 100) <= 0.1 ? "ratio-editor__sum--ok" : "ratio-editor__sum--bad",
);

function addRatioRow() {
  taskConfig.value.ratios.push({ orderId: "", percent: undefined });
}

function removeRatioRow(index: number) {
  taskConfig.value.ratios.splice(index, 1);
}

function openConfig() {
  if (!currentTaskId.value) return;
  configTab.value = "task";
  configVisible.value = true;
  configLoading.value = true;
  try {
    const head = taskHeadConfig.value;
    const details = configs.value.filter((c) => c.taskTransportId != null && c.orderId != null);
    taskConfig.value.strategy = head?.strategy || AllocationStrategy.EQUAL;
    taskConfig.value.remark = head?.remark || "";
    if (details.length > 0) {
      taskConfig.value.ratios = details.map((d) => ({
        orderId: String(d.orderId ?? ""),
        percent: Number(d.shareRatio || 0) * 100,
      }));
    } else {
      // 无已保存明细时，用当前批次订单带出占位比例，减少手工录入
      taskConfig.value.ratios = items.value.map((it) => ({
        orderId: String(it.orderId),
        percent: Number(it.shareRatio || 0) * 100,
      }));
    }
    globalConfig.value.strategy = globalHeadConfig.value?.strategy || AllocationStrategy.EQUAL;
    globalConfig.value.remark = globalHeadConfig.value?.remark || "";
  } finally {
    configLoading.value = false;
  }
}

function validateRatios(): string | null {
  const rows = taskConfig.value.ratios;
  if (rows.length === 0) return "请至少添加一个订单的人工比例";
  const seen = new Set<string>();
  for (const row of rows) {
    const orderId = row.orderId.trim();
    if (!/^\d+$/.test(orderId)) return "存在非法订单ID（应为纯数字）";
    if (seen.has(orderId)) return `订单 ${orderId} 比例重复`;
    seen.add(orderId);
    if (row.percent === undefined || !Number.isFinite(Number(row.percent))) {
      return `订单 ${orderId} 比例未填写`;
    }
    const percent = Number(row.percent);
    if (percent <= 0 || percent > 100) return `订单 ${orderId} 比例需在 0~100 之间且大于 0`;
  }
  if (Math.abs(ratioSum.value - 100) > 0.1) {
    return `比例合计为 ${ratioSumText.value}%，需等于 100.00%（容差 0.10 个百分点）`;
  }
  return null;
}

async function saveCurrentConfig() {
  if (!currentTaskId.value) return;
  configSaving.value = true;
  try {
    if (configTab.value === "task") {
      const strategy = taskConfig.value.strategy;
      let payloadItems: { orderId: string; shareRatio: number }[] = [];
      if (strategy === AllocationStrategy.RATIO) {
        const error = validateRatios();
        if (error) {
          ElMessage.warning(error);
          return;
        }
        payloadItems = taskConfig.value.ratios.map((row) => ({
          orderId: row.orderId.trim(),
          shareRatio: Number((Number(row.percent) / 100).toFixed(6)),
        }));
      }
      await ProfitAPI.saveShareConfig({
        taskId: currentTaskId.value,
        strategy,
        remark: taskConfig.value.remark || undefined,
        items: payloadItems,
      });
      ElMessage.success("本趟配置已保存，重算分摊后生效");
    } else {
      if (globalConfig.value.strategy === AllocationStrategy.RATIO) {
        ElMessage.warning("人工比例不能设为租户默认策略");
        return;
      }
      await ProfitAPI.saveShareConfig({
        taskId: null,
        strategy: globalConfig.value.strategy,
        remark: globalConfig.value.remark || undefined,
      });
      ElMessage.success("租户默认策略已保存，对未单独配置的趟次生效");
    }
    const rows = await ProfitAPI.listShareConfig(currentTaskId.value);
    configs.value = rows ?? [];
    configVisible.value = false;
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    configSaving.value = false;
  }
}

/* ---------------- 订单抽屉 ---------------- */
const drawerVisible = ref(false);
const drawerLoading = ref(false);
const drawerProfit = ref<OrderProfit | null>(null);
const drawerAllocations = ref<AllocationItem[]>([]);
const drawerColumn = ref(typeof window !== "undefined" && window.innerWidth < 768 ? 1 : 2);

function updateDrawerColumn() {
  drawerColumn.value = window.innerWidth < 768 ? 1 : 2;
}

async function openOrderDrawer(orderId: string | number) {
  drawerVisible.value = true;
  drawerLoading.value = true;
  drawerProfit.value = null;
  drawerAllocations.value = [];
  try {
    const [profit, allocations] = await Promise.all([
      ProfitAPI.orderProfit(orderId),
      ProfitAPI.orderAllocation(orderId).catch(() => [] as AllocationItem[]),
    ]);
    drawerProfit.value = profit;
    drawerAllocations.value = allocations ?? [];
  } catch {
    // 拦截器已提示；抽屉保留空态
  } finally {
    drawerLoading.value = false;
  }
}

/* ---------------- 路由 query 联动（总览页跳转） ----------------
 * LayoutMain 以 route.fullPath 作为组件 key 且 keep-alive 按 fullPath 缓存：
 * query.taskId 变化会创建新实例并由 onMounted 加载；旧缓存实例虽被 deactivate，
 * 但其 watcher 仍存活，若在此 watch route.query 会用旧实例重复请求新趟次，故不使用 watch。
 */
onMounted(() => {
  window.addEventListener("resize", updateDrawerColumn);
  if (route.query.taskId) {
    loadTask(String(route.query.taskId));
  }
});

onBeforeUnmount(() => {
  window.removeEventListener("resize", updateDrawerColumn);
});
</script>

<style lang="scss" scoped>
.alloc-pane {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.basis-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-1);
}

.alloc-cards {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: var(--space-3);
}

.alloc-card {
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

  &__value--text {
    font-size: var(--font-sub);
  }

  &__value--batch {
    font-size: var(--font-aux);
    word-break: break-all;
  }
}

.alloc-note {
  margin: 0;
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.alloc-dialog-id {
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.alloc-dialog-alert {
  margin-top: var(--space-3);
}

.alloc-positive {
  color: var(--state-success);
}

.alloc-negative {
  color: var(--state-danger);
}

.ratio-editor {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  width: 100%;

  &__head,
  &__row {
    display: grid;
    grid-template-columns: minmax(0, 1fr) 140px 64px;
    gap: var(--space-2);
    align-items: center;
  }

  &__head {
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  &__foot {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-3);
    align-items: center;
  }

  &__sum {
    font-size: var(--font-aux);

    &--ok {
      color: var(--state-success);
    }

    &--bad {
      color: var(--state-danger);
    }
  }
}

.drawer-pane {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.profit-subtitle {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

@media (max-width: 1439px) {
  .alloc-cards {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 767px) {
  .alloc-cards {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .ratio-editor__head {
    display: none;
  }

  .ratio-editor__row {
    grid-template-columns: minmax(0, 1fr) 120px auto;
  }
}
</style>
