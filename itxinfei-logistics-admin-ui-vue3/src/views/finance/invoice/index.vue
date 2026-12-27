<template>
  <div class="page-container">
    <!-- 顶部统计卡：全量口径前端汇总（dev 量级内准确；量大后应下沉后端聚合接口，不含作废），三状态可点击下钻 -->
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
            <el-form-item label="客户ID" prop="customerId">
              <el-input
                v-model="query.customerId"
                placeholder="客户 ID（散客=GUEST）"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w130">
                <el-option v-for="(label, value) in INVOICE_STATUS_LABELS" :key="value" :value="Number(value)" :label="label" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:invoice:apply'" type="primary" :icon="Plus" @click="openApply">
            申请开票
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无发票记录" />
          </template>
          <!-- 展开行：税号 / 邮寄地址 / 作废原因 / 备注（主表瘦身） -->
          <el-table-column type="expand">
            <template #default="scope">
              <div class="expand-row">
                <span class="expand-row__item">税号 <b>{{ (scope.row as InvoiceRecord).taxNo || "-" }}</b></span>
                <span class="expand-row__item">邮寄地址 <b>{{ (scope.row as InvoiceRecord).mailAddress || "-" }}</b></span>
                <span v-if="scope.row.status === InvoiceStatus.VOIDED" class="expand-row__item">
                  作废原因 <b>{{ (scope.row as InvoiceRecord).voidReason || "-" }}</b>
                </span>
                <span v-if="scope.row.invoiceKind === InvoiceKind.RED" class="expand-row__item">
                  红冲原因 <b>{{ (scope.row as InvoiceRecord).redReason || "-" }}</b>
                </span>
                <span v-if="scope.row.invoiceKind === InvoiceKind.RED" class="expand-row__item">
                  冲销原票 <b>{{ (scope.row as InvoiceRecord).originalInvoiceId || "-" }}</b>
                </span>
                <span class="expand-row__item">备注 <b>{{ (scope.row as InvoiceRecord).remark || "-" }}</b></span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="发票号" min-width="140" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as InvoiceRecord).invoiceNo || "-" }}</template>
          </el-table-column>
          <el-table-column label="客户" min-width="124" show-overflow-tooltip align="center">
            <template #default="scope">
              {{ (scope.row as InvoiceRecord).customerName
                ? `${(scope.row as InvoiceRecord).customerName}（${(scope.row as InvoiceRecord).customerId}）`
                : (scope.row as InvoiceRecord).customerId }}
            </template>
          </el-table-column>
          <el-table-column label="开票金额(元)" width="118" align="center">
            <template #default="scope">
              <span class="amount-strong">{{ money(scope.row.amount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="票种" width="110" align="center" show-overflow-tooltip>
            <template #default="scope">{{ INVOICE_TYPE_LABELS[scope.row.type] ?? scope.row.type }}</template>
          </el-table-column>
          <el-table-column label="状态" width="86" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ INVOICE_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="invoiceTime" label="开具时间" width="148" align="center">
            <template #default="scope">{{ (scope.row as InvoiceRecord).invoiceTime ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center">
            <template #default="scope">
              <!-- 行内收敛为「1 主操作 + 更多」：开具是财务主流程动作，其余收进下拉不丢能力 -->
              <el-button
                v-if="canIssue(scope.row as InvoiceRecord)"
                link
                type="success"
                @click="handleIssue(scope.row as InvoiceRecord)"
              >
                开具
              </el-button>
              <el-dropdown
                trigger="click"
                @command="(command: string) => onRowCommand(command, scope.row as InvoiceRecord)"
              >
                <el-button link type="primary" @click.stop>
                  更多<el-icon class="row-more__icon"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="canSubmit(scope.row as InvoiceRecord)" command="submit">
                      提交申请
                    </el-dropdown-item>
                    <el-dropdown-item v-if="canMail(scope.row as InvoiceRecord)" command="mail">
                      邮寄
                    </el-dropdown-item>
                    <el-dropdown-item v-if="canRed(scope.row as InvoiceRecord)" command="red">
                      红冲
                    </el-dropdown-item>
                    <el-dropdown-item v-if="canVoid(scope.row as InvoiceRecord)" command="void" divided>
                      作废
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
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

    <!-- 申请开票弹窗：分区引导（关联账单 → 发票信息 → 开票预览） -->
    <el-dialog v-model="applyVisible" title="申请开票" width="560px" append-to-body @closed="resetApply">
      <div class="gen-section-title">① 关联账单</div>
      <el-form ref="applyFormRef" :model="applyForm" :rules="applyRules" label-width="90px" @submit.prevent>
        <el-form-item label="账单" prop="billId">
          <el-select
            v-model="applyForm.billId"
            filterable
            :loading="billsLoading"
            placeholder="选择已确认账单"
            class="w-full"
          >
            <el-option
              v-for="b in confirmedBills"
              :key="b.id"
              :value="b.id"
              :label="`${b.billNo}（${b.customerId}，¥${money(b.totalAmount)}）`"
            />
          </el-select>
          <el-alert
            v-if="!billsLoading && !confirmedBills.length"
            type="info"
            :closable="false"
            show-icon
            class="gen-empty-alert"
            title="暂无可开票的已确认账单"
            description="请先在「运费账单」完成对账并确认，确认后的账单才能申请开票。"
          />
        </el-form-item>
      </el-form>

      <div class="gen-section-title">② 发票信息</div>
      <el-form :model="applyForm" label-width="90px" @submit.prevent>
        <el-form-item label="票种" prop="type">
          <el-radio-group v-model="applyForm.type">
            <el-radio v-for="(label, value) in INVOICE_TYPE_LABELS" :key="value" :value="Number(value)">{{ label }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="客户税号" prop="taxNo">
          <el-input v-model="applyForm.taxNo" placeholder="选填，专票建议填写" />
        </el-form-item>
        <el-form-item label="邮寄地址" prop="mailAddress">
          <el-input v-model="applyForm.mailAddress" placeholder="选填" />
        </el-form-item>
      </el-form>

      <!-- 开票实时预览：金额与客户取自所选账单，不可修改 -->
      <div class="gen-section-title">③ 开票预览</div>
      <div class="gen-preview">
        <div class="gen-preview__line">
          <span v-if="selectedBill">客户 {{ selectedBill.customerId }} · 账单 {{ selectedBill.billNo }}</span>
          <span v-else>选择账单后显示开票信息</span>
        </div>
        <div class="gen-preview__total">
          开票金额
          <b>{{ selectedBill ? `¥${money(selectedBill.totalAmount)}` : "-" }}</b>
          <span class="gen-preview__unit">元</span>
          <em>取自账单，不可修改</em>
        </div>
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="applyVisible = false">取消</el-button>
          <el-button type="primary" :loading="applying" @click="handleApply">申请</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Plus, ArrowDown } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import InvoiceAPI, {
  INVOICE_STATUS_LABELS,
  INVOICE_TYPE_LABELS,
  InvoiceKind,
  InvoiceStatus,
  InvoiceType,
  type InvoiceRecord,
} from "@/api/invoice";
import FreightBillAPI, { FreightBillStatus, type FreightBillRecord } from "@/api/freight-bill";
import { hasPerm } from "@/utils/auth";

defineOptions({ name: "Invoice" });

/** 统计快照分页上限：dev 量级内汇总准确；单量增长后应下沉后端聚合接口 */
const STATS_PAGE_SIZE = 500;

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; customerId?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<InvoiceRecord[]>([]);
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
    const res = await InvoiceAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      customerId: query.value.customerId?.trim() || undefined,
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

function statusTagType(status: number): "warning" | "success" | "danger" | "info" | "primary" {
  if (status === InvoiceStatus.APPLIED || status === InvoiceStatus.REQUESTED) return "warning";
  if (status === InvoiceStatus.ISSUED || status === InvoiceStatus.MAILED) return "success";
  if (status === InvoiceStatus.VOIDED) return "danger";
  if (status === InvoiceStatus.RED) return "info";
  return "info";
}

/** ---------- 顶部统计卡（不含作废） ---------- */
const stats = reactive({
  total: 0,
  totalAmount: 0,
  appliedCount: 0,
  appliedAmount: 0,
  requestedCount: 0,
  requestedAmount: 0,
  issuedCount: 0,
  issuedAmount: 0,
});

async function loadStats() {
  try {
    const res = await InvoiceAPI.page({ page: 1, pageSize: STATS_PAGE_SIZE });
    const rows = res?.records ?? [];
    // 红票是冲销凭证，张数口径只算蓝票；金额口径按净额（蓝票 - 红票，已红冲的一蓝一红自然相抵为 0）
    const valid = rows.filter((r) => r.status !== InvoiceStatus.VOIDED);
    const blue = valid.filter((r) => r.invoiceKind !== InvoiceKind.RED);
    // 累计字段必须显式归零：{...stats} 会带入上次快照，否则每次刷新在上次结果上叠加（2026-12-10 修复）
    const acc = {
      ...stats,
      total: blue.length,
      totalAmount: 0,
      appliedCount: 0,
      appliedAmount: 0,
      requestedCount: 0,
      requestedAmount: 0,
      issuedCount: 0,
      issuedAmount: 0,
    };
    for (const r of valid) {
      acc.totalAmount += Number(r.amount ?? 0);
    }
    for (const r of blue) {
      const amount = Number(r.amount ?? 0);
      if (r.status === InvoiceStatus.APPLIED) {
        acc.appliedCount += 1;
        acc.appliedAmount += amount;
      } else if (r.status === InvoiceStatus.REQUESTED) {
        acc.requestedCount += 1;
        acc.requestedAmount += amount;
      } else if (r.status === InvoiceStatus.ISSUED) {
        acc.issuedCount += 1;
        acc.issuedAmount += amount;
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
  status?: number;
}

const statCards = computed<StatCard[]>(() => [
  {
    key: "applied",
    label: "待申请",
    value: String(stats.appliedCount),
    hint: `待申请金额 ¥${money(stats.appliedAmount)}`,
    tone: "warning",
    filterable: true,
    status: InvoiceStatus.APPLIED,
  },
  {
    key: "requested",
    label: "已申请待开具",
    value: String(stats.requestedCount),
    hint: `待开具金额 ¥${money(stats.requestedAmount)}`,
    tone: "primary",
    filterable: true,
    status: InvoiceStatus.REQUESTED,
  },
  {
    key: "issued",
    label: "已开具待邮寄",
    value: String(stats.issuedCount),
    hint: `开票金额 ¥${money(stats.issuedAmount)}`,
    tone: "success",
    filterable: true,
    status: InvoiceStatus.ISSUED,
  },
  {
    key: "totalAmount",
    label: "开票总额",
    value: `¥${money(stats.totalAmount)}`,
    hint: `共 ${stats.total} 张（不含作废/红票）`,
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

/** ---------- 申请开票弹窗 ---------- */
const applyVisible = ref(false);
const applying = ref(false);
const billsLoading = ref(false);
const applyFormRef = ref<FormInstance>();
const applyForm = reactive<{ billId: string | undefined; type: InvoiceType; taxNo: string; mailAddress: string }>({
  billId: undefined,
  type: InvoiceType.GENERAL,
  taxNo: "",
  mailAddress: "",
});

const applyRules: FormRules = {
  billId: [{ required: true, message: "请选择关联账单", trigger: "change" }],
};

/** 已确认账单（status=1，供申请开票选择；同账单重复申请由后端幂等拒绝） */
const confirmedBills = ref<FreightBillRecord[]>([]);

const selectedBill = computed(
  () => confirmedBills.value.find((b) => String(b.id) === String(applyForm.billId)) ?? null,
);

function resetApply() {
  applyForm.billId = undefined;
  applyForm.type = InvoiceType.GENERAL;
  applyForm.taxNo = "";
  applyForm.mailAddress = "";
  confirmedBills.value = [];
}

async function openApply() {
  resetApply();
  applyVisible.value = true;
  billsLoading.value = true;
  try {
    const res = await FreightBillAPI.page({ page: 1, pageSize: 50, status: FreightBillStatus.CONFIRMED });
    confirmedBills.value = res?.records ?? [];
  } catch {
    confirmedBills.value = [];
  } finally {
    billsLoading.value = false;
  }
}

async function handleApply() {
  const valid = await applyFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;
  applying.value = true;
  try {
    await InvoiceAPI.apply({
      billId: applyForm.billId!,
      type: applyForm.type,
      taxNo: applyForm.taxNo.trim() || undefined,
      mailAddress: applyForm.mailAddress.trim() || undefined,
    });
    ElMessage.success("开票申请已提交");
    applyVisible.value = false;
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    applying.value = false;
  }
}

/* ---------- 行内动作显隐（前端仅控 UI，后端 @SaCheckPermission 兜底） ---------- */

const canSubmit = (row: InvoiceRecord): boolean =>
  row.status === InvoiceStatus.APPLIED && hasPerm("finance:invoice:submit");
const canIssue = (row: InvoiceRecord): boolean =>
  (row.status === InvoiceStatus.APPLIED || row.status === InvoiceStatus.REQUESTED) &&
  hasPerm("finance:invoice:issue");
const canMail = (row: InvoiceRecord): boolean =>
  row.status === InvoiceStatus.ISSUED && hasPerm("finance:invoice:mail");
const canRed = (row: InvoiceRecord): boolean =>
  row.invoiceKind !== InvoiceKind.RED &&
  (row.status === InvoiceStatus.ISSUED || row.status === InvoiceStatus.MAILED) &&
  hasPerm("finance:invoice:red");
const canVoid = (row: InvoiceRecord): boolean =>
  row.status !== InvoiceStatus.VOIDED &&
  row.status !== InvoiceStatus.RED &&
  hasPerm("finance:invoice:void");

/**
 * 行内「更多」下拉的命令分发
 *
 * @param command 命令名
 * @param row 当前发票行
 */
function onRowCommand(command: string, row: InvoiceRecord): void {
  switch (command) {
    case "submit":
      void handleSubmit(row);
      break;
    case "mail":
      void handleMail(row);
      break;
    case "red":
      void handleRed(row);
      break;
    case "void":
      void handleVoid(row);
      break;
    default:
      break;
  }
}

/** 提交申请（1待申请 → 2已申请） */
async function handleSubmit(row: InvoiceRecord) {  try {
    await ElMessageBox.confirm("确认提交该开票申请？提交后状态变为「已申请」，可继续开具。", "提交申请", {
      type: "info",
      confirmButtonText: "确认提交",
      cancelButtonText: "取消",
    });
  } catch {
    // 用户取消
    return;
  }
  try {
    await InvoiceAPI.submit(row.id);
    ElMessage.success("已提交申请");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** 开具（待申请/已申请 → 已开具） */
async function handleIssue(row: InvoiceRecord) {
  try {
    await ElMessageBox.confirm(
      `确认开具该发票（¥${money(row.amount)}）？测试环境将生成自编发票号（TEST- 前缀）。`,
      "开具发票",
      { type: "warning", confirmButtonText: "确认开具", cancelButtonText: "取消" },
    );
  } catch {
    // 用户取消
    return;
  }
  try {
    await InvoiceAPI.issue(row.id);
    ElMessage.success("发票已开具");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** 邮寄（已开具 → 已邮寄） */
async function handleMail(row: InvoiceRecord) {
  try {
    await ElMessageBox.confirm("确认标记该发票为已邮寄？", "邮寄发票", {
      type: "info",
      confirmButtonText: "确认邮寄",
      cancelButtonText: "取消",
    });
  } catch {
    // 用户取消
    return;
  }
  try {
    await InvoiceAPI.mail(row.id);
    ElMessage.success("发票已标记邮寄");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** 作废（→5，原因必填，不可逆） */
async function handleVoid(row: InvoiceRecord) {
  let value: string;
  try {
    const result = await ElMessageBox.prompt("作废原因（必填）", `作废发票 ${row.invoiceNo || row.id}`, {
      type: "warning",
      inputValidator: (v: string) => (v && v.trim() ? true : "作废原因不能为空"),
      confirmButtonText: "确认作废",
      cancelButtonText: "取消",
    });
    value = result.value.trim();
  } catch {
    // 用户取消
    return;
  }
  try {
    await InvoiceAPI.void(row.id, value);
    ElMessage.success("发票已作废");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

/** 红冲（出一张红字发票，金额=-原票；原票转「已红冲」，金额与发票号不改） */
async function handleRed(row: InvoiceRecord) {
  let value: string;
  try {
    const result = await ElMessageBox.prompt(
      `将按原票金额 ¥${money(row.amount)} 生成一张等额红字发票（¥${money(-Number(row.amount ?? 0))}），原票转为「已红冲」且金额不可修改。红冲原因（必填）：`,
      `红冲发票 ${row.invoiceNo || row.id}`,
      {
        type: "warning",
        inputValidator: (v: string) => (v && v.trim() ? true : "红冲原因不能为空"),
        confirmButtonText: "确认红冲",
        cancelButtonText: "取消",
      },
    );
    value = result.value.trim();
  } catch {
    // 用户取消
    return;
  }
  try {
    await InvoiceAPI.red(row.id, value);
    ElMessage.success("红字发票已生成");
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
/* 「更多」下拉的箭头，与文字留一点呼吸 */
.row-more__icon {
  margin-left: var(--space-1);
  font-size: var(--font-tip);
}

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

/* ---------- 展开行 ---------- */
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
    color: var(--el-text-color-primary);
  }
}

/* ---------- 弹窗分区与预览 ---------- */
.gen-section-title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);

  &:first-child {
    margin-top: 0;
  }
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

  &__total {
    margin-top: var(--space-2);
    font-size: var(--font-aux);
    color: var(--el-text-color-regular);

    b {
      margin-left: var(--space-1);
      font-size: var(--font-title);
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
}

.amount-strong {
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--el-color-danger);
}
</style>
