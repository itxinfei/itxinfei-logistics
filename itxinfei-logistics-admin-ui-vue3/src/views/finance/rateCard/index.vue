<template>
  <div class="page-container">
    <!-- 顶部统计卡：全量口径前端汇总（dev 量级内准确），已发布/草稿/停用可点击下钻 -->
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
            <el-form-item label="关键字" prop="keyword">
              <el-input
                v-model="query.keyword"
                class="field-w200"
                placeholder="费率卡编号 / 名称"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" class="field-w120" placeholder="全部" clearable>
                <el-option :value="RateCardStatus.PUBLISHED" label="已发布" />
                <el-option :value="RateCardStatus.DRAFT" label="草稿" />
                <el-option :value="RateCardStatus.DISABLED" label="已停用" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'finance:rate-card:save'" type="primary" :icon="Plus" @click="openForm()">
            新增费率卡
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无费率卡" />
          </template>
          <!-- 展开行：备注 / 更新时间（主表瘦身） -->
          <el-table-column type="expand">
            <template #default="scope">
              <div class="expand-row">
                <span class="expand-row__item">备注 <b>{{ (scope.row as RateCardRecord).remark || "-" }}</b></span>
                <span class="expand-row__item">
                  更新时间 <b>{{ (scope.row as RateCardRecord).updateTime ?? "-" }}</b>
                </span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="cardNo" label="编号" width="150" show-overflow-tooltip align="center" />
          <el-table-column prop="cardName" label="名称" min-width="140" show-overflow-tooltip align="center" />
          <el-table-column label="目的区域" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">{{ regionText(scope.row as RateCardRecord) }}</template>
          </el-table-column>
          <el-table-column label="生效区间" min-width="180" align="center">
            <template #default="scope">{{ effectiveRange(scope.row as RateCardRecord) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ RATE_CARD_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="220" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'finance:rate-card:save'"
                link
                type="primary"
                @click="openForm(scope.row as RateCardRecord)"
              >
                编辑
              </el-button>
              <el-button
                v-if="scope.row.status !== RateCardStatus.PUBLISHED"
                v-hasPerm="'finance:rate-card:publish'"
                link
                type="primary"
                @click="handlePublish(scope.row as RateCardRecord)"
              >
                发布
              </el-button>
              <el-button
                v-if="scope.row.status === RateCardStatus.PUBLISHED"
                v-hasPerm="'finance:rate-card:disable'"
                link
                type="danger"
                @click="handleDisable(scope.row as RateCardRecord)"
              >
                停用
              </el-button>
              <el-button
                v-if="scope.row.status === RateCardStatus.DISABLED"
                v-hasPerm="'finance:rate-card:enable'"
                link
                type="success"
                @click="handleEnable(scope.row as RateCardRecord)"
              >
                启用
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

    <!-- 新增/编辑弹窗：① 卡头与区域 ② 基础运费重量段 ③ 附加费分项 -->
    <el-dialog
      v-model="formVisible"
      :title="form.card.id ? '编辑费率卡' : '新增费率卡'"
      width="880px"
      append-to-body
      @opened="onDialogOpened"
    >
      <div class="gen-section-title">① 卡头与适用区域</div>
      <el-form ref="formRef" :model="form.card" :rules="rules" label-width="90px">
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="编号" prop="cardNo">
              <el-input v-model="form.card.cardNo" maxlength="64" :disabled="!!form.card.id" placeholder="如 RC20261220001" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="名称" prop="cardName">
              <el-input v-model="form.card.cardName" maxlength="100" placeholder="如 华东标准费率" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="8">
            <el-form-item label="省份" prop="provinceId">
              <el-select v-model="provinceId" class="w-full" placeholder="不限" clearable @change="onProvinceChange">
                <el-option v-for="p in provinces" :key="p.id" :value="String(p.id)" :label="p.name" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="目的城市" prop="receiverCityId">
              <el-select
                v-model="form.card.receiverCityId"
                class="w-full"
                placeholder="选择城市"
                clearable
                :disabled="!provinceId"
                @change="onCityChange"
              >
                <el-option v-for="c in cities" :key="c.id" :value="String(c.id)" :label="c.name" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="目的区县" prop="receiverCountyId">
              <el-select v-model="form.card.receiverCountyId" class="w-full" placeholder="空=该市全部" clearable>
                <el-option v-for="c in counties" :key="c.id" :value="String(c.id)" :label="c.name" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="生效日期" prop="effectiveFrom">
              <el-date-picker v-model="form.card.effectiveFrom" type="date" value-format="YYYY-MM-DD" class="w-full" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="失效日期" prop="effectiveTo">
              <el-date-picker
                v-model="form.card.effectiveTo"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="空=长期有效"
                class="w-full"
              />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.card.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>

      <div class="gen-section-title">
        ② 基础运费重量段
        <el-button class="section-action" type="primary" link :icon="Plus" @click="addBaseItem">添加重量段</el-button>
      </div>
      <el-table :data="baseItems" border size="small" class="item-table">
        <el-table-column label="下限(kg)" width="120" align="center">
          <template #default="scope">
            <el-input-number
              v-model="scope.row.weightMin"
              :min="0"
              :precision="3"
              :step="1"
              controls-position="right"
              class="cell-input"
            />
          </template>
        </el-table-column>
        <el-table-column label="上限(kg)" width="130" align="center">
          <template #default="scope">
            <el-input-number
              v-model="scope.row.weightMax"
              :min="0"
              :precision="3"
              :step="1"
              controls-position="right"
              class="cell-input"
            />
            <span class="cell-tip">空=不封顶</span>
          </template>
        </el-table-column>
        <el-table-column label="计价方式" width="120" align="center">
          <template #default="scope">
            <el-select v-model="scope.row.priceType" class="cell-select">
              <el-option
                v-for="(label, value) in RATE_CARD_PRICE_TYPE_LABELS"
                :key="value"
                :value="Number(value)"
                :label="label"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="单价(元)" width="130" align="center">
          <template #default="scope">
            <el-input-number
              v-model="scope.row.price"
              :min="0.01"
              :precision="2"
              :step="1"
              controls-position="right"
              class="cell-input"
            />
          </template>
        </el-table-column>
        <el-table-column label="折扣" width="120" align="center">
          <template #default="scope">
            <el-input-number
              v-model="scope.row.discount"
              :min="0.01"
              :max="1"
              :precision="2"
              :step="0.05"
              controls-position="right"
              class="cell-input"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
            <el-button link type="danger" @click="removeItem(scope.row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="未配置重量段（保存草稿可不配，发布前至少一条）" :image-size="60" />
        </template>
      </el-table>

      <div class="gen-section-title">
        ③ 附加费分项
        <el-button class="section-action" type="primary" link :icon="Plus" @click="addFeeItem">添加附加费</el-button>
      </div>
      <el-table :data="feeItems" border size="small" class="item-table">
        <el-table-column label="费用项" min-width="160" align="center">
          <template #default="scope">
            <el-select v-model="scope.row.feeCode" class="cell-select" placeholder="选择费用项">
              <el-option
                v-for="f in enabledFeeItems"
                :key="f.feeCode"
                :value="f.feeCode"
                :label="`${f.feeName}（${f.feeCode}）`"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="计费方式" width="140" align="center">
          <template #default="scope">
            <el-select v-model="scope.row.calcType" class="cell-select">
              <el-option
                v-for="(label, value) in CALC_TYPE_LABELS"
                :key="value"
                :value="Number(value)"
                :label="label"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="金额 / 比例" min-width="150" align="center">
          <template #default="scope">
            <el-input-number
              v-if="scope.row.calcType === FeeCalcType.FIXED"
              v-model="scope.row.fixedAmount"
              :min="0.01"
              :precision="2"
              :step="1"
              controls-position="right"
              class="cell-input"
            />
            <el-input-number
              v-else
              v-model="scope.row.ratio"
              :min="0.0001"
              :max="1"
              :precision="4"
              :step="0.01"
              controls-position="right"
              class="cell-input"
            />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
            <el-button link type="danger" @click="removeItem(scope.row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="未配置附加费（可留空，计费时按基础运费出账）" :image-size="60" />
        </template>
      </el-table>

      <div class="form-tip rate-rule-tip">
        计价优先级：客户协议价 &gt; 本费率卡 &gt; Drools 默认规则；重量段两端都含、同卡命中多段取「下限最小」，发布前校验段不可重叠。
      </div>

      <template #footer>
        <div class="dialog-footer">
          <el-button @click="formVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Plus } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import RateCardAPI, {
  RATE_CARD_PRICE_TYPE_LABELS,
  RATE_CARD_STATUS_LABELS,
  RateCardItemType,
  RateCardPriceType,
  RateCardStatus,
  type RateCardItemRecord,
  type RateCardRecord,
} from "@/api/rate-card";
import FeeItemAPI, { CALC_TYPE_LABELS, FeeCalcType, FeeItemStatus, type FeeItemRecord } from "@/api/fee-item";
import AreaAPI, { type Area } from "@/api/area";

