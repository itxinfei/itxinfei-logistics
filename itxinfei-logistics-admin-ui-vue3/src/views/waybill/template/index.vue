<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作：列表只按模板名过滤（后端契约只有 name 条件） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="模板名称" prop="name">
              <el-input
                v-model.trim="query.name"
                placeholder="请输入模板名称"
                clearable
                class="field-w200"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button
            v-hasPerm="'waybill:template:save'"
            type="primary"
            @click="openCreate"
          >
            新增模板
          </el-button>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="模板由租户自行维护，保存前会做 Freemarker 语法校验；占位符只能取脱敏后的展示值（PI-01），预览使用虚构示例数据。未设默认模板时，系统回落使用本租户最早的一条。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <el-table-column
            prop="name"
            label="模板名称"
            min-width="200"
            show-overflow-tooltip
            align="center"
          />
          <el-table-column label="纸张类型" width="140" align="center">
            <template #default="scope">
              {{ paperLabel(scope.row.paperType) }}
            </template>
          </el-table-column>
          <el-table-column label="默认" width="100" align="center">
            <template #default="scope">
              <el-tag
                v-if="scope.row.isDefault === 1"
                type="success"
                effect="light"
                size="small"
              >
                默认
              </el-tag>
              <span v-else>—</span>
            </template>
          </el-table-column>
          <el-table-column label="更新时间" min-width="170" align="center">
            <template #default="scope">
              {{ scope.row.updatedAt || "—" }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="200" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'waybill:template:save'"
                type="primary"
                link
                size="small"
                @click="openEdit(scope.row)"
              >
                编辑
              </el-button>
              <el-button
                v-if="scope.row.isDefault !== 1"
                v-hasPerm="'waybill:template:save'"
                type="primary"
                link
                size="small"
                @click="onSetDefault(scope.row)"
              >
                设为默认
              </el-button>
              <el-button
                v-hasPerm="'waybill:template:delete'"
                type="danger"
                link
                size="small"
                @click="onRemove(scope.row)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无面单模板" />
          </template>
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

    <!-- 编辑抽屉：左源码编辑 + 变量插入，右 iframe 实时预览 -->
    <el-drawer v-model="drawerVisible" size="min(1180px, 96%)" append-to-body>
      <template #header>
        <div class="tpl-header">
          <span>{{ editingId ? "编辑面单模板" : "新增面单模板" }}</span>
          <el-tag v-if="editingId && form.name" type="info" effect="plain">{{ form.name }}</el-tag>
        </div>
      </template>

      <div v-loading="detailLoading">
        <el-form :model="form" label-width="76px" label-position="left" class="tpl-form">
          <el-form-item label="模板名称">
            <el-input
              v-model.trim="form.name"
              maxlength="64"
              show-word-limit
              placeholder="如：标准热敏面单"
              class="field-w240"
            />
          </el-form-item>
          <el-form-item label="纸张类型">
            <el-select v-model="form.paperType" class="field-w160">
              <el-option
                v-for="item in paperOptions"
                :key="item.value"
                :value="item.value"
                :label="item.label"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="设为默认">
            <el-switch
              :model-value="form.isDefault === 1"
              @change="(checked: boolean | string | number) => (form.isDefault = checked ? 1 : 0)"
            />
            <span class="tpl-form__tip">同租户只保留一个默认模板，新默认会自动顶掉旧的</span>
          </el-form-item>
        </el-form>

        <div class="tpl-editor-layout">
          <div class="tpl-editor-pane">
            <div class="pane-title">源码（HTML + Freemarker）</div>
            <div class="var-bar">
              <span class="var-bar__label">插入变量：</span>
              <button
                v-for="variable in TEMPLATE_VARIABLES"
                :key="variable.key"
                type="button"
                class="var-chip"
                @click="insertVariable(variable.key)"
              >
                {{ variable.label }}
              </button>
            </div>
            <CodeEditor ref="editorRef" v-model="form.htmlContent" />
          </div>

          <div class="tpl-preview-pane">
            <div class="pane-title">
              预览
              <el-tag type="warning" effect="light" size="small">示例数据</el-tag>
            </div>
            <div v-loading="previewLoading" class="tpl-preview-body">
              <iframe
                v-if="previewHtml"
                class="sheet-frame"
                :srcdoc="previewHtml"
                title="面单模板预览"
              ></iframe>
              <el-empty v-else-if="previewError" description="模板语法或渲染失败">
                <el-button type="primary" @click="doPreview">重试</el-button>
              </el-empty>
              <el-empty v-else description="暂无可预览的内容" />
            </div>
          </div>
        </div>
      </div>

      <template #footer>
        <div class="drawer-footer">
          <el-button @click="drawerVisible = false">取消</el-button>
          <el-button :loading="previewLoading" @click="doPreview">预览</el-button>
          <el-button
            v-hasPerm="'waybill:template:save'"
            type="primary"
            :loading="saving"
            @click="onSave"
          >
            保存
          </el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import AppTable from "@/components/AppTable/index.vue";
import CodeEditor from "@/components/CodeEditor/index.vue";
import WaybillTemplateAPI, {
  DEFAULT_TEMPLATE_HTML,
  WAYBILL_PAPER_LABELS,
  WaybillPaperType,
  type WaybillTemplateDto,
  type WaybillTemplateVO,
} from "@/api/waybill/template";
import { hasPerm } from "@/utils/auth";

defineOptions({ name: "WaybillTemplate" });

/* ---------- 常量 ---------- */

/**
 * 可插入的占位符清单：必须与后端渲染模型的键集一致（WaybillSampleModel / WaybillServiceImpl#buildModel）。
 * 所有取值均为脱敏后的展示值，明文不下发（PI-01）。
 */
const TEMPLATE_VARIABLES: { key: string; label: string }[] = [
  { key: "orderNo", label: "订单号" },
  { key: "senderName", label: "寄件人" },
  { key: "senderPhone", label: "寄件电话" },
  { key: "senderAddress", label: "寄件地址" },
  { key: "receiverName", label: "收件人" },
  { key: "receiverPhone", label: "收件电话" },
  { key: "receiverAddress", label: "收件地址" },
  { key: "cargoDesc", label: "货物摘要" },
  { key: "freight", label: "运费" },
  { key: "driverName", label: "派送员" },
  { key: "signTime", label: "签收时间" },
  { key: "printTime", label: "打印时间" },
  { key: "qrCode", label: "二维码" },
  { key: "signImage", label: "签名图" },
];

/* ---------- 列表 ---------- */

const query = ref<{ page: number; pageSize: number; name?: string }>({
  page: 1,
  pageSize: 10,
});

const loading = ref(false);
const loadError = ref(false);
const list = ref<WaybillTemplateVO[]>([]);
const total = ref(0);

const paperOptions = Object.entries(WAYBILL_PAPER_LABELS).map(([value, label]) => ({
  value: Number(value),
  label,
}));

function paperLabel(paperType?: number): string {
  return (paperType != null && WAYBILL_PAPER_LABELS[paperType]) || "—";
}

function handleSizeChange(): void {
  query.value.page = 1;
  void loadList();
}

function handleSearch(): void {
  query.value.page = 1;
  void loadList();
}

function handleReset(): void {
  query.value = { page: 1, pageSize: query.value.pageSize };
  void loadList();
}

async function loadList(): Promise<void> {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await WaybillTemplateAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      name: query.value.name || undefined,
    });
    list.value = res.records;
    total.value = res.total;
  } catch {
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/* ---------- 编辑 ---------- */

const drawerVisible = ref(false);
const detailLoading = ref(false);
const saving = ref(false);
const editingId = ref("");
const form = ref<WaybillTemplateDto>({
  name: "",
  paperType: WaybillPaperType.THERMAL_100X150,
  htmlContent: "",
  isDefault: 0,
});
const editorRef = ref<InstanceType<typeof CodeEditor>>();

function emptyForm(): WaybillTemplateDto {
  return {
    name: "",
    paperType: WaybillPaperType.THERMAL_100X150,
    htmlContent: DEFAULT_TEMPLATE_HTML,
    isDefault: 0,
  };
}

function openCreate(): void {
  if (!hasPerm("waybill:template:save")) return;
  editingId.value = "";
  form.value = emptyForm();
  previewHtml.value = "";
  previewError.value = false;
  drawerVisible.value = true;
  void nextTick(() => void doPreview());
}

async function openEdit(row: WaybillTemplateVO): Promise<void> {
  if (!hasPerm("waybill:template:save")) return;
  editingId.value = row.id ? String(row.id) : "";
  drawerVisible.value = true;
  detailLoading.value = true;
  try {
    const fresh = await WaybillTemplateAPI.detail(String(row.id));
    form.value = {
      id: fresh.id ? String(fresh.id) : undefined,
      name: fresh.name,
      paperType: fresh.paperType,
      htmlContent: fresh.htmlContent ?? "",
      isDefault: fresh.isDefault,
    };
  } catch {
    // 请求层已提示；退回列表行数据，抽屉仍可打开
    form.value = {
      id: row.id ? String(row.id) : undefined,
      name: row.name,
      paperType: row.paperType,
      htmlContent: row.htmlContent ?? "",
      isDefault: row.isDefault,
    };
  } finally {
    detailLoading.value = false;
  }
  await nextTick();
  void doPreview();
}

/** 点变量按钮：在光标处插入 ${key} 占位符 */
function insertVariable(key: string): void {
  editorRef.value?.insert(`\u0024{${key}}`);
}

async function onSave(): Promise<void> {
  if (saving.value) return;
  if (!form.value.name) {
    ElMessage.warning("请填写模板名称");
    return;
  }
  if (!form.value.htmlContent.trim()) {
    ElMessage.warning("模板内容不能为空");
    return;
  }
  saving.value = true;
  try {
    await WaybillTemplateAPI.save(form.value);
    ElMessage.success("模板已保存");
    drawerVisible.value = false;
    await loadList();
  } catch {
    // 请求层已提示（同名 / 语法非法 / 越权等）
  } finally {
    saving.value = false;
  }
}

async function onSetDefault(row: WaybillTemplateVO): Promise<void> {
  if (!hasPerm("waybill:template:save")) return;
  try {
    await ElMessageBox.confirm(
      `将「${row.name}」设为默认面单模板，原默认模板会取消。确定继续？`,
      "设为默认",
      { type: "warning", confirmButtonText: "设为默认", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await WaybillTemplateAPI.setDefault(String(row.id));
    ElMessage.success("已设为默认模板");
    await loadList();
  } catch {
    // 请求层已提示
  }
}

async function onRemove(row: WaybillTemplateVO): Promise<void> {
  if (!hasPerm("waybill:template:delete")) return;
  try {
    await ElMessageBox.confirm(
      `删除面单模板「${row.name}」。已被面单引用的模板无法删除。确定继续？`,
      "删除模板",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  try {
    await WaybillTemplateAPI.remove(String(row.id));
    ElMessage.success("模板已删除");
    await loadList();
  } catch {
    // 请求层已提示（被引用 / 不存在等）
  }
}

/* ---------- 预览 ---------- */

const previewHtml = ref("");
const previewLoading = ref(false);
const previewError = ref(false);
let previewTimer: ReturnType<typeof setTimeout> | undefined;

function schedulePreview(): void {
  if (previewTimer) clearTimeout(previewTimer);
  previewTimer = setTimeout(() => void doPreview(), 500);
}

async function doPreview(): Promise<void> {
  if (previewTimer) {
    clearTimeout(previewTimer);
    previewTimer = undefined;
  }
  const html = form.value.htmlContent ?? "";
  if (!html.trim()) {
    previewHtml.value = "";
    previewError.value = false;
    return;
  }
  previewLoading.value = true;
  previewError.value = false;
  try {
    const res = await WaybillTemplateAPI.preview(html);
    previewHtml.value = res.html ?? "";
  } catch {
    // 语法非法 / 渲染失败：右侧展示错误态与重试，输入框仍可继续改
    previewError.value = true;
    previewHtml.value = "";
  } finally {
    previewLoading.value = false;
  }
}

// 编辑框内容变化 → 防抖自动预览；右侧始终跟着左边走
watch(() => form.value.htmlContent, () => schedulePreview());

onBeforeUnmount(() => {
  if (previewTimer) clearTimeout(previewTimer);
});

onMounted(() => {
  if (!hasPerm("waybill:view")) {
    loadError.value = true;
    return;
  }
  void loadList();
});
</script>

<style lang="scss" scoped>
.tpl-header {
  display: flex;
  align-items: center;
}

.tpl-form {
  max-width: var(--field-w-320);

  &__tip {
    margin-left: var(--space-2);
    font-size: var(--font-tip);
    color: var(--text-caption);
  }
}

.tpl-editor-layout {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
}

.tpl-editor-pane,
.tpl-preview-pane {
  flex: 1 1 420px;
  min-width: 0;
}

.pane-title {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-2);
  font-size: var(--font-aux);
  font-weight: var(--font-weight-semibold);
  color: var(--text-caption);
}

/* 变量插入条：按钮视觉高 30px，点击热区用 ::before 向上下各扩 7px 补足 44px */
.var-bar {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: center;
  margin-bottom: var(--space-2);
}

.var-bar__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.var-chip {
  position: relative;
  height: 30px;
  padding: 0 var(--space-3);
  font-family: var(--font-num);
  font-size: var(--font-tip);
  color: var(--text-body);
  cursor: pointer;
  background: var(--surface-page);
  border: var(--el-border-width) var(--el-border-style) var(--line);
  border-radius: var(--radius-xs);

  &::before {
    position: absolute;
    top: -7px;
    right: 0;
    bottom: -7px;
    left: 0;
    content: "";
  }

  &:hover {
    color: var(--brand);
    border-color: var(--brand);
  }
}

.tpl-preview-body {
  height: 520px;
}

/* 预览 iframe：隔离租户模板样式，避免污染后台全局 */
.sheet-frame {
  display: block;
  width: 100%;
  height: 100%;
  background: var(--el-fill-color-blank);
  border: var(--el-border-width) var(--el-border-style) var(--el-border-color);
  border-radius: var(--el-border-radius-small);
}

.drawer-footer {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
}
</style>
