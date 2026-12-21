<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!--
        工具条（member 基准范式）：左侧查询条件，右侧监管导出。
        注意：.page-content .el-card__body 是 3 行网格（auto / max-content / auto = 工具条 / 表格 / 分页），
        卡片内直接子元素必须正好 3 个；导出区曾单独成一个 div 放在分页之后，会落进隐式第 4 行，
        实际渲染成分页下面多出一排“导出时间范围 + 导出 CSV”，所以合并进同一个工具条。
        窄屏（1280 及 150% 缩放）左右两组会换行，靠 decision-log__toolbar 的 flex-wrap 兜住，不产生横向滚动。
      -->
      <div class="page-toolbar decision-log__toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="决策类型" prop="businessType">
              <el-select v-model="query.businessType" placeholder="全部类型" clearable class="field-w160">
                <el-option
                  v-for="(label, value) in DECISION_TYPE_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="业务单据ID" prop="businessId">
              <el-input
                v-model="query.businessId"
                placeholder="订单 id"
                clearable
                class="field-w200"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>

        <!--
          监管导出：按类型/单据/时间范围导出 CSV（时间范围仅作用于导出，page 端点无时间过滤参数）。
          整组随 finance:decision:export 权限出现/消失——只藏按钮会剩一个没用的日期选择器。
          日期选择器用组件默认宽度（350），写固定宽度类也压不下去（被 el-date-editor--daterange 覆盖）。
        -->
        <div v-if="canExport" class="page-toolbar__right">
          <el-date-picker
            v-model="exportRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            aria-label="导出时间范围"
          />
          <el-button type="primary" :loading="exporting" @click="handleExport">导出 CSV</el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <!--
          失败态放在表格外面画：AppTable 目前只透传默认插槽，#empty 具名插槽会被丢掉，
          写在里面的「加载失败/重试」永远不渲染（实测表格只显示默认「暂无数据」）。
          空态文案走 el-table 的 empty-text 属性（经 AppTable 的 $attrs 透传，可用）。
        -->
        <el-result
          v-if="loadError"
          icon="warning"
          title="加载失败"
          sub-title="决策留痕没取到数据，请重试"
        >
          <template #extra>
            <el-button type="primary" @click="loadList">重试</el-button>
          </template>
        </el-result>

        <AppTable
          v-else
          v-loading="loading"
          :data="list"
          empty-text="暂无决策留痕"
          class="page-table"
          border
        >
          <el-table-column label="决策类型" width="110" align="center">
            <template #default="scope">
              <el-tag :type="typeTagType(scope.row.businessType)" effect="plain">
                {{ DECISION_TYPE_LABELS[scope.row.businessType as DecisionType] ?? scope.row.businessType }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="businessId" label="业务单据ID" min-width="180" show-overflow-tooltip align="center"/>
          <el-table-column label="枚举理由" min-width="150" align="center">
            <template #default="scope">
              {{ reasonLabel(scope.row.businessType, scope.row.reasonEnum) }}
            </template>
          </el-table-column>
          <el-table-column prop="reasonDetail" label="补充说明" min-width="200" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.reasonDetail || "-" }}</template>
          </el-table-column>
          <el-table-column prop="operator" label="操作人" width="180" show-overflow-tooltip align="center">
            <template #default="scope">{{ operatorName(scope.row.operator) }}</template>
          </el-table-column>
          <el-table-column prop="operateTime" label="操作时间" width="170" align="center"/>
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
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import DecisionLogAPI, {
  DECISION_TYPE_LABELS,
  REASON_ENUMS,
  type DecisionLogRecord,
  type DecisionType,
} from "@/api/decision-log";
import CommonSimpleAPI from "@/api/common-simple";
import { hasPerm } from "@/utils/auth";

defineOptions({ name: "DecisionLog" });

/** 监管导出权限（与 v-hasPerm 共用 utils/auth 实现），无权限时整组导出控件不渲染 */
const canExport = hasPerm("finance:decision:export");

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 决策类型 → tag 样式（改价=成本类警示、取消=高风险、改派=调度中性） */
const TYPE_TAG: Record<string, TagType> = {
  REPRICE: "warning",
  CANCEL: "danger",
  REASSIGN: "primary",
};

