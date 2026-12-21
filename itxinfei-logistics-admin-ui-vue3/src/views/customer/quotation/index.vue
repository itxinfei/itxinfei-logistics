<template>
  <div class="page-container">
    <!-- 顶部统计：按状态分桶，点击卡片下钻筛选 -->
    <div class="stat-grid">
      <div
        v-for="card in statCards"
        :key="card.key"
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
    </div>

    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="关键词" prop="keyword">
              <el-input
                v-model="query.keyword"
                class="filter-field--keyword"
                placeholder="报价单号 / 客户名称"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="客户ID" prop="memberId">
              <el-input
                v-model="query.memberId"
                class="filter-field--member"
                placeholder="月结/企业客户 ID"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" class="filter-field--status" placeholder="全部" clearable>
                <el-option v-for="(label, value) in QUOTATION_STATUS_LABELS" :key="value" :value="Number(value)" :label="label" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:quotation:save'" type="primary" :icon="Plus" @click="openForm()">
            新增报价单
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无报价单" />
          </template>
          <el-table-column prop="quotationNo" label="报价单号" min-width="170" show-overflow-tooltip align="center" />
          <el-table-column label="客户" min-width="150" align="center">
            <template #default="scope">
              <span>{{ scope.row.memberName || "-" }}</span>
              <span class="cell-sub">{{ scope.row.memberId }}</span>
            </template>
          </el-table-column>
          <el-table-column label="计价方式" width="100" align="center">
            <template #default="scope">{{ PRICE_TYPE_LABELS[scope.row.priceType] ?? scope.row.priceType }}</template>
          </el-table-column>
          <el-table-column label="单价(元)" width="110" align="center">
            <template #default="scope"><span class="amount-num">{{ money(scope.row.price) }}</span></template>
          </el-table-column>
          <el-table-column label="有效期" min-width="200" align="center">
            <template #default="scope">
              {{ scope.row.effectiveFrom }} ~ {{ scope.row.effectiveTo ?? "长期" }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ QUOTATION_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="210" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.status === QuotationStatus.DRAFT"
                v-hasPerm="'finance:quotation:save'"
                link
                type="primary"
                @click="openForm(scope.row as QuotationRecord)"
              >
                编辑
              </el-button>
              <el-button link type="primary" @click="openPrint(scope.row as QuotationRecord)">打印</el-button>
              <el-button
                v-if="scope.row.status === QuotationStatus.DRAFT"
                v-hasPerm="'finance:quotation:convert'"
                link
                type="success"
                @click="handleConvert(scope.row as QuotationRecord)"
              >
                转协议价
              </el-button>
              <el-button
                v-if="scope.row.status === QuotationStatus.DRAFT"
                v-hasPerm="'finance:quotation:void'"
                link
                type="danger"
                @click="handleVoid(scope.row as QuotationRecord)"
              >
                作废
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

    <!-- 新增/编辑弹窗：① 价格条款 ② 报价明细（展示用，不参与计费） -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑报价单' : '新增报价单'" width="760px" append-to-body>
      <div class="gen-section-title">① 客户与价格条款</div>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" @submit.prevent>
        <el-form-item label="客户ID" prop="memberId">
          <el-input v-model="form.memberId" placeholder="月结/企业客户 ID（散客不适用）" />
        </el-form-item>
        <el-form-item label="客户名称" prop="memberName">
          <el-input v-model="form.memberName" placeholder="冗余展示用，便于报价单表头识别" maxlength="60" />
        </el-form-item>
        <el-form-item label="计价方式" prop="priceType">
          <el-select v-model="form.priceType" class="w-full">
            <el-option v-for="(label, value) in PRICE_TYPE_LABELS" :key="value" :value="Number(value)" :label="label" />
          </el-select>
        </el-form-item>
        <el-form-item label="单价(元)" prop="price">
          <el-input-number v-model="form.price" :min="0.01" :precision="2" :step="1" class="w-full" />
        </el-form-item>
        <el-form-item label="折扣" prop="discount">
          <el-input-number v-model="form.discount" :min="0.01" :max="1" :precision="2" :step="0.05" class="w-full" />
          <div class="form-tip">0.90=9折，1.00=无折扣</div>
        </el-form-item>
        <el-form-item label="重量段(kg)" prop="weightMin">
          <el-input-number
            v-model="form.weightMin"
            class="weight-field"
            :min="0"
            :precision="2"
            placeholder="下限"
            controls-position="right"
          />
          <span class="range-separator">~</span>
          <el-input-number
            v-model="form.weightMax"
            class="weight-field--max"
            :min="0"
            :precision="2"
            placeholder="上限(空=不封顶)"
            controls-position="right"
          />
          <div class="form-tip">按吨计价必须填下限，否则任意重量都会命中该报价</div>
        </el-form-item>
        <el-form-item label="生效日期" prop="effectiveFrom">
          <el-date-picker v-model="form.effectiveFrom" type="date" value-format="YYYY-MM-DD" class="w-full" />
        </el-form-item>
        <el-form-item label="失效日期" prop="effectiveTo">
          <el-date-picker
            v-model="form.effectiveTo"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="空=长期有效"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>

      <div class="gen-section-title">② 报价明细（仅用于报价单打印/导出，不参与计费）</div>
      <div class="item-editor">
        <el-table :data="items" border size="small">
          <el-table-column label="费用项名称" min-width="160" align="center">
            <template #default="scope">
              <el-input v-model="scope.row.itemName" placeholder="如：基础运费" maxlength="30" />
            </template>
          </el-table-column>
          <el-table-column label="类型" width="130" align="center">
            <template #default="scope">
              <el-select v-model="scope.row.feeType" class="w-full">
                <el-option v-for="(label, value) in FEE_TYPE_LABELS" :key="value" :value="Number(value)" :label="label" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="金额(元)" width="140" align="center">
            <template #default="scope">
              <el-input-number v-model="scope.row.amount" :min="0" :precision="2" class="w-full" controls-position="right" />
            </template>
          </el-table-column>
          <el-table-column label="备注" min-width="120" align="center">
            <template #default="scope">
              <el-input v-model="scope.row.remark" maxlength="60" />
            </template>
          </el-table-column>
          <el-table-column label="操作" width="72" align="center">
            <template #default="scope">
              <el-button link type="danger" @click="removeItem(scope.$index)">删除</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty description="尚未添加明细" :image-size="48" />
          </template>
        </el-table>
        <el-button class="item-add" :icon="Plus" @click="addItem">添加明细</el-button>
      </div>

      <div class="gen-preview">
        <div class="gen-preview__line">
          <span>单价 ¥{{ money(form.price) }}/{{ PRICE_TYPE_LABELS[Number(form.priceType)] ?? "-" }}</span>
          <span>折扣 {{ formatDiscount(Number(form.discount ?? 1)) }}</span>
          <span>明细合计 ¥{{ money(itemsTotal) }}</span>
        </div>
        <div class="gen-preview__tip">
          转协议价后订单计费优先命中该协议价；协议到期后自动回落默认规则并提示
        </div>
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="formVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 报价单打印视图（浏览器另存 PDF / 导出图片由此进入） -->
    <el-dialog v-model="printVisible" title="报价单预览" width="820px" append-to-body>
      <div v-if="printRow" class="print-area">
        <div class="print-area__head">
          <div>
            <h2 class="print-area__title">心飞物流 · 报价单</h2>
            <p class="print-area__no">单号：{{ printRow.quotationNo }}</p>
          </div>
          <div class="print-area__meta">
            <p>客户：{{ printRow.memberName || printRow.memberId }}</p>
            <p>生效日期：{{ printRow.effectiveFrom }} ~ {{ printRow.effectiveTo ?? "长期" }}</p>
            <p>开具时间：{{ today }}</p>
          </div>
        </div>

        <table class="print-area__terms">
          <tbody>
            <tr>
              <th>计价方式</th>
              <td>{{ PRICE_TYPE_LABELS[printRow.priceType] ?? printRow.priceType }}</td>
              <th>单价</th>
              <td>¥{{ money(printRow.price) }}</td>
            </tr>
            <tr>
              <th>重量段</th>
              <td>{{ weightRange(printRow) }}</td>
              <th>折扣</th>
              <td>{{ formatDiscount(Number(printRow.discount ?? 1)) }}</td>
            </tr>
          </tbody>
        </table>

        <table class="print-area__items">
          <thead>
            <tr>
              <th>序号</th>
              <th>费用项</th>
              <th>类型</th>
              <th>金额(元)</th>
              <th>备注</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(item, index) in printItems" :key="item.id ?? index">
              <td>{{ index + 1 }}</td>
              <td>{{ item.itemName }}</td>
              <td>{{ FEE_TYPE_LABELS[item.feeType] ?? item.feeType }}</td>
              <td>{{ money(item.amount) }}</td>
              <td>{{ item.remark || "-" }}</td>
            </tr>
            <tr v-if="!printItems.length">
              <td colspan="5" class="print-area__empty">无明细，以价格条款口径为准</td>
            </tr>
          </tbody>
          <tfoot>
            <tr>
              <td colspan="3">合计</td>
              <td>{{ money(printItemsTotal) }}</td>
              <td></td>
            </tr>
          </tfoot>
        </table>

        <p v-if="printRow.remark" class="print-area__remark">备注：{{ printRow.remark }}</p>
        <p class="print-area__sign">本报价单自出具之日起 30 日内有效（以协议生效日期为准）</p>
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="printVisible = false">关闭</el-button>
          <el-button type="primary" @click="doPrint">打印 / 另存 PDF</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Plus } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import QuotationAPI, {
  FEE_TYPE_LABELS,
  FeeType,
  PRICE_TYPE_LABELS,
  PriceType,
  QUOTATION_STATUS_LABELS,
  QuotationStatus,
  type QuotationItemInput,
  type QuotationRecord,
} from "@/api/quotation";

