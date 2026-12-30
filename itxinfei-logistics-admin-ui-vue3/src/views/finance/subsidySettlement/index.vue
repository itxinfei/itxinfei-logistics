<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（左筛选右主操作，member 基准范式） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="结算单号" prop="settleNo">
              <el-input
                v-model="query.settleNo"
                placeholder="BT 结算单号"
                clearable
                class="field-w170"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="账期" prop="statMonth">
              <el-date-picker
                v-model="query.statMonth"
                type="month"
                placeholder="选择月份"
                value-format="YYYY-MM"
                class="field-w140"
              />
            </el-form-item>
            <el-form-item label="网点" prop="orgId">
              <el-tree-select
                v-model="query.orgId"
                :data="orgTree"
                :props="orgTreeProps"
                node-key="id"
                check-strictly
                filterable
                clearable
                placeholder="全部网点"
                class="field-w200"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in SUBSIDY_SETTLEMENT_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:subsidy:settlement:calculate'" type="primary" :icon="Refresh" @click="openCalculate">
            生成/重算月结
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无补贴结算单">
              <span class="empty-hint">补贴月结每月 1 日 02:00 由定时任务自动生成，也可点上方「生成/重算月结」手动触发。</span>
            </el-empty>
          </template>
          <el-table-column prop="settleNo" label="结算单号" min-width="150" show-overflow-tooltip align="center" />
          <el-table-column prop="orgName" label="网点" min-width="150" show-overflow-tooltip align="center" />
          <el-table-column prop="statMonth" label="账期" width="90" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.statMonth || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="pieceCount" label="妥投件数" width="90" align="center" />
          <el-table-column label="单件金额(元)" width="110" align="center">
            <template #default="scope">{{ money(scope.row.unitAmount) }}</template>
          </el-table-column>
          <el-table-column label="补贴金额(元)" width="120" align="center">
            <template #default="scope">
              <span class="amount-strong page-cell-nowrap">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" size="small" effect="light">
                {{ SUBSIDY_SETTLEMENT_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="生成时间" width="165" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.createTime ?? "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="110" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button
                  v-hasPerm="'finance:subsidy:settlement:detail'"
                  link
                  type="primary"
                  size="small"
                  @click="openDetail(scope.row as SubsidySettlementRecord)"
                >
                  详情
                </el-button>
                <el-button
                  v-if="scope.row.status === SubsidySettlementStatus.PENDING"
                  v-hasPerm="'finance:subsidy:settlement:approve'"
                  link
                  type="success"
                  size="small"
                  @click="handleApprove(scope.row as SubsidySettlementRecord)"
                >
                  审核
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

    <!-- 生成/重算弹窗：按月触发，重算只覆盖待审单 -->
    <el-dialog v-model="calculateVisible" title="生成/重算补贴月结" width="520px" append-to-body @closed="resetCalculate">
      <el-form label-width="80px" @submit.prevent>
        <el-form-item label="账期" required>
          <el-date-picker
            v-model="calculateMonth"
            type="month"
            placeholder="选择月份（缺省=上一自然月）"
            value-format="YYYY-MM"
            class="w-full"
          />
        </el-form-item>
      </el-form>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="重算口径"
        description="同一网点同一账期重算会先软删旧单再重插，幂等不重复累加；已审（已审状态）的结算单不会被覆盖，会跳过。"
      />
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="calculateVisible = false">取消</el-button>
          <el-button type="primary" :loading="calculating" @click="handleCalculate">开始计算</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 详情抽屉（读操作居右，L1 = min(640px, 92%)） -->
    <el-drawer v-model="detailVisible" size="min(640px, 92%)" append-to-body>
      <template #header>
        <div class="detail-header">
          <span>结算单详情{{ detail ? ` · ${detail.settlement.settleNo}` : "" }}</span>
          <el-tag v-if="detail" :type="statusTagType(detail.settlement.status)" size="small" effect="light">
            {{ SUBSIDY_SETTLEMENT_STATUS_LABELS[detail.settlement.status] ?? detail.settlement.status }}
          </el-tag>
        </div>
      </template>
      <div v-if="detail" v-loading="detailLoading">
        <div class="detail-amount-card">
          <span class="detail-amount-card__label">补贴金额</span>
          <span class="detail-amount-card__value">¥{{ money(detail.settlement.amount) }}</span>
        </div>
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="网点">{{ detail.settlement.orgName ?? detail.settlement.orgId }}</el-descriptions-item>
          <el-descriptions-item label="账期">{{ detail.settlement.statMonth }}</el-descriptions-item>
          <el-descriptions-item label="命中规则">{{ detail.settlement.ruleName ?? detail.settlement.ruleId }}</el-descriptions-item>
          <el-descriptions-item label="妥投件数">{{ detail.settlement.pieceCount }}</el-descriptions-item>
          <el-descriptions-item label="单件金额(元)">{{ money(detail.settlement.unitAmount) }}</el-descriptions-item>
          <el-descriptions-item label="计算式">
            {{ money(detail.settlement.unitAmount) }} × {{ detail.settlement.pieceCount }} =
            {{ money(detail.settlement.amount) }}
          </el-descriptions-item>
          <el-descriptions-item label="生成时间" :span="2">{{ detail.settlement.createTime ?? "-" }}</el-descriptions-item>
          <el-descriptions-item v-if="detail.settlement.auditRemark" label="审核备注" :span="2">
            {{ detail.settlement.auditRemark }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.settlement.remark" label="备注" :span="2">
            {{ detail.settlement.remark }}
          </el-descriptions-item>
        </el-descriptions>

        <div class="detail-section-title">派件明细（{{ detail.details?.length ?? 0 }} 件）</div>
        <AppTable :data="detail.details ?? []" border size="small" max-height="360">
          <template #empty>
            <el-empty description="无派件明细" :image-size="60" />
          </template>
          <el-table-column prop="orderId" label="订单ID" min-width="150" show-overflow-tooltip align="center" />
          <el-table-column prop="pickupDispatchTaskId" label="末端任务ID" min-width="150" show-overflow-tooltip align="center" />
          <el-table-column prop="signTime" label="妥投时间" width="165" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.signTime ?? "-" }}</span>
            </template>
          </el-table-column>
        </AppTable>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import OrgAPI, { type OrgNode } from "@/api/org";
import {
  SUBSIDY_SETTLEMENT_STATUS_LABELS,
  SubsidySettlementAPI,
  SubsidySettlementStatus,
  type SubsidySettlementDetailRecord,
  type SubsidySettlementRecord,
} from "@/api/subsidy";

defineOptions({ name: "SubsidySettlement" });

/** 查询与列表状态 */
const query = ref<{
  page: number;
  pageSize: number;
  settleNo?: string;
  statMonth?: string;
  orgId?: number;
  status?: number;
}>({ page: 1, pageSize: 10 });

const loading = ref(false);
const loadError = ref(false);
const list = ref<SubsidySettlementRecord[]>([]);
const total = ref(0);

/** 网点树（补贴覆盖县/镇/村，故取完整组织树而非自提点下拉） */
const orgTree = ref<OrgNode[]>([]);
const orgTreeProps = { label: "name", value: "id", children: "children" } as const;

async function loadOrgTree() {
  try {
    orgTree.value = (await OrgAPI.getTree()) ?? [];
  } catch {
    orgTree.value = [];
  }
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await SubsidySettlementAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      settleNo: query.value.settleNo?.trim() || undefined,
      statMonth: query.value.statMonth || undefined,
      orgId: query.value.orgId != null ? String(query.value.orgId) : undefined,
      status: query.value.status,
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
  loadList();
}

function money(value: number | null | undefined): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function statusTagType(status: number): "warning" | "success" | "info" {
  if (status === SubsidySettlementStatus.PENDING) return "warning";
  if (status === SubsidySettlementStatus.AUDITED) return "success";
  return "info";
}

/** ---------- 生成/重算月结 ---------- */
const calculateVisible = ref(false);
const calculating = ref(false);
const calculateMonth = ref<string>();

function openCalculate() {
  calculateMonth.value = undefined;
  calculateVisible.value = true;
}

function resetCalculate() {
  calculateMonth.value = undefined;
}

async function handleCalculate() {
  calculating.value = true;
  try {
    const summary = await SubsidySettlementAPI.calculate(calculateMonth.value);
    ElMessage.success(
      `月结完成：${summary?.month ?? ""} 候选网点 ${summary?.orgTotal ?? 0} 个，出单 ${summary?.settledCount ?? 0} 张，金额 ¥${money(summary?.totalAmount)}` +
        (summary?.belowThresholdCount ? `；未达门槛 ${summary.belowThresholdCount} 个` : "") +
        (summary?.noRuleCount ? `；无规则 ${summary.noRuleCount} 个` : "") +
        (summary?.skippedAuditedCount ? `；已审跳过 ${summary.skippedAuditedCount} 张` : ""),
    );
    calculateVisible.value = false;
    loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    calculating.value = false;
  }
}

/** ---------- 详情抽屉（读操作居右） ---------- */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<{ settlement: SubsidySettlementRecord; details: SubsidySettlementDetailRecord[] } | null>(null);

async function openDetail(row: SubsidySettlementRecord) {
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = null;
  try {
    detail.value = await SubsidySettlementAPI.detail(row.id);
  } catch {
    // 失败提示由请求拦截器统一弹出，此处保留空态便于重试
  } finally {
    detailLoading.value = false;
  }
}

/** 审核（0→1，备注选填，不可回退） */
async function handleApprove(row: SubsidySettlementRecord) {
  const result = await ElMessageBox.prompt(
    `补贴金额 ¥${money(row.amount)}，审核后不可再被重算覆盖。备注选填。`,
    `审核补贴结算单 ${row.settleNo}`,
    {
      type: "warning",
      inputPlaceholder: "选填",
      inputValue: "",
      confirmButtonText: "通过",
      cancelButtonText: "取消",
    },
  ).catch(() => null);
  if (!result) return;
  try {
    await SubsidySettlementAPI.approve(row.id, result.value?.trim() || undefined);
    ElMessage.success("已审核通过");
    loadList();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

onMounted(() => {
  loadOrgTree();
  loadList();
});
</script>

<style scoped lang="scss">
.empty-hint {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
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
    color: var(--el-color-primary);
  }
}

.detail-section-title {
  margin: var(--space-4) 0 var(--space-2);
  font-size: var(--font-aux);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

/* ---------- 金额列 ---------- */
.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-primary);
}
</style>