const typeTagType = (type: string): TagType => TYPE_TAG[type] ?? "info";

/** 枚举理由中文（白名单外落库的脏值原码展示，不吞不造） */
function reasonLabel(businessType: string, reasonEnum: string): string {
  const label = REASON_ENUMS[businessType as DecisionType]?.[reasonEnum];
  return label ? `${reasonEnum}（${label}）` : reasonEnum;
}

/** 操作人名称映射（后端只存 userId，前端经用户下拉接口翻译；失败降级显示 ID） */
const userNameMap = ref<Record<string, string>>({});
let userLoaded = false;

async function loadUserNames(): Promise<void> {
  if (userLoaded) return;
  userLoaded = true;
  try {
    const users = await CommonSimpleAPI.userOptions();
    userNameMap.value = Object.fromEntries(
      (users ?? []).map((u) => [String(u.userId), u.name || u.username || String(u.userId)])
    );
  } catch {
    // 用户字典不可用不影响主流程，操作人降级显示 ID
  }
}

const operatorName = (userId?: string | number | null) => {
  if (userId == null || userId === "") return "-";
  const key = String(userId);
  return userNameMap.value[key] || key;
};

/** 查询与列表状态 */
const query = ref<{ page: number; pageSize: number; businessType?: DecisionType; businessId?: string }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<DecisionLogRecord[]>([]);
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
    const res = await DecisionLogAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      businessType: query.value.businessType || undefined,
      businessId: query.value.businessId?.trim() || undefined,
    });
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
  } catch {
    // 加载失败由拦截器统一提示；清空旧数据并置错误态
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

/** 导出（时间范围仅作用于导出，page 端点无时间过滤参数） */
const exportRange = ref<[string, string] | null>(null);
const exporting = ref(false);

async function handleExport() {
  exporting.value = true;
  try {
    const [beginDate, endDate] = exportRange.value ?? [];
    const rows = await DecisionLogAPI.export({
      businessType: query.value.businessType || undefined,
      businessId: query.value.businessId?.trim() || undefined,
      beginTime: beginDate ? `${beginDate} 00:00:00` : undefined,
      endTime: endDate ? `${endDate} 23:59:59` : undefined,
    });
    if (!rows || rows.length === 0) {
      ElMessage.warning("所选条件下没有留痕记录");
      return;
    }
    downloadCsv(rows);
    ElMessage.success(`已导出 ${rows.length} 条留痕`);
  } catch {
    // 失败已由请求拦截器统一提示，保留时间范围供重试
  } finally {
    exporting.value = false;
  }
}

/** 行数组 → CSV（BOM 头保证 Excel 中文不乱码） */
function downloadCsv(rows: { operateTime: string; businessType: string; businessId: string | number; reasonEnum: string; reasonDetail?: string; operator?: number | string }[]) {
  const header = ["操作时间", "决策类型", "业务单据ID", "枚举理由", "补充说明", "操作人"];
  const body = rows.map((row) =>
    [
      row.operateTime,
      DECISION_TYPE_LABELS[row.businessType as DecisionType] ?? row.businessType,
      row.businessId,
      reasonLabel(row.businessType, row.reasonEnum),
      row.reasonDetail ?? "",
      operatorName(row.operator),
    ]
      .map((cell) => `"${String(cell).replace(/"/g, '""')}"`)
      .join(","),
  );
  // CSV 加 BOM，避免 Excel 直开中文乱码；用转义写法避开 lint 的不规则空白检查
  const csv = `\uFEFF${[header.join(","), ...body].join("\r\n")}`;
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  const stamp = new Date().toISOString().slice(0, 19).replace(/[T:]/g, "");
  link.download = `决策留痕_${stamp}.csv`;
  link.click();
  URL.revokeObjectURL(url);
}

onMounted(() => {
  loadList();
  loadUserNames();
});
</script>

<style scoped lang="scss">
/* 工具条承载「左侧查询 + 右侧导出」，1280 宽或 150% 缩放下右组换行到第二行，不出现横向滚动 */
.decision-log__toolbar {
  flex-wrap: wrap;
  row-gap: var(--space-3);
}

/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */
.field-w160 {
  width: 160px;
}

.field-w200 {
  width: 200px;
}

</style>