defineOptions({ name: "Quotation" });

/** 统计口径同列表分页上限；量大后应下沉后端聚合接口 */
const STATS_PAGE_SIZE = 500;

const query = ref<{ page: number; pageSize: number; memberId?: string; status?: number; keyword?: string }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<QuotationRecord[]>([]);
const total = ref(0);

function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await QuotationAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      memberId: query.value.memberId?.trim() || undefined,
      status: query.value.status,
      keyword: query.value.keyword?.trim() || undefined,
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

function formatDiscount(discount: number): string {
  if (discount == null) return "-";
  return Number(discount) === 1 ? "无" : `${Number(discount) * 10}折`;
}

function weightRange(row: QuotationRecord): string {
  if (row.weightMin == null && row.weightMax == null) return "不限";
  const min = row.weightMin ?? 0;
  const max = row.weightMax != null ? `≤${row.weightMax}` : "以上";
  return `${min}~${max}`;
}

function statusTagType(status: number): "success" | "info" | "warning" {
  if (status === QuotationStatus.CONVERTED) return "success";
  if (status === QuotationStatus.VOID) return "info";
  return "warning";
}

/* ---------- 统计卡 ---------- */
const stats = reactive({ draftCount: 0, convertedCount: 0, voidCount: 0, expiringCount: 0 });

