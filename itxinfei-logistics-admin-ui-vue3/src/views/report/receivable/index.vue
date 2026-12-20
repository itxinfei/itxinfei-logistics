<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- ===================== RPT-04 账期回款 ===================== -->
        <el-tab-pane label="账期回款" name="aging">
          <el-form class="ar-search" inline>
            <el-form-item label="统计基准日">
              <el-date-picker v-model="agingDate" type="date" value-format="YYYY-MM-DD" :clearable="false" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="agingLoading" @click="loadAging">查询</el-button>
            </el-form-item>
          </el-form>

          <div class="ar-summary">
            <div class="ar-summary__item">
              <span class="ar-summary__label">应收总额</span>
              <span class="ar-summary__value">{{ aging ? formatMoney(aging.total.receivable) : "未采集" }}</span>
            </div>
            <div class="ar-summary__item">
              <span class="ar-summary__label">已核销</span>
              <span class="ar-summary__value">{{ aging ? formatMoney(aging.total.settled) : "未采集" }}</span>
            </div>
            <div class="ar-summary__item">
              <span class="ar-summary__label">未核销</span>
              <span class="ar-summary__value">{{ aging ? formatMoney(aging.total.outstanding) : "未采集" }}</span>
            </div>
            <div class="ar-summary__item">
              <span class="ar-summary__label">超 90 天未收</span>
              <span class="ar-summary__value">{{ aging ? formatMoney(aging.total.bucketOver90) : "未采集" }}</span>
            </div>
            <div class="ar-summary__item ar-summary__item--key">
              <span class="ar-summary__label">回款率</span>
              <span class="ar-summary__value">{{ formatPercent(aging?.total?.repaymentRate) }}</span>
            </div>
          </div>
          <p class="ar-note">{{ aging?.scopeNote || "账龄基准取账单账期结束日；只有未核销金额参与账龄分桶。" }}</p>

          <div class="page-table-wrapper">
            <AppTable v-loading="agingLoading" :data="aging?.rows ?? []" class="page-table" border>
              <template #empty>
                <el-empty v-if="agingError" description="加载失败">
                  <el-button type="primary" @click="loadAging">重试</el-button>
                </el-empty>
                <el-empty v-else description="该基准日无应收账单" />
              </template>
              <el-table-column prop="customerId" label="客户" min-width="140" show-overflow-tooltip align="center" />
              <el-table-column label="应收合计" width="120" align="center">
                <template #default="scope">{{ formatMoney(scope.row.receivable) }}</template>
              </el-table-column>
              <el-table-column label="已核销" width="110" align="center">
                <template #default="scope">{{ formatMoney(scope.row.settled) }}</template>
              </el-table-column>
              <el-table-column label="未核销" width="110" align="center">
                <template #default="scope">{{ formatMoney(scope.row.outstanding) }}</template>
              </el-table-column>
              <el-table-column label="0-30 天" width="105" align="center">
                <template #default="scope">{{ formatMoney(scope.row.bucket0To30) }}</template>
              </el-table-column>
              <el-table-column label="31-60 天" width="105" align="center">
                <template #default="scope">{{ formatMoney(scope.row.bucket31To60) }}</template>
              </el-table-column>
              <el-table-column label="61-90 天" width="105" align="center">
                <template #default="scope">{{ formatMoney(scope.row.bucket61To90) }}</template>
              </el-table-column>
              <el-table-column label="90 天以上" width="110" align="center">
                <template #default="scope">
                  <span :class="{ 'ar-danger': Number(scope.row.bucketOver90) > 0 }">
                    {{ formatMoney(scope.row.bucketOver90) }}
                  </span>
                </template>
              </el-table-column>
              <el-table-column label="回款率" width="100" align="center">
                <template #default="scope">{{ formatPercent(scope.row.repaymentRate) }}</template>
              </el-table-column>
            </AppTable>
          </div>
        </el-tab-pane>

        <!-- ===================== RPT-05 坏账账龄 ===================== -->
        <el-tab-pane label="坏账账龄" name="bad">
          <el-form class="ar-search" inline>
            <el-form-item label="统计基准日">
              <el-date-picker v-model="badDate" type="date" value-format="YYYY-MM-DD" :clearable="false" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="badLoading" @click="loadBadDebt">查询</el-button>
            </el-form-item>
          </el-form>

          <div class="ar-summary">
            <div class="ar-summary__item ar-summary__item--danger">
              <span class="ar-summary__label">坏账风险金额</span>
              <span class="ar-summary__value">{{ badDebt ? formatMoney(badDebt.riskAmount) : "未采集" }}</span>
            </div>
            <div class="ar-summary__item">
              <span class="ar-summary__label">总应收</span>
              <span class="ar-summary__value">{{ badDebt ? formatMoney(badDebt.totalReceivable) : "未采集" }}</span>
            </div>
            <div class="ar-summary__item">
              <span class="ar-summary__label">坏账率</span>
              <span class="ar-summary__value">{{ formatPercent(badDebt?.riskRate) }}</span>
            </div>
            <div class="ar-summary__item">
              <span class="ar-summary__label">风险门槛</span>
              <span class="ar-summary__value">
                {{ badDebt ? `${badDebt.badDebtDays} 天未核销` : "未采集" }}
              </span>
            </div>
          </div>
          <p class="ar-note">{{ badDebt?.scopeNote || "超过门槛天数仍未核销的账单挂坏账风险。" }}</p>

          <div class="page-table-wrapper">
            <AppTable v-loading="badLoading" :data="badDebt?.rows ?? []" class="page-table" border>
              <template #empty>
                <el-empty v-if="badError" description="加载失败">
                  <el-button type="primary" @click="loadBadDebt">重试</el-button>
                </el-empty>
                <el-empty v-else description="没有超期未核销的账单" />
              </template>
              <el-table-column prop="billNo" label="账单号" min-width="150" show-overflow-tooltip align="center" />
              <el-table-column prop="customerId" label="客户" min-width="130" show-overflow-tooltip align="center" />
              <el-table-column label="账期" width="200" align="center">
                <template #default="scope">
                  {{ scope.row.periodStart || "-" }} ~ {{ scope.row.periodEnd || "-" }}
                </template>
              </el-table-column>
              <el-table-column prop="agingDays" label="账龄(天)" width="100" align="center" />
              <el-table-column label="金额(元)" width="120" align="center">
                <template #default="scope">{{ formatMoney(scope.row.amount) }}</template>
              </el-table-column>
              <el-table-column label="状态" width="100" align="center">
                <template #default="scope">
                  <el-tag :type="badStatusTag(scope.row.status)" effect="plain">
                    {{ badStatusLabel(scope.row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="处置" width="120" align="center">
                <template #default="scope">
                  <el-tag v-if="scope.row.disputed" type="warning" effect="plain">争议处理中</el-tag>
                  <el-button
                    v-else
                    v-hasPerm="'finance:freight-bill:dispute'"
                    type="primary"
                    link
                    @click="handleDispute(scope.row as BadDebtRow)"
                  >
                    标记争议
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import ReceivableReportAPI, { type BadDebtRow, type BadDebtResult, type ReceivableAgingResult } from "@/api/receivable-report";
import FreightBillAPI from "@/api/freight-bill";

defineOptions({ name: "ReportReceivable" });

/**
 * 账龄类报表（《79》卡 E ②③）
 *
 * - RPT-04 账期回款：按客户统计应收账龄四桶（0-30/31-60/61-90/90+）与回款率；
 * - RPT-05 坏账账龄：超门槛天数（默认 90，后端下发）未核销的账单挂坏账风险，处置动作只有"标记争议"。
 *
 * 口径边界：账龄基准取账单账期结束日；只统计客户应收（应付侧在承运商应付页）。
 */

const activeTab = ref<"aging" | "bad">("aging");

function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

/* ---------------- RPT-04 ---------------- */
const agingDate = ref<string>(today());
const agingLoading = ref(false);
const agingError = ref(false);
const aging = ref<ReceivableAgingResult | null>(null);

async function loadAging() {
  agingLoading.value = true;
  agingError.value = false;
  try {
    aging.value = await ReceivableReportAPI.receivableAging({ endDate: agingDate.value });
  } catch {
    agingError.value = true;
    aging.value = null;
  } finally {
    agingLoading.value = false;
  }
}

/* ---------------- RPT-05 ---------------- */
const badDate = ref<string>(today());
const badLoading = ref(false);
const badError = ref(false);
const badDebt = ref<BadDebtResult | null>(null);

async function loadBadDebt() {
  badLoading.value = true;
  badError.value = false;
  try {
    badDebt.value = await ReceivableReportAPI.badDebt({ endDate: badDate.value });
  } catch {
    badError.value = true;
    badDebt.value = null;
  } finally {
    badLoading.value = false;
  }
}

/** 处置：把超期账单转争议（沿用卡 D 的争议态，争议单不进核销统计） */
async function handleDispute(row: BadDebtRow) {
  let reason: string;
  try {
    const res = await ElMessageBox.prompt(
      `把「${row.billNo}」（账龄 ${row.agingDays} 天）标记为争议？请填写原因。`,
      "标记争议",
      {
        confirmButtonText: "确认标记",
        cancelButtonText: "取消",
        inputPattern: /\S+/,
        inputErrorMessage: "原因不能为空",
      },
    );
    reason = res.value;
  } catch {
    return; // 用户取消
  }
  try {
    await FreightBillAPI.dispute(row.billId, reason);
  } catch {
    return; // 失败提示由请求拦截器统一弹出
  }
  ElMessage.success("已标记争议");
  loadBadDebt();
}

/* ---------------- Tab 懒加载 ---------------- */
const badLoaded = ref(false);

function handleTabChange(name: string | number) {
  if (name === "bad" && !badLoaded.value) {
    badLoaded.value = true;
    loadBadDebt();
  }
}

/* ---------------- 状态与格式化 ---------------- */
function badStatusLabel(status: number): string {
  if (status === 0) return "待对账";
  if (status === 1) return "已确认";
  if (status === 4) return "争议中";
  return String(status);
}

function badStatusTag(status: number): "primary" | "success" | "warning" {
  if (status === 1) return "success";
  if (status === 4) return "warning";
  return "primary";
}

function formatMoney(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

/** 比率：后端返回 0~1 小数；null 表示没有分母（无应收），显示"-" */
function formatPercent(value?: number | null): string {
  if (value == null) return "-";
  return `${(Number(value) * 100).toFixed(2)}%`;
}

onMounted(loadAging);
</script>

<style scoped>
.ar-search {
  margin-bottom: var(--space-3);
}

.ar-summary {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}

.ar-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.ar-summary__item--key {
  background: var(--brand-tint);
  border-color: var(--brand-tint);
}

.ar-summary__item--danger {
  background: var(--surface-card);
  border-color: var(--state-danger);
}

.ar-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ar-summary__value {
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--text-title);
}

.ar-note {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ar-danger {
  font-weight: var(--font-weight-semibold);
  color: var(--state-danger);
}
</style>