defineOptions({ name: "RateCard" });

/** 统计快照分页上限：dev 量级内汇总准确；单量增长后应下沉后端聚合接口 */
const STATS_PAGE_SIZE = 500;

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; keyword?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<RateCardRecord[]>([]);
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
    const res = await RateCardAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      keyword: query.value.keyword?.trim() || undefined,
      status: query.value.status,
    });
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
    ensureAreaNames(list.value);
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

function statusTagType(status: number): "success" | "info" | "warning" {
  if (status === RateCardStatus.PUBLISHED) return "success";
  if (status === RateCardStatus.DISABLED) return "warning";
  return "info";
}

function effectiveRange(row: RateCardRecord): string {
  return `${row.effectiveFrom} ~ ${row.effectiveTo ?? "长期"}`;
}

// ---------- 目的区域名称解析（dict_area.id → 名称，本地缓存，缺哪个查哪个） ----------
const areaNames = reactive<Record<string, string>>({});

async function ensureAreaNames(rows: RateCardRecord[]) {
  const ids = new Set<string>();
  for (const r of rows) {
    if (r.receiverCityId) ids.add(String(r.receiverCityId));
    if (r.receiverCountyId) ids.add(String(r.receiverCountyId));
  }
  const missing = [...ids].filter((id) => !areaNames[id]);
  if (missing.length === 0) return;
  await Promise.allSettled(
    missing.map(async (id) => {
      try {
        const area = await AreaAPI.detail(Number(id));
        if (area?.name) areaNames[id] = area.name;
      } catch {
        /* 单个区划查询失败不影响列表，保留 id 原文 */
      }
    }),
  );
}

