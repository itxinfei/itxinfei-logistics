<template>
  <div class="scope-areas">
    <div class="page-toolbar">
      <div class="page-toolbar__left">
        <span class="subject-label">当前{{ kind === "agency" ? "机构" : "快递员" }}：</span>
        <span class="subject-name">{{ subjectName || "未选择" }}</span>
      </div>
      <div class="page-toolbar__right">
        <el-button v-if="subjectId" v-hasPerm="savePerm" type="primary" :icon="Plus" @click="openCreate">新增区域</el-button>
        <el-button v-if="subjectId" v-hasPerm="savePerm" type="primary" plain :loading="saving" @click="handleSave">保存全部</el-button>
      </div>
    </div>

    <div class="page-table-wrapper">
      <AppTable v-loading="loading" :data="areas" class="page-table" border>
        <template #empty>
          <el-empty v-if="loadError" description="范围加载失败">
            <el-button type="primary" @click="loadAreas">重试</el-button>
          </el-empty>
          <el-empty v-else :description="subjectId ? '暂无业务范围；点击「保存全部」将清空该范围' : '请先选择要维护的机构/快递员'" />
        </template>
        <el-table-column type="index" label="#" width="50" />
        <el-table-column prop="name" label="区域名称" min-width="180" show-overflow-tooltip align="center"/>
        <el-table-column label="中心经度" min-width="110" align="center">
          <template #default="scope">{{ scope.row.lng || "-" }}</template>
        </el-table-column>
        <el-table-column label="中心纬度" min-width="110" align="center">
          <template #default="scope">{{ scope.row.lat || "-" }}</template>
        </el-table-column>
        <el-table-column label="围栏点数" min-width="90" align="center">
          <template #default="scope">{{ pointCount(scope.row) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="140" align="center">
          <template #default="scope">
            <el-button v-hasPerm="savePerm" type="primary" link size="small" @click="openEdit(scope.row)">编辑围栏</el-button>
            <el-button v-hasPerm="savePerm" type="danger" link size="small" @click="handleRemove(scope.row)">移除</el-button>
          </template>
        </el-table-column>
      </AppTable>
    </div>

    <!-- 新增/编辑围栏 -->
    <el-dialog v-model="formVisible" :title="editingArea ? '编辑围栏' : '新增区域'" width="560px" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="96px" @submit.prevent>
        <el-form-item :prop="editingArea ? '' : 'areaPath'" label="行政区域">
          <el-cascader
            v-if="!editingArea"
            v-model="form.areaPath"
            :props="areaProps"
            placeholder="省 / 市 / 区县（区县级为末级）"
            clearable
            filterable
            class="w-full"
          />
          <div v-else class="form-tip">编辑围栏仅调整顶点；如需更换区域，请先移除再重新新增。</div>
        </el-form-item>
        <el-form-item label="围栏顶点" prop="points">
          <div class="fence-field">
            <span class="fence-field__summary">{{ pointsSummary }}</span>
            <el-button type="primary" plain size="small" @click="drawVisible = true">地图绘制</el-button>
          </div>
          <div class="form-tip">在地图上点击绘出区域边界，可拖动顶点微调；至少 3 个点，顺序连接成多边形。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="formVisible = false">取消</el-button>
          <el-button type="primary" :loading="savingRow" @click="handleSubmitRow">确定</el-button>
        </div>
      </template>
    </el-dialog>

    <FenceDrawDialog v-model="drawVisible" :points="form.points" @confirm="onPointsConfirm" />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, watch } from "vue";
import type { FormInstance, FormRules } from "element-plus";
import { Plus } from "@element-plus/icons-vue";
import ScopeAPI from "@/api/scope";
import type { ScopeArea } from "@/api/scope";
import AreaAPI from "@/api/area";
import type { Area } from "@/api/area";
import FenceDrawDialog from "./fence-draw-dialog.vue";
import type { LngLat } from "@/utils/map";

const props = defineProps<{
  /** agency=机构范围；courier=快递员范围 */
  kind: "agency" | "courier";
  /** 已选主体 id（机构 id / 快递员 userId）；为空时只提示不加载 */
  subjectId: string;
  subjectName: string;
}>();

/** 权限码：机构范围复用机构编辑权，快递员范围复用快递员编辑权 */
const savePerm = computed(() => (props.kind === "agency" ? "sys:org:update" : "courier:update"));

const loading = ref(false);
const loadError = ref(false);
const saving = ref(false);
const savingRow = ref(false);
const areas = ref<ScopeArea[]>([]);

const pointCount = (row: ScopeArea): number => {
  const ring = row.mutiPoints?.[0];
  return Array.isArray(ring) ? ring.length : 0;
};

async function loadAreas() {
  if (!props.subjectId) {
    areas.value = [];
    return;
  }
  loading.value = true;
  loadError.value = false;
  try {
    const res =
      props.kind === "agency"
        ? await ScopeAPI.getAgencyScope(props.subjectId)
        : await ScopeAPI.getCourierScope(props.subjectId);
    // 结构形如 { agency/courier, areas }；兼容后端返回裸数组
    areas.value = (res as { areas?: ScopeArea[] })?.areas ?? (Array.isArray(res) ? (res as ScopeArea[]) : []);
  } catch {
    loadError.value = true;
    areas.value = [];
  } finally {
    loading.value = false;
  }
}

