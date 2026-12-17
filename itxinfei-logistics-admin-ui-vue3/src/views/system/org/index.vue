<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-button v-hasPerm="['sys:org:create']" type="primary" @click="openDialog('root')">
            新增组织
          </el-button>
        </div>
        <div class="page-toolbar__right">
          <el-tooltip :content="expandAll ? '折叠全部' : '展开全部'" placement="top">
            <el-button class="page-icon-btn" @click="toggleExpandAll">
              <span v-if="expandAll" class="i-svg:checkbox-indeterminate" />
              <span v-else class="i-svg:add-box" />
            </el-button>
          </el-tooltip>
          <el-divider class="page-toolbar__divider" direction="vertical" />
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="loadTree">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table
          :key="tableKey"
          v-loading="loading"
          :data="tree"
          class="page-table"
          row-key="id"
          :default-expand-all="expandAll"
          border
          :tree-props="{ children: 'children', hasChildren: 'hasChildren' }"
        >
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadTree">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column prop="name" label="组织名称" min-width="220" show-overflow-tooltip align="center"/>
          <el-table-column prop="orgType" label="组织类型" width="150" align="center">
            <template #default="scope">
              <el-tag :type="orgTagType(scope.row.orgType)">
                {{ orgTypeLabel(scope.row.orgType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="contractNumber" label="联系电话" width="150" align="center"/>
          <el-table-column prop="sortValue" label="排序" width="90" align="center" />
          <el-table-column prop="status" label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.status === CommonStatus.ENABLED" type="success">正常</el-tag>
              <el-tag v-else type="info">停用</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" align="center" width="210">
            <template #default="scope">
              <el-button
                v-hasPerm="['sys:org:create']"
                type="primary"
                link
                size="small"
                @click.stop="openDialog('child', scope.row as OrgNode)"
              >
                新增下级
              </el-button>
              <el-button
                v-hasPerm="['sys:org:update']"
                type="primary"
                link
                size="small"
                @click.stop="openDialog('edit', scope.row as OrgNode)"
              >
                编辑
              </el-button>
              <el-button
                v-hasPerm="['sys:org:delete']"
                type="danger"
                link
                size="small"
                @click.stop="handleDelete(scope.row as OrgNode)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.title" width="600px" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="92px">
        <el-form-item label="上级组织" prop="parentId">
          <el-tree-select
            v-model="form.parentId"
            :data="parentOptions"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            :render-after-expand="false"
            placeholder="请选择上级组织"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="组织名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入组织名称" />
        </el-form-item>
        <el-form-item label="组织类型" prop="orgType">
          <el-select v-model="form.orgType" placeholder="请选择组织类型" class="w-full">
            <el-option
              v-for="item in ORG_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <!-- 自提点（VLG-02）：需归属到村，供客户端按村检索自提点 -->
        <el-form-item v-if="form.orgType === 5" label="所属地区" prop="countyId">
          <el-cascader
            v-model="regionPath"
            :props="regionCascaderProps"
            placeholder="请选择省/市/区"
            clearable
            class="w-full"
            @change="onRegionChange"
          />
        </el-form-item>
        <el-form-item v-if="form.orgType === 5" label="归属村" prop="villageId">
          <el-select
            v-model="form.villageId"
            :loading="villageLoading"
            placeholder="请先选择区县，再选择村"
            filterable
            clearable
            class="w-full"
          >
            <el-option v-for="v in villageOptions" :key="v.id" :value="v.id" :label="v.label" />
          </el-select>
        </el-form-item>
        <el-form-item label="简称" prop="abbreviation">
          <el-input v-model="form.abbreviation" placeholder="请输入简称" />
        </el-form-item>
        <el-form-item label="联系电话" prop="contractNumber">
          <el-input v-model="form.contractNumber" placeholder="请输入联系电话" />
        </el-form-item>
        <el-form-item label="地址" prop="address">
          <el-input v-model="form.address" placeholder="请输入地址" />
        </el-form-item>
        <el-form-item label="排序" prop="sortValue">
          <el-input-number v-model="form.sortValue" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-switch
            v-model="form.status"
            :active-value="CommonStatus.ENABLED"
            :inactive-value="CommonStatus.DISABLED"
          />
        </el-form-item>
        <el-form-item label="简介" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="2" placeholder="请输入简介" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="dialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="submitting" @click="submitForm">保存</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted, watch } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules, type CascaderProps } from "element-plus";
import { Refresh } from "@element-plus/icons-vue";
import OrgAPI, {
  ORG_TYPE_OPTIONS,
  orgTagType,
  orgTypeLabel,
  type OrgForm,
  type OrgNode,
} from "@/api/org";
import AreaAPI, { type Area, type AreaLevel } from "@/api/area";
import { CommonStatus } from "@/enums";

const loading = ref(false);
const loadError = ref(false);
const tree = ref<OrgNode[]>([]);

async function loadTree() {
  loading.value = true;
  loadError.value = false;
  try {
    tree.value = (await OrgAPI.getTree()) ?? [];
  } catch {
    loadError.value = true;
    tree.value = [];
  } finally {
    loading.value = false;
  }
}

/** 展开/折叠：default-expand-all 仅初始化生效，通过 key 重建表格 */
const expandAll = ref(true);
const tableKey = ref(0);
function toggleExpandAll() {
  expandAll.value = !expandAll.value;
  tableKey.value++;
}

/** 上级组织下拉：顶级 + 现有组织树 */
const parentOptions = computed<OrgNode[]>(() => [
  { id: 0, name: "顶级组织（根）", parentId: 0, orgType: 1, status: CommonStatus.ENABLED },
  ...tree.value,
]);

type DialogMode = "root" | "child" | "edit";
const dialog = ref({ visible: false, title: "", mode: "root" as DialogMode });
const submitting = ref(false);
const formRef = ref<FormInstance>();

const emptyForm = (): OrgForm => ({
  parentId: 0,
  name: "",
  orgType: 1,
  abbreviation: "",
  contractNumber: "",
  address: "",
  sortValue: 0,
  status: CommonStatus.ENABLED,
  description: "",
});
const form = ref<OrgForm>(emptyForm());

// ===== 自提点归属村（VLG-02）=====
/** 省/市/区懒加载级联（到区县为止） */
const regionCascaderProps: CascaderProps = {
  lazy: true,
  lazyLoad: async (node, resolve) => {
    try {
      const children: Area[] = await AreaAPI.children(node.level === 0 ? undefined : Number(node.value));
      resolve(children.map((a) => ({ value: a.id, label: a.name, leaf: node.level >= 2 })));
    } catch {
      resolve([]);
    }
  },
};
const regionPath = ref<number[]>([]);
const villageOptions = ref<{ id: number; label: string }[]>([]);
const villageLoading = ref(false);

/** 区县下村列表：村级（level=4）挂在乡镇（level=3）下，一次拉两层后铺平，label 带乡镇前缀防重名 */
async function loadVillageOptions(countyId?: number) {
  villageOptions.value = [];
  if (!countyId) return;
  villageLoading.value = true;
  try {
    const towns = (await AreaAPI.children(countyId)) ?? [];
    const lists = await Promise.all(towns.map((t) => AreaAPI.children(t.id).catch(() => [] as Area[])));
    villageOptions.value = lists.flatMap((list, index) =>
      list
        .filter((a) => a.level === (4 as AreaLevel))
        .map((a) => ({ id: a.id, label: `${towns[index]?.name ?? ""} ${a.name}` }))
    );
  } catch {
    villageOptions.value = [];
  } finally {
    villageLoading.value = false;
  }
}

function onRegionChange(path: number[]) {
  const [provinceId, cityId, countyId] = path ?? [];
  form.value.provinceId = provinceId;
  form.value.cityId = cityId;
  form.value.countyId = countyId;
  // 区县变了，原选村作废
  form.value.villageId = undefined;
  void loadVillageOptions(countyId);
}

/** 编辑回显：只有 villageId 入库，需向上回溯出省/市/区以重建级联与村选项 */
async function resolveRegionByVillage(villageId: number) {
  const chain: Area[] = [];
  let cur: Area | null = await AreaAPI.detail(villageId).catch(() => null);
  while (cur && chain.length < 8) {
    chain.unshift(cur);
    if (cur.level === 0 || cur.parentId == null) break;
    try {
      cur = await AreaAPI.detail(cur.parentId);
    } catch {
      break;
    }
  }
  if (chain.length < 3) return;
  regionPath.value = [chain[0].id, chain[1].id, chain[2].id];
  form.value.provinceId = chain[0].id;
  form.value.cityId = chain[1].id;
  form.value.countyId = chain[2].id;
  await loadVillageOptions(chain[2].id);
}

watch(
  () => form.value.orgType,
  (type) => {
    if (type !== 5) {
      regionPath.value = [];
      villageOptions.value = [];
      form.value.provinceId = undefined;
      form.value.cityId = undefined;
      form.value.countyId = undefined;
      form.value.villageId = undefined;
    }
  }
);

const rules = computed<FormRules>(() => ({
  parentId: [{ required: true, message: "请选择上级组织", trigger: "change" }],
  name: [{ required: true, message: "请输入组织名称", trigger: "blur" }],
  orgType: [{ required: true, message: "请选择组织类型", trigger: "change" }],
  ...(form.value.orgType === 5
    ? {
        countyId: [{ required: true, message: "请选择所属地区（省/市/区）", trigger: "change" }],
        villageId: [{ required: true, message: "请选择归属村", trigger: "change" }],
      }
    : {}),
}));

function openDialog(mode: DialogMode, row?: OrgNode) {
  dialog.value.mode = mode;
  if (mode === "root") {
    dialog.value.title = "新增组织";
    form.value = emptyForm();
  } else if (mode === "child" && row) {
    dialog.value.title = `新增下级 - ${row.name}`;
    form.value = { ...emptyForm(), parentId: row.id, orgType: row.orgType };
    if (row.countyId) {
      regionPath.value = [row.provinceId, row.cityId, row.countyId].filter(Boolean) as number[];
      void loadVillageOptions(row.countyId);
    }
  } else if (mode === "edit" && row) {
    dialog.value.title = `编辑 - ${row.name}`;
    form.value = { ...emptyForm(), ...row };
    if (row.orgType === 5 && row.villageId) {
      void resolveRegionByVillage(row.villageId);
    }
  }
  dialog.value.visible = true;
}

function resetForm() {
  form.value = emptyForm();
  regionPath.value = [];
  villageOptions.value = [];
  formRef.value?.clearValidate();
}

async function submitForm() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) {
    return;
  }
  submitting.value = true;
  try {
    if (dialog.value.mode === "edit") {
      await OrgAPI.update(form.value);
      ElMessage.success("修改成功");
    } else {
      await OrgAPI.create(form.value);
      ElMessage.success("新增成功");
    }
    dialog.value.visible = false;
    await loadTree();
  } catch {
    // 失败由拦截器统一提示；保持弹窗打开供修正后重试
  } finally {
    submitting.value = false;
  }
}

async function handleDelete(row: OrgNode) {
  try {
    await ElMessageBox.confirm(
      `确定删除组织「${row.name}」吗？存在下级组织时将无法删除。`,
      "删除确认",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" }
    );
  } catch {
    return; // 用户取消
  }
  try {
    await OrgAPI.remove(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("删除成功");
  await loadTree();
}

onMounted(loadTree);
</script>