function regionText(row: RateCardRecord): string {
  const city = row.receiverCityId ? areaNames[String(row.receiverCityId)] ?? String(row.receiverCityId) : "";
  const county = row.receiverCountyId ? areaNames[String(row.receiverCountyId)] ?? String(row.receiverCountyId) : "";
  if (city && county) return `${city} · ${county}`;
  if (city) return `${city}（全部区县）`;
  return "不限";
}

// ---------- 顶部统计卡 ----------
const stats = reactive({
  total: 0,
  published: 0,
  draft: 0,
  disabled: 0,
});

async function loadStats() {
  try {
    const res = await RateCardAPI.page({ page: 1, pageSize: STATS_PAGE_SIZE });
    const rows = res?.records ?? [];
    Object.assign(stats, {
      total: rows.length,
      published: rows.filter((r) => r.status === RateCardStatus.PUBLISHED).length,
      draft: rows.filter((r) => r.status === RateCardStatus.DRAFT).length,
      disabled: rows.filter((r) => r.status === RateCardStatus.DISABLED).length,
    });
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
    key: "published",
    label: "已发布",
    value: String(stats.published),
    hint: `参与计费的费率卡 · 共 ${stats.total} 张`,
    tone: "success",
    filterable: true,
    status: RateCardStatus.PUBLISHED,
  },
  {
    key: "draft",
    label: "草稿",
    value: String(stats.draft),
    hint: "保存未发布，不参与计费",
    tone: "info",
    filterable: true,
    status: RateCardStatus.DRAFT,
  },
  {
    key: "disabled",
    label: "已停用",
    value: String(stats.disabled),
    hint: "停用后不再命中，可重新启用",
    tone: "warning",
    filterable: true,
    status: RateCardStatus.DISABLED,
  },
  {
    key: "total",
    label: "费率卡总数",
    value: String(stats.total),
    hint: "含已发布 / 草稿 / 停用",
    tone: "primary",
  },
]);