watch(
  () => [props.kind, props.subjectId],
  () => loadAreas(),
  { immediate: true },
);

/* ---------------- 新增/编辑围栏 ---------------- */

const formVisible = ref(false);
const drawVisible = ref(false);
const editingArea = ref<ScopeArea | null>(null);
const formRef = ref<FormInstance>();

interface ScopeAreaForm {
  areaPath: string[];
  points: LngLat[];
}

const form = reactive<ScopeAreaForm>({ areaPath: [], points: [] });

const pointsSummary = computed(() =>
  form.points.length ? `已录 ${form.points.length} 个顶点` : "尚未绘制（至少 3 个顶点）",
);

const rules: FormRules<ScopeAreaForm> = {
  areaPath: [{ required: true, message: "请选择行政区域", trigger: "change" }],
  points: [
    {
      validator: (_rule, value: LngLat[], callback) => {
        if (!value || value.length < 3) {
          callback(new Error("请先在地图上绘出围栏，至少 3 个顶点"));
          return;
        }
        callback();
      },
      trigger: "change",
    },
  ],
};

/** 行政区划级联懒加载（省 0 / 市 1 / 县 2，区县级即末级） */
const areaProps = {
  lazy: true,
  value: "id",
  label: "name",
  leaf: "isLeaf",
  lazyLoad(node: { value?: string | number }, resolve: (nodes: unknown[]) => void) {
    const parentId = node.value != null && node.value !== "" ? Number(node.value) : undefined;
    AreaAPI.children(parentId)
      .then((list: Area[]) => resolve(list.map((a) => ({ ...a, isLeaf: a.level >= 2 }))))
      .catch(() => resolve([]));
  },
};

function openCreate() {
  editingArea.value = null;
  Object.assign(form, { areaPath: [], points: [] });
  formVisible.value = true;
}

function openEdit(row: ScopeArea) {
  editingArea.value = row;
  const ring = row.mutiPoints?.[0] ?? [];
  // 编辑态不改行政区域：级联无法由单点反推全省路径，区域变更走「移除 + 新增」
  Object.assign(form, {
    areaPath: [],
    points: ring.map((p) => ({
      lng: Number((p as Record<string, unknown>).lng),
      lat: Number((p as Record<string, unknown>).lat),
    })),
  });
  formVisible.value = true;
}

/** 地图绘制确认：顶点为 WGS84，直接作为 mutiPoints 单环存储 */
function onPointsConfirm(points: LngLat[]) {
  form.points = points.map((p) => ({ ...p }));
  formRef.value?.validateField("points").catch(() => undefined);
}

async function handleSubmitRow() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  savingRow.value = true;
  try {
    const pts = form.points;
    const editing = editingArea.value;
    if (editing) {
      const idx = areas.value.findIndex((a) => a.id === editing.id);
      if (idx >= 0) {
        areas.value[idx] = { ...areas.value[idx], mutiPoints: [pts] };
      }
    } else {
      const leafId = String(form.areaPath[form.areaPath.length - 1]);
      if (areas.value.some((a) => a.id === leafId)) {
        ElMessage.warning('该行政区域已存在，请直接在列表中编辑其围栏');
        return;
      }
      areas.value.push({ id: leafId, mutiPoints: [pts] });
    }
    formVisible.value = false;
  } finally {
    savingRow.value = false;
  }
}

function resetForm() {
  formRef.value?.resetFields();
  editingArea.value = null;
}

function handleRemove(row: ScopeArea) {
  ElMessageBox.confirm(`确认移除区域「${row.name || row.id}」？点击「保存全部」后生效。`, "移除确认", {
    type: "warning",
    confirmButtonText: "移除",
    cancelButtonText: "取消",
  })
    .then(() => {
      areas.value = areas.value.filter((a) => a.id !== row.id);
    })
    .catch(() => undefined);
}

/** 保存＝全量覆盖（后端先清旧再插），必须由用户显式点击「保存全部」 */
function handleSave() {
  saving.value = true;
  const payload = {
    areas: areas.value.map((a) => ({ id: a.id, mutiPoints: a.mutiPoints ?? [] })),
  };
  const run =
    props.kind === "agency"
      ? ScopeAPI.saveAgencyScope({ agency: { id: props.subjectId }, ...payload })
      : ScopeAPI.saveCourierScope({ courier: { userId: props.subjectId }, ...payload });
  Promise.resolve(run)
    .then(() => ElMessage.success("业务范围已保存"))
    .catch(() => {
      // 失败已由请求拦截器统一提示；保留编辑内容供重试
    })
    .finally(() => {
      saving.value = false;
    });
}
</script>

<style scoped lang="scss">
.subject-label {
  color: var(--el-text-color-secondary);
}
.subject-name {
  font-weight: var(--font-weight-semibold);
}
.form-tip {
  width: 100%;
  font-size: var(--el-font-size-extra-small);
  line-height: 1.4;
  color: var(--el-text-color-placeholder);
}
.fence-field {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
  width: 100%;
}
.fence-field__summary {
  font-size: var(--font-aux);
  color: var(--text-caption);
}
</style>