async function loadStats() {
  try {
    const res = await QuotationAPI.page({ page: 1, pageSize: STATS_PAGE_SIZE });
    const rows = res?.records ?? [];
    const horizon = new Date();
    horizon.setDate(horizon.getDate() + 30);
    Object.assign(stats, {
      draftCount: rows.filter((r) => r.status === QuotationStatus.DRAFT).length,
      convertedCount: rows.filter((r) => r.status === QuotationStatus.CONVERTED).length,
      voidCount: rows.filter((r) => r.status === QuotationStatus.VOID).length,
      expiringCount: rows.filter(
        (r) =>
          r.status === QuotationStatus.DRAFT &&
          r.effectiveTo != null &&
          new Date(`${r.effectiveTo}T23:59:59`) <= horizon,
      ).length,
    });
  } catch {
    /* 统计失败不打断列表主流程 */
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
    key: "draft",
    label: "草稿报价",
    value: String(stats.draftCount),
    hint: "可编辑 / 可作废 / 可转协议",
    tone: "warning",
    filterable: true,
    status: QuotationStatus.DRAFT,
  },
  {
    key: "converted",
    label: "已转协议",
    value: String(stats.convertedCount),
    hint: "下单优先命中协议价",
    tone: "success",
    filterable: true,
    status: QuotationStatus.CONVERTED,
  },
  {
    key: "void",
    label: "已作废",
    value: String(stats.voidCount),
    hint: "不再参与任何业务",
    tone: "info",
    filterable: true,
    status: QuotationStatus.VOID,
  },
  {
    key: "expiring",
    label: "30 天内到期",
    value: String(stats.expiringCount),
    hint: "到期后下单回落默认规则",
    tone: "primary",
  },
]);

function onStatClick(card: StatCard) {
  if (!card.filterable || card.status == null) return;
  query.value.status = query.value.status === card.status ? undefined : card.status;
  query.value.page = 1;
  loadList();
}

/* ---------- 新增 / 编辑 ---------- */
const formVisible = ref(false);
const saving = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<Partial<QuotationRecord>>({});
const items = ref<QuotationItemInput[]>([]);