/** 统计卡点击下钻：再次点击同卡取消筛选 */
function onStatClick(card: StatCard) {
  if (!card.filterable || card.status == null) return;
  query.value.status = query.value.status === card.status ? undefined : card.status;
  query.value.page = 1;
  loadList();
}

// ---------- 新增/编辑弹窗 ----------
const formVisible = ref(false);
const saving = ref(false);
const formRef = ref<FormInstance>();

/** 明细行统一带本地 key，供增删与列表渲染稳定 */
let itemSeq = 0;
function nextKey(): string {
  itemSeq += 1;
  return `item-${Date.now()}-${itemSeq}`;
}

const emptyCard = () => ({
  id: undefined as string | undefined,
  cardNo: "",
  cardName: "",
  receiverCityId: undefined as string | undefined,
  receiverCountyId: undefined as string | undefined,
  effectiveFrom: "",
  effectiveTo: undefined as string | undefined,
  remark: "",
});

const form = reactive<{ card: ReturnType<typeof emptyCard>; items: RateCardItemRecord[] }>({
  card: emptyCard(),
  items: [],
});

const baseItems = computed(() => form.items.filter((i) => i.itemType === RateCardItemType.BASE));
const feeItems = computed(() => form.items.filter((i) => i.itemType === RateCardItemType.FEE));

const rules: FormRules = {
  cardNo: [{ required: true, message: "编号不能为空", trigger: "blur" }],
  cardName: [{ required: true, message: "名称不能为空", trigger: "blur" }],
  effectiveFrom: [{ required: true, message: "生效日期不能为空", trigger: "change" }],
};

// ---------- 费用项下拉（启用的 oms_fee_item；费率卡只允许引用启用项） ----------
const enabledFeeItems = ref<FeeItemRecord[]>([]);

async function loadFeeItems() {
  try {
    const res = await FeeItemAPI.page({ page: 1, pageSize: 100, status: FeeItemStatus.ENABLED });
    enabledFeeItems.value = res?.records ?? [];
  } catch {
    // 费用项加载失败时下拉为空，保存时由后端二次校验并提示
    enabledFeeItems.value = [];
  }
}

// ---------- 行政区划级联（省 → 市 → 区县；区/县可选，城市必选） ----------
const provinces = ref<Area[]>([]);
const cities = ref<Area[]>([]);
const counties = ref<Area[]>([]);
const provinceId = ref<string | undefined>(undefined);

async function loadProvinces() {
  try {
    provinces.value = await AreaAPI.children();
  } catch {
    provinces.value = [];
  }
}

async function onProvinceChange() {
  form.card.receiverCityId = undefined;
  form.card.receiverCountyId = undefined;
  cities.value = [];
  counties.value = [];
  if (provinceId.value) {
    try {
      cities.value = await AreaAPI.children(Number(provinceId.value));
    } catch {
      cities.value = [];
    }
  }
}

