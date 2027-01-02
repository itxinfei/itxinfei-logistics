<template>
  <div class="page-container">
    <!-- 顶部统计卡：全量口径前端汇总（dev 量级内准确；量大后应下沉后端聚合接口），待审/待发放/已发放可点击下钻 -->
    <el-row :gutter="12" class="stat-row">
      <el-col v-for="card in statCards" :key="card.key" :xs="12" :sm="6">
        <div
          class="stat-card"
          :class="{ 'is-clickable': card.filterable, 'is-active': card.filterable && query.status === card.status }"
          :role="card.filterable ? 'button' : undefined"
          :tabindex="card.filterable ? 0 : undefined"
          :aria-label="`${card.label} ${card.value}，${card.hint}`"
          @click="onStatClick(card)"
          @keydown.enter.prevent="onStatClick(card)"
          @keydown.space.prevent="onStatClick(card)"
        >
          <div class="stat-card__label">{{ card.label }}</div>
          <div class="stat-card__value" :class="`stat-card__value--${card.tone}`">{{ card.value }}</div>
          <div class="stat-card__hint">{{ card.hint }}</div>
        </div>
      </el-col>
    </el-row>

    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（左筛选右主操作，member 基准范式） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="结算单号" prop="settleNo">
              <el-input
                v-model="query.settleNo"
                placeholder="DJS 结算单号"
                clearable
                class="field-w170"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w120">
                <el-option v-for="(label, value) in SETTLEMENT_STATUS_LABELS" :key="value" :value="Number(value)" :label="label" />
              </el-select>
            </el-form-item>
            <el-form-item label="账期" prop="filterPeriod">
              <el-date-picker
                v-model="filterPeriod"
                type="daterange"
                range-separator="至"
                start-placeholder="开始"
                end-placeholder="结束"
                value-format="YYYY-MM-DD"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:driver-settlement:generate'" type="primary" :icon="Plus" @click="openGenerate">
            生成结算单
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无结算单" />
          </template>
          <!-- 展开行：金额构成（主表瘦身，分项金额收进展开） -->
          <el-table-column type="expand">
            <template #default="scope">
              <div class="expand-row">
                <span class="expand-row__item">
                  计酬 <b>{{ PAY_MODE_LABELS[scope.row.payMode ?? DriverPayMode.FIXED] }}</b>
                  <template v-if="scope.row.rateValue">（{{ rateLabelOf(scope.row.payMode) }} {{ scope.row.rateValue }}）</template>
                </span>
                <span class="expand-row__item">底薪 <b>{{ money(scope.row.baseWage) }}</b></span>
                <span class="expand-row__item">计酬合计 <b>{{ money(scope.row.tripFee) }}</b></span>
                <span class="expand-row__item">补贴 <b>{{ money(scope.row.allowance) }}</b></span>
                <span class="expand-row__item">扣款 <b>{{ money(scope.row.deduction) }}</b></span>
                <span class="expand-row__formula">应发 = 底薪 + 趟次费 + 补贴 − 扣款</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="settleNo" label="结算单号" min-width="150" show-overflow-tooltip align="center"/>
          <el-table-column prop="driverName" label="司机" min-width="100" show-overflow-tooltip align="center"/>
          <!-- 账期起止双行，避免长区间把列撑宽 -->
          <el-table-column label="账期" width="140" align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.periodStart || "-" }}</div>
              <div class="page-text-sub page-cell-nowrap">至 {{ scope.row.periodEnd || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="tripCount" label="趟次" width="65" align="center" />
          <el-table-column label="应发(元)" width="120" align="center">
            <template #default="scope">
              <span class="amount-strong page-cell-nowrap">{{ money(scope.row.totalAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" size="small" effect="light">
                {{ SETTLEMENT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="生成时间" width="165" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.createTime ?? "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button v-hasPerm="'finance:driver-settlement:detail'" link type="primary" size="small" @click="openDetail(scope.row as DriverSettlementRecord)">详情</el-button>
                <el-button
                  v-if="scope.row.status === SettlementStatus.PENDING"
                  v-hasPerm="'finance:driver-settlement:audit'"
                  link
                  type="success"
                  size="small"
                  @click="handleAudit(scope.row as DriverSettlementRecord)"
                >
                  审核
                </el-button>
                <el-button
                  v-if="scope.row.status === SettlementStatus.AUDITED"
                  v-hasPerm="'finance:driver-settlement:pay'"
                  link
                  type="danger"
                  size="small"
                  @click="handlePay(scope.row as DriverSettlementRecord)"
                >
                  发放
                </el-button>
              </div>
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

    <!-- 生成结算单弹窗：分区引导（账期与司机 → 金额调整 → 应发预览） -->
    <el-dialog v-model="generateVisible" title="生成司机结算单" width="640px" append-to-body @closed="resetGenerate">
      <div class="gen-section-title">① 账期与司机</div>
      <el-form ref="generateFormRef" :model="generateForm" :rules="generateRules" label-width="90px" @submit.prevent>
        <el-form-item label="账期" prop="period">
          <el-date-picker
            v-model="generateForm.period"
            type="daterange"
            range-separator="至"
            start-placeholder="账期起"
            end-placeholder="账期止"
            value-format="YYYY-MM-DD"
            class="w-full"
            @change="loadCandidates"
          />
        </el-form-item>
        <el-form-item label="司机" prop="driverId">
          <el-select
            v-model="generateForm.driverId"
            filterable
            :disabled="!generateForm.period"
            :loading="candidatesLoading"
            :placeholder="generateForm.period ? '选择可结算司机' : '请先选择账期'"
            class="w-full"
          >
            <el-option
              v-for="d in candidates"
              :key="d.driverId"
              :value="d.driverId"
              :label="`${d.driverName ?? d.driverId}（可结算 ${d.tripCount} 趟）`"
            />
          </el-select>
          <el-alert
            v-if="generateForm.period && !candidatesLoading && !candidates.length"
            type="info"
            :closable="false"
            show-icon
            class="gen-empty-alert"
            title="该账期内暂无可结算趟次"
            description="只有账期内「已完成」且未被其他结算单引用的运输趟次才可结算；请调整账期范围，或先在作业模块完成趟次登记。"
          />
        </el-form-item>
      </el-form>

      <div class="gen-section-title">② 计酬模式（POD-05）</div>
      <el-form :model="generateForm" label-width="90px" @submit.prevent>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="计酬模式">
              <el-select v-model="generateForm.payMode" class="w-full">
                <el-option
                  v-for="(label, mode) in PAY_MODE_LABELS"
                  :key="mode"
                  :label="label"
                  :value="Number(mode)"
                />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item :label="rateLabel">
              <el-input-number
                v-model="generateForm.rateValue"
                :min="0"
                :max="generateForm.payMode === DriverPayMode.COMMISSION ? 1 : undefined"
                :precision="generateForm.payMode === DriverPayMode.COMMISSION ? 4 : 2"
                :step="generateForm.payMode === DriverPayMode.COMMISSION ? 0.05 : 1"
                :disabled="generateForm.payMode === DriverPayMode.FIXED"
                class="w-full"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <div class="gen-section-hint">
          {{
            generateForm.payMode === DriverPayMode.FIXED
              ? "固定每趟：单价留空时回落系统配置费率；基数=1 趟。"
              : generateForm.payMode === DriverPayMode.MILEAGE
                ? "按里程：单价=元/公里，基数取运输任务对应线路里程；未登记线路里程的趟次计 0。"
                : "按提成：单价=0~1 提成比例（如 0.15 即 15%），基数取该趟关联订单运费合计。"
          }}
        </div>
      </el-form>

      <div class="gen-section-title">③ 金额调整（元，选填调差项）</div>
      <el-form :model="generateForm" label-width="70px" @submit.prevent>
        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="底薪">
              <el-input-number v-model="generateForm.baseWage" :min="0" :precision="2" :step="100" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="补贴">
              <el-input-number v-model="generateForm.allowance" :min="0" :precision="2" :step="50" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="扣款">
              <el-input-number v-model="generateForm.deduction" :min="0" :precision="2" :step="50" class="w-full" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="备注">
          <el-input v-model="generateForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="选填，如油补/过路说明、扣款原因" />
        </el-form-item>
      </el-form>

      <!-- 应发实时预览：趟次费由后端按系统费率归集，前端只预览手工项 -->
      <div class="gen-section-title">④ 应发预览</div>
      <div class="gen-preview" :class="{ 'is-negative': manualSubtotal < 0 }">
        <div class="gen-preview__line">
          <span>底薪 +{{ money(generateForm.baseWage) }}</span>
          <span>补贴 +{{ money(generateForm.allowance) }}</span>
          <span>扣款 −{{ money(generateForm.deduction) }}</span>
          <span v-if="selectedCandidate" class="gen-preview__trip">
            计酬：{{ selectedCandidate.tripCount }} 趟 × {{ PAY_MODE_LABELS[generateForm.payMode] }}
          </span>
          <span v-else class="gen-preview__trip">计酬：选择司机后按计酬模式归集</span>
        </div>
        <div class="gen-preview__total">
          预计应发
          <b>{{ money(manualSubtotal) }}</b>
          <span class="gen-preview__unit">元</span>
          <em>（不含计酬金额，生成时自动计入）</em>
        </div>
        <div v-if="manualSubtotal < 0" class="gen-preview__warn">扣款已超过底薪 + 补贴，请核对金额</div>
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="generateVisible = false">取消</el-button>
          <el-button type="primary" :loading="generating" @click="handleGenerate">生成</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 详情抽屉（读操作居右，L1 = min(640px, 92%)） -->
    <el-drawer v-model="detailVisible" size="min(640px, 92%)" append-to-body>
      <template #header>
        <div class="detail-header">
          <span>结算单详情{{ detail ? ` · ${detail.settlement.settleNo}` : "" }}</span>
          <el-tag v-if="detail" :type="statusTagType(detail.settlement.status)" size="small" effect="light">
            {{ SETTLEMENT_STATUS_LABELS[detail.settlement.status] ?? detail.settlement.status }}
          </el-tag>
        </div>
      </template>
      <div v-if="detail" v-loading="detailLoading">
        <div class="detail-amount-card">
          <span class="detail-amount-card__label">应发金额</span>
          <span class="detail-amount-card__value">¥{{ money(detail.settlement.totalAmount) }}</span>
        </div>
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="司机">{{ detail.settlement.driverName ?? detail.settlement.driverId }}</el-descriptions-item>
          <el-descriptions-item label="完成趟次">{{ detail.settlement.tripCount }}</el-descriptions-item>
          <el-descriptions-item label="计酬模式">
            {{ PAY_MODE_LABELS[detail.settlement.payMode ?? DriverPayMode.FIXED] }}
            <template v-if="detail.settlement.rateValue">
              · {{ rateLabelOf(detail.settlement.payMode) }} {{ detail.settlement.rateValue }}
            </template>
          </el-descriptions-item>
          <el-descriptions-item label="账期" :span="2">{{ detail.settlement.periodStart }} ~ {{ detail.settlement.periodEnd }}</el-descriptions-item>
          <el-descriptions-item label="底薪(元)">{{ money(detail.settlement.baseWage) }}</el-descriptions-item>
          <el-descriptions-item label="计酬合计(元)">{{ money(detail.settlement.tripFee) }}</el-descriptions-item>
          <el-descriptions-item label="补贴(元)">{{ money(detail.settlement.allowance) }}</el-descriptions-item>
          <el-descriptions-item label="扣款(元)">{{ money(detail.settlement.deduction) }}</el-descriptions-item>
          <el-descriptions-item label="生成时间" :span="2">{{ detail.settlement.createTime ?? "-" }}</el-descriptions-item>
          <el-descriptions-item v-if="detail.settlement.auditRemark" label="审核备注" :span="2">
            {{ detail.settlement.auditRemark }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.settlement.paidTime" label="发放时间" :span="2">
            {{ detail.settlement.paidTime }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.settlement.remark" label="备注" :span="2">
            {{ detail.settlement.remark }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="detail-section-title">逐趟明细（{{ detail.details?.length ?? 0 }} 趟）</div>
        <AppTable :data="detail.details ?? []" border size="small" max-height="360">
          <el-table-column prop="taskTransportId" label="运输任务" min-width="150" show-overflow-tooltip align="center"/>
          <el-table-column prop="driverJobId" label="司机作业单" min-width="150" show-overflow-tooltip align="center"/>
          <el-table-column label="计酬基数" width="110" align="center">
            <template #default="scope">
              {{ scope.row.basisValue ?? "-" }}
              <span v-if="scope.row.payMode === DriverPayMode.MILEAGE"> km</span>
              <span v-else-if="scope.row.payMode === DriverPayMode.COMMISSION"> 元</span>
              <span v-else> 趟</span>
            </template>
          </el-table-column>
          <el-table-column label="金额(元)" width="100" align="center">
            <template #default="scope">{{ money(scope.row.amount) }}</template>
          </el-table-column>
          <el-table-column label="说明" min-width="150" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.remark || "-" }}</template>
          </el-table-column>
        </AppTable>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Plus } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import DriverSettlementAPI, {
  DriverPayMode,
  PAY_MODE_LABELS,
  SETTLEMENT_STATUS_LABELS,
  SettlementStatus,
  type CandidateDriver,
  type DriverSettlementRecord,
  type SettlementDetailRecord,
} from "@/api/driver-settlement";

defineOptions({ name: "DriverSettlement" });

/** 统计快照分页上限：dev 量级内汇总准确；单量增长后应下沉后端聚合接口 */
const STATS_PAGE_SIZE = 500;

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; settleNo?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});
const filterPeriod = ref<[string, string] | undefined>();

const loading = ref(false);
const loadError = ref(false);
const list = ref<DriverSettlementRecord[]>([]);
const total = ref(0);

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await DriverSettlementAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      settleNo: query.value.settleNo?.trim() || undefined,
      status: query.value.status,
      periodStart: filterPeriod.value?.[0],
      periodEnd: filterPeriod.value?.[1],
    });
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
  } catch {
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.value.page = 1;
  loadList();
}

function handleReset() {
  query.value = { page: 1, pageSize: 10 };
  filterPeriod.value = undefined;
  loadList();
}

function money(value: number | null | undefined): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function statusTagType(status: number): "warning" | "success" | "info" | "primary" {
  if (status === SettlementStatus.PENDING) return "warning";
  if (status === SettlementStatus.AUDITED) return "primary";
  if (status === SettlementStatus.PAID) return "success";
  return "info";
}

/** ---------- 顶部统计卡 ---------- */
const stats = reactive({
  total: 0,
  totalAmount: 0,
  pendingCount: 0,
  pendingAmount: 0,
  auditedCount: 0,
  auditedAmount: 0,
  paidCount: 0,
  paidAmount: 0,
});

async function loadStats() {
  try {
    const res = await DriverSettlementAPI.page({ page: 1, pageSize: STATS_PAGE_SIZE });
    const rows = res?.records ?? [];
    // 累计字段必须显式归零：{...stats} 会带入上次快照，否则搜索/翻页/重置时在上次结果上叠加翻倍
    const acc = {
      ...stats,
      total: rows.length,
      totalAmount: 0,
      pendingCount: 0,
      pendingAmount: 0,
      auditedCount: 0,
      auditedAmount: 0,
      paidCount: 0,
      paidAmount: 0,
    };
    for (const r of rows) {
      const amount = Number(r.totalAmount ?? 0);
      acc.totalAmount += amount;
      if (r.status === SettlementStatus.PENDING) {
        acc.pendingCount += 1;
        acc.pendingAmount += amount;
      } else if (r.status === SettlementStatus.AUDITED) {
        acc.auditedCount += 1;
        acc.auditedAmount += amount;
      } else if (r.status === SettlementStatus.PAID) {
        acc.paidCount += 1;
        acc.paidAmount += amount;
      }
    }
    Object.assign(stats, acc);
  } catch {
    /* 统计失败不打断列表主流程，保留上次快照 */
  }
}

interface StatCard {
  key: string;
  label: string;
  value: string;
  hint: string;
  tone: "primary" | "warning" | "success" | "info";
  filterable?: boolean;
  status?: SettlementStatus;
}

const statCards = computed<StatCard[]>(() => [
  {
    key: "pending",
    label: "待审结算单",
    value: String(stats.pendingCount),
    hint: `待审金额 ¥${money(stats.pendingAmount)}`,
    tone: "warning",
    filterable: true,
    status: SettlementStatus.PENDING,
  },
  {
    key: "audited",
    label: "已审待发放",
    value: String(stats.auditedCount),
    hint: `待发放金额 ¥${money(stats.auditedAmount)}`,
    tone: "primary",
    filterable: true,
    status: SettlementStatus.AUDITED,
  },
  {
    key: "paid",
    label: "已发放",
    value: String(stats.paidCount),
    hint: `累计发放 ¥${money(stats.paidAmount)}`,
    tone: "success",
    filterable: true,
    status: SettlementStatus.PAID,
  },
  {
    key: "totalAmount",
    label: "应发总额",
    value: `¥${money(stats.totalAmount)}`,
    hint: `共 ${stats.total} 张结算单`,
    tone: "info",
  },
]);

/** 统计卡点击下钻：再次点击同卡取消筛选 */
function onStatClick(card: StatCard) {
  if (!card.filterable || card.status == null) return;
  query.value.status = query.value.status === card.status ? undefined : card.status;
  query.value.page = 1;
  loadList();
}

/** ---------- 生成结算单弹窗 ---------- */
const generateVisible = ref(false);
const generating = ref(false);
const generateFormRef = ref<FormInstance>();
const generateForm = reactive<{
  period: [string, string] | undefined;
  driverId: string | undefined;
  baseWage: number;
  allowance: number;
  deduction: number;
  payMode: DriverPayMode;
  rateValue: number | undefined;
  remark: string;
}>({
  period: undefined,
  driverId: undefined,
  baseWage: 0,
  allowance: 0,
  deduction: 0,
  payMode: DriverPayMode.FIXED,
  rateValue: undefined,
  remark: "",
});

/** 单价字段标签随计酬模式变化 */
function rateLabelOf(mode?: DriverPayMode): string {
  if (mode === DriverPayMode.MILEAGE) return "元/公里";
  if (mode === DriverPayMode.COMMISSION) return "提成比例";
  return "元/趟";
}
const rateLabel = computed(() => rateLabelOf(generateForm.payMode));

const generateRules: FormRules = {
  period: [{ required: true, message: "请选择账期", trigger: "change" }],
  driverId: [{ required: true, message: "请选择司机", trigger: "change" }],
};

/** 手工调差小计（底薪+补贴−扣款；趟次费生成时后端按费率计入，前端不预估费率） */
const manualSubtotal = computed(() => generateForm.baseWage + generateForm.allowance - generateForm.deduction);

/** 候选司机（账期内有可归集趟次；同司机账期重叠重复生成由后端幂等拒绝） */
const candidates = ref<CandidateDriver[]>([]);
const candidatesLoading = ref(false);

const selectedCandidate = computed(
  () => candidates.value.find((d) => d.driverId === generateForm.driverId) ?? null,
);

async function loadCandidates() {
  candidates.value = [];
  generateForm.driverId = undefined;
  if (!generateForm.period) return;
  const [periodStart, periodEnd] = generateForm.period;
  candidatesLoading.value = true;
  try {
    candidates.value = (await DriverSettlementAPI.drivers({ periodStart, periodEnd })) ?? [];
  } catch {
    candidates.value = [];
  } finally {
    candidatesLoading.value = false;
  }
}

function openGenerate() {
  resetGenerate();
  generateVisible.value = true;
}

function resetGenerate() {
  generateForm.period = undefined;
  generateForm.driverId = undefined;
  generateForm.baseWage = 0;
  generateForm.allowance = 0;
  generateForm.deduction = 0;
  generateForm.payMode = DriverPayMode.FIXED;
  generateForm.rateValue = undefined;
  generateForm.remark = "";
  candidates.value = [];
}

async function handleGenerate() {
  const valid = await generateFormRef.value?.validate().catch(() => false);
  if (!valid || !generateForm.period) return;
  generating.value = true;
  try {
    await DriverSettlementAPI.generate({
      driverId: generateForm.driverId!,
      periodStart: generateForm.period[0],
      periodEnd: generateForm.period[1],
      baseWage: generateForm.baseWage || undefined,
      allowance: generateForm.allowance || undefined,
      deduction: generateForm.deduction || undefined,
      payMode: generateForm.payMode,
      rateValue: generateForm.payMode === DriverPayMode.FIXED ? undefined : generateForm.rateValue,
      remark: generateForm.remark.trim() || undefined,
    });
    ElMessage.success("结算单已生成");
    generateVisible.value = false;
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    generating.value = false;
  }
}

/** ---------- 详情抽屉（读操作居右） ---------- */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<{ settlement: DriverSettlementRecord; details: SettlementDetailRecord[] } | null>(null);

async function openDetail(row: DriverSettlementRecord) {
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = null;
  try {
    detail.value = await DriverSettlementAPI.detail(row.id);
  } catch {
    // 失败提示由请求拦截器统一弹出，此处保留空态便于重试
  } finally {
    detailLoading.value = false;
  }
}

/** 审核（0→1，备注选填） */
async function handleAudit(row: DriverSettlementRecord) {
  const result = await ElMessageBox.prompt("审核备注（选填）", `审核结算单 ${row.settleNo}`, {
    type: "warning",
    inputPlaceholder: "选填",
    inputValue: "",
    confirmButtonText: "通过",
    cancelButtonText: "取消",
  }).catch(() => null);
  if (!result) {
    // 用户取消
    return;
  }
  try {
    await DriverSettlementAPI.audit(row.id, result.value?.trim() || undefined);
    ElMessage.success("已审核通过");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** 发放登记（1→2，线下打款后操作，不可回退） */
async function handlePay(row: DriverSettlementRecord) {
  try {
    await ElMessageBox.confirm(
      `确认已线下打款并登记发放？应发 ¥${money(row.totalAmount)}，登记后不可回退。`,
      `发放结算单 ${row.settleNo}`,
      { type: "warning", confirmButtonText: "确认发放", cancelButtonText: "取消" },
    );
  } catch {
    // 用户取消
    return;
  }
  try {
    await DriverSettlementAPI.pay(row.id);
    ElMessage.success("已登记发放");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

onMounted(() => {
  loadList();
  loadStats();
});
</script>

<style scoped lang="scss">
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* ---------- 统计卡（参照 transport-board stage-card 范式） ---------- */
.stat-row {
  flex-shrink: 0;
}

.stat-card {
  padding: var(--space-3) var(--space-4);
  background: var(--content-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
  box-shadow: var(--card-shadow);
  transition:
    transform 0.15s ease,
    border-color 0.15s ease;

  &.is-clickable {
    cursor: pointer;

    &:hover {
      transform: translateY(-2px);
    }
  }

  &.is-active {
    border-color: var(--el-color-primary);

    .stat-card__label {
      color: var(--el-color-primary);
    }
  }

  &__label {
    font-size: var(--font-aux);
    color: var(--el-text-color-secondary);
  }

  &__value {
    margin-top: var(--space-1);
    font-size: var(--font-hero);
    font-weight: var(--font-weight-bold);
    font-variant-numeric: tabular-nums;
    line-height: 1.2;
    color: var(--el-text-color-primary);

    &--warning {
      color: var(--el-color-warning);
    }

    &--primary {
      color: var(--el-color-primary);
    }

    &--success {
      color: var(--el-color-success);
    }

    &--info {
      color: var(--el-text-color-primary);
    }
  }

  &__hint {
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }
}

/* ---------- 展开行金额构成 ---------- */
.expand-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-6);
  align-items: center;
  padding: var(--space-1) var(--space-4);
  font-size: var(--font-aux);
  color: var(--el-text-color-regular);

  &__item b {
    margin-left: var(--space-1);
    font-weight: var(--font-weight-semibold);
    font-variant-numeric: tabular-nums;
    color: var(--el-text-color-primary);
  }

  &__formula {
    margin-left: auto;
    font-size: var(--font-tip);
    color: var(--el-text-color-secondary);
  }
}

/* ---------- 生成弹窗分区 ---------- */
.gen-section-title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);

  &:first-child {
    margin-top: 0;
  }
}

.gen-section-hint {
  margin: calc(-1 * var(--space-1)) 0 var(--space-2);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.gen-empty-alert {
  margin-top: var(--space-1);
}

.gen-preview {
  padding: var(--space-3) var(--space-4);
  background: var(--el-fill-color-light);
  border-radius: var(--card-radius);

  &__line {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-1) var(--space-4);
    font-size: var(--font-aux);
    color: var(--el-text-color-regular);
  }

  &__trip {
    color: var(--el-text-color-secondary);
  }

  &__total {
    margin-top: var(--space-2);
    font-size: var(--font-aux);
    color: var(--el-text-color-regular);

    b {
      margin-left: var(--space-1);
      font-size: var(--font-hero);
      font-weight: var(--font-weight-bold);
      font-variant-numeric: tabular-nums;
      color: var(--el-color-primary);
    }

    .gen-preview__unit {
      margin-left: var(--space-1);
    }

    em {
      margin-left: var(--space-2);
      font-size: var(--font-tip);
      font-style: normal;
      color: var(--el-text-color-secondary);
    }
  }

  &.is-negative .gen-preview__total b {
    color: var(--el-color-danger);
  }

  &__warn {
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    color: var(--el-color-danger);
  }
}

/* ---------- 详情抽屉 ---------- */
.detail-header {
  display: flex;
  gap: var(--space-2);
  align-items: center;
}

.detail-amount-card {
  display: flex;
  gap: var(--space-3);
  align-items: baseline;
  padding: var(--space-3) var(--space-4);
  margin-bottom: var(--space-3);
  background: var(--el-fill-color-light);
  border-radius: var(--card-radius);

  &__label {
    font-size: var(--font-aux);
    color: var(--el-text-color-secondary);
  }

  &__value {
    font-size: var(--font-hero);
    font-weight: var(--font-weight-bold);
    font-variant-numeric: tabular-nums;
    color: var(--el-color-danger);
  }
}

.detail-section-title {
  margin: var(--space-4) 0 var(--space-2);
  font-size: var(--font-aux);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}
</style>