const itemsTotal = computed(() =>
  items.value.reduce((sum, item) => sum + (Number(item.amount) || 0), 0),
);

function validateWeightRange(_rule: unknown, _value: unknown, callback: (error?: Error) => void): void {
  const min = Number(form.weightMin);
  const max = Number(form.weightMax);
  if (form.weightMin != null && form.weightMax != null && Number.isFinite(min) && Number.isFinite(max) && min > max) {
    callback(new Error("重量下限不能大于上限"));
  } else {
    callback();
  }
}

/** 按吨必须给重量段下限，否则任意重量都会命中该报价（后端同口径校验） */
function validateTonWeightMin(_rule: unknown, _value: unknown, callback: (error?: Error) => void): void {
  if (Number(form.priceType) === PriceType.PER_TON && form.weightMin == null) {
    callback(new Error("按吨计价必须填写重量段下限"));
  } else {
    callback();
  }
}

const rules: FormRules = {
  memberId: [{ required: true, message: "客户ID不能为空", trigger: "blur" }],
  priceType: [{ required: true, message: "请选择计价方式", trigger: "change" }],
  price: [{ required: true, message: "单价不能为空", trigger: "blur" }],
  discount: [{ required: true, message: "折扣不能为空", trigger: "blur" }],
  effectiveFrom: [{ required: true, message: "生效日期不能为空", trigger: "change" }],
  weightMin: [
    { validator: validateWeightRange, trigger: "blur" },
    { validator: validateTonWeightMin, trigger: "blur" },
  ],
  weightMax: [{ validator: validateWeightRange, trigger: "blur" }],
};

function addItem() {
  items.value.push({
    itemName: "",
    feeType: FeeType.FREIGHT,
    amount: null,
    remark: "",
    sortNo: items.value.length + 1,
  });
}

function removeItem(index: number) {
  items.value.splice(index, 1);
  items.value.forEach((item, i) => {
    item.sortNo = i + 1;
  });
}

function openForm(row?: QuotationRecord) {
  Object.keys(form).forEach((k) => delete (form as Record<string, unknown>)[k]);
  Object.assign(form, row ?? { priceType: PriceType.PER_WAYBILL, discount: 1 });
  items.value = (row?.items ?? []).map((item, index) => ({ ...item, sortNo: index + 1 }));
  formVisible.value = true;
}

async function handleSave() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await QuotationAPI.save({
      ...form,
      items: items.value.map((item, index) => ({ ...item, sortNo: index + 1 })),
    });
    ElMessage.success("保存成功");
    formVisible.value = false;
    loadList();
    loadStats();
  } catch {
    /* 失败由拦截器统一提示；保留弹窗供修正 */
  } finally {
    saving.value = false;
  }
}

/* ---------- 转协议价 / 作废 ---------- */
async function handleConvert(row: QuotationRecord) {
  try {
    await ElMessageBox.confirm(
      `确认把报价单 ${row.quotationNo} 转为协议价？转换后立即对客户 ${row.memberId} 生效，下单计费优先命中，且不可撤销。`,
      "转协议价确认",
      { type: "warning", confirmButtonText: "确认转换", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  try {
    await QuotationAPI.convert(row.id);
  } catch {
    return;
  }
  ElMessage.success("已转协议价，新订单按协议价计费");
  loadList();
  loadStats();
}

async function handleVoid(row: QuotationRecord) {
  try {
    await ElMessageBox.confirm(`确认作废报价单 ${row.quotationNo}？作废后不可恢复。`, "作废确认", {
      type: "warning",
      confirmButtonText: "确认作废",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  try {
    await QuotationAPI.void(row.id);
  } catch {
    return;
  }
  ElMessage.success("已作废");
  loadList();
  loadStats();
}

/* ---------- 打印 / 导出 ---------- */
const printVisible = ref(false);
const printRow = ref<QuotationRecord | null>(null);
const printItems = computed<QuotationItemInput[]>(() => printRow.value?.items ?? []);
const printItemsTotal = computed(() => printItems.value.reduce((sum, item) => sum + (Number(item.amount) || 0), 0));

const today = new Date().toISOString().slice(0, 10);

function openPrint(row: QuotationRecord) {
  printRow.value = row;
  printVisible.value = true;
}

/** 自研打印兜底：浏览器打印对话框可直接「另存为 PDF」或输出图片 */
function doPrint() {
  window.print();
}

onMounted(() => {
  loadList();
  loadStats();
});
</script>

<style scoped lang="scss">
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(220px, 1fr));
  gap: var(--space-3);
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
    font-size: var(--el-font-size-small);
    color: var(--el-text-color-secondary);
  }

  &__value {
    margin-top: var(--space-1);
    font-size: var(--el-font-size-extra-large);
    font-weight: var(--el-font-weight-bold, 700);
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
    font-size: var(--el-font-size-small);
    color: var(--el-text-color-secondary);
  }
}

.cell-sub {
  display: block;
  margin-top: var(--space-1);
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-secondary);
}

.amount-num {
  font-weight: var(--el-font-weight-semibold, 600);
  font-variant-numeric: tabular-nums;
  color: var(--el-text-color-primary);
}

.filter-field--keyword {
  width: 200px;
}

.filter-field--member {
  width: 200px;
}

.filter-field--status {
  width: 130px;
}

.weight-field {
  width: 150px;
}

.weight-field--max {
  width: 190px;
}

.gen-section-title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--el-font-size-medium);
  font-weight: var(--el-font-weight-semibold, 600);
  color: var(--el-text-color-primary);

  &:first-child {
    margin-top: 0;
  }
}