async function onCityChange() {
  form.card.receiverCountyId = undefined;
  counties.value = [];
  if (form.card.receiverCityId) {
    try {
      counties.value = await AreaAPI.children(Number(form.card.receiverCityId));
    } catch {
      counties.value = [];
    }
  }
}

/** 编辑态回填区域级联：由城市反查省份，再拉城市/区县列表 */
async function fillAreaCascade(cityId?: string | null, countyId?: string | null) {
  provinceId.value = undefined;
  cities.value = [];
  counties.value = [];
  if (!cityId) return;
  try {
    const city = await AreaAPI.detail(Number(cityId));
    if (city?.parentId != null) {
      provinceId.value = String(city.parentId);
      cities.value = await AreaAPI.children(city.parentId);
    }
    if (countyId) {
      counties.value = await AreaAPI.children(Number(cityId));
    }
  } catch {
    /* 回填失败时保留已存 id，不影响保存 */
  }
}

function onDialogOpened() {
  // 弹窗每次打开拉取一次基础数据；编辑态区域回填在 openForm 已触发
  loadFeeItems();
}

function openForm(row?: RateCardRecord) {
  form.items = [];
  Object.assign(form.card, emptyCard(), row ? { ...row } : {});
  // 编辑态清除本地 key 缺失字段，避免老数据缺 itemType 导致分组失败
  formVisible.value = true;
  loadProvinces().then(() => fillAreaCascade(form.card.receiverCityId, form.card.receiverCountyId));
  if (row?.id) {
    RateCardAPI.detail(row.id)
      .then((detail) => {
        form.items = (detail?.items ?? []).map((i) => ({ ...i, key: nextKey() } as RateCardItemRecord));
      })
      .catch(() => {
        form.items = [];
      });
  }
}

function addBaseItem() {
  form.items.push({
    key: nextKey(),
    itemType: RateCardItemType.BASE,
    seq: form.items.length,
    weightMin: 0,
    weightMax: undefined,
    priceType: RateCardPriceType.PER_WAYBILL,
    price: undefined,
    discount: 1,
  } as RateCardItemRecord);
}

function addFeeItem() {
  form.items.push({
    key: nextKey(),
    itemType: RateCardItemType.FEE,
    seq: form.items.length,
    feeCode: "",
    calcType: FeeCalcType.FIXED,
  } as RateCardItemRecord);
}

function removeItem(row: RateCardItemRecord) {
  const idx = form.items.findIndex((i) => (i as { key?: string }).key === (row as { key?: string }).key);
  if (idx >= 0) form.items.splice(idx, 1);
}

function validateItems(): string | null {
  for (const item of baseItems.value) {
    if (item.priceType !== RateCardPriceType.PER_WAYBILL && item.priceType !== RateCardPriceType.PER_TON) {
      return "基础运费的计价方式须为 按票 或 按吨";
    }
    if (item.price == null || Number(item.price) <= 0) {
      return "基础运费单价必须大于 0";
    }
    if (item.discount == null || Number(item.discount) <= 0 || Number(item.discount) > 1) {
      return "折扣须在 (0,1] 区间（0.90=9折，1.00=无折扣）";
    }
    const min = item.weightMin == null ? 0 : Number(item.weightMin);
    const max = item.weightMax == null ? undefined : Number(item.weightMax);
    if (min < 0 || (max != null && max < 0)) {
      return "重量段不能为负数";
    }
    if (max != null && max < min) {
      return "重量段上限不能小于下限";
    }
  }
  // 重叠检查：排序后下一段下限 < 当前段上限 即重叠（首尾相接允许）
  const sorted = [...baseItems.value].sort(
    (a, b) => Number(a.weightMin ?? 0) - Number(b.weightMin ?? 0),
  );
  for (let i = 1; i < sorted.length; i += 1) {
    const prevMax = sorted[i - 1].weightMax == null ? undefined : Number(sorted[i - 1].weightMax);
    const curMin = Number(sorted[i].weightMin ?? 0);
    if (prevMax != null && curMin < prevMax) {
      return `重量段存在重叠（${sorted[i - 1].weightMin ?? 0}~${prevMax} 与 ${curMin}~${sorted[i].weightMax ?? "∞"}），请调整`;
    }
  }
  for (const item of feeItems.value) {
    if (!item.feeCode) {
      return "附加费项必须选择费用项";
    }
    if (item.calcType !== FeeCalcType.FIXED && item.calcType !== FeeCalcType.RATIO) {
      return "附加费计费方式须为 固定金额 或 按运费比例";
    }
    if (item.calcType === FeeCalcType.FIXED && (item.fixedAmount == null || Number(item.fixedAmount) <= 0)) {
      return "固定金额必须大于 0";
    }
    if (
      item.calcType === FeeCalcType.RATIO &&
      (item.ratio == null || Number(item.ratio) <= 0 || Number(item.ratio) > 1)
    ) {
      return "运费比例须在 (0,1] 区间";
    }
  }
  return null;
}

async function handleSave() {
  const valid = await formRef.value?.validate().then(
    () => true,
    () => false,
  );
  if (!valid) return;
  const errorMessage = validateItems();
  if (errorMessage) {
    ElMessage.error(errorMessage);
    return;
  }
  saving.value = true;
  try {
    const payload = {
      card: { ...form.card },
      items: form.items.map(({ key: _key, ...rest }) => ({ ...rest, seq: rest.seq ?? 0 })),
    };
    await RateCardAPI.save(payload);
    ElMessage.success("保存成功");
    formVisible.value = false;
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    saving.value = false;
  }
}

async function handlePublish(row: RateCardRecord) {
  try {
    await ElMessageBox.confirm(
      `确认发布「${row.cardName}」？发布前将校验重量段与附加费配置，通过后立即对新订单生效。`,
      "发布确认",
      { type: "warning", confirmButtonText: "确认发布", cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await RateCardAPI.publish(row.id);
    ElMessage.success("已发布");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

async function handleDisable(row: RateCardRecord) {
  try {
    await ElMessageBox.confirm(
      `确认停用「${row.cardName}」？停用后计费回落客户协议价或默认规则。`,
      "停用确认",
      { type: "warning", confirmButtonText: "确认停用", cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await RateCardAPI.disable(row.id);
    ElMessage.success("已停用");
    loadList();
    loadStats();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  }
}

async function handleEnable(row: RateCardRecord) {
  try {
    await ElMessageBox.confirm(
      `确认启用「${row.cardName}」？启用需通过发布校验，通过后恢复参与计费。`,
      "启用确认",
      { type: "info", confirmButtonText: "确认启用", cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await RateCardAPI.enable(row.id);
    ElMessage.success("已启用");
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
/* 查询控件固定宽度（原模板内联 style 收口为类） */
.field-w120 {
  width: 120px;
}

.field-w200 {
  width: 200px;
}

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
    margin-top: calc(var(--space-1) * 1.5);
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

/* ---------- 弹窗分区 ---------- */
.gen-section-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);

  &:first-child {
    margin-top: 0;
  }

  .section-action {
    font-size: var(--font-aux);
  }
}

.item-table {
  width: 100%;
}

.cell-input {
  width: 96px;
}

.cell-select {
  width: 100%;
}

.cell-tip {
  display: block;
  margin-top: calc(var(--space-1) / 2);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.form-tip {
  font-size: var(--font-tip);
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}

.rate-rule-tip {
  margin-top: var(--space-3);
}

.dialog-footer {
  display: flex;
  gap: var(--space-2);
  justify-content: flex-end;
}
</style>