.form-tip {
  width: 100%;
  font-size: var(--el-font-size-small);
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}

.range-separator {
  margin: 0 var(--space-2);
  color: var(--el-text-color-secondary);
}

.item-editor {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.item-add {
  align-self: flex-start;
}

.gen-preview {
  padding: var(--space-3) var(--space-4);
  margin-top: var(--space-4);
  background: var(--el-fill-color-light);
  border-radius: var(--card-radius);

  &__line {
    display: flex;
    flex-wrap: wrap;
    gap: var(--space-1) var(--space-4);
    font-size: var(--el-font-size-base);
    color: var(--el-text-color-regular);
  }

  &__tip {
    margin-top: var(--space-2);
    font-size: var(--el-font-size-small);
    color: var(--el-text-color-secondary);
  }
}

.dialog-footer {
  display: flex;
  gap: var(--space-2);
  justify-content: flex-end;
}

/* ---------- 打印视图（A4 版式，@media print 只输出本区域） ---------- */
.print-area {
  padding: var(--space-5);
  color: var(--text-title);
  background: var(--surface-card);

  &__head {
    display: flex;
    gap: var(--space-4);
    justify-content: space-between;
    padding-bottom: var(--space-3);
    border-bottom: 2px solid #1f2329;
  }

  &__title {
    margin: 0 0 var(--space-1);
    font-size: calc(var(--font-title) + 2px);
    font-weight: 700;
  }

  &__no {
    margin: 0;
    font-size: var(--el-font-size-small);
    color: var(--text-body);
  }

  &__meta {
    font-size: var(--el-font-size-small);
    color: var(--text-body);
    text-align: right;

    p {
      margin: 0 0 var(--space-1);
    }
  }

  &__terms {
    width: 100%;
    margin: var(--space-4) 0;
    border-collapse: collapse;

    th,
    td {
      padding: var(--space-2) var(--space-3);
      font-size: var(--el-font-size-small);
      text-align: left;
      border: 1px solid #d0d5dd;
    }

    th {
      width: 18%;
      background: var(--surface-page);
    }
  }

  &__items {
    width: 100%;
    border-collapse: collapse;

    th,
    td {
      padding: var(--space-2) var(--space-3);
      font-size: var(--el-font-size-small);
      text-align: left;
      border: 1px solid #d0d5dd;
    }

    thead th {
      background: var(--surface-page);
    }

    tfoot td {
      font-weight: 700;
    }

    .print-area__empty {
      color: var(--text-caption);
      text-align: center;
    }
  }

  &__remark {
    margin: var(--space-3) 0 0;
    font-size: var(--el-font-size-small);
  }

  &__sign {
    margin: var(--space-5) 0 0;
    font-size: var(--el-font-size-small);
    color: var(--text-body);
    text-align: right;
  }
}

@media print {
  body * {
    visibility: hidden;
  }

  .print-area,
  .print-area * {
    visibility: visible;
  }

  .print-area {
    position: absolute;
    inset: 0;
    padding: 0;
  }

  @page {
    size: A4;
    /* stylelint-disable-next-line scale-unlimited/declaration-strict-value -- 纸张物理边距，mm 不属于间距 token 阶梯 */
    margin: 12mm;
  }
}
</style>
