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
        <AppTable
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
          <el-table-column prop="name" label="组织名称" min-width="200" show-overflow-tooltip align="center">
            <template #default="scope">
              <span>{{ scope.row.name }}</span>
              <el-tag v-if="isOutlet(scope.row.orgType) && scope.row.weaknet === 1" type="warning" size="small" class="org-weaknet-tag">弱网</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="orgType" label="组织类型" width="120" align="center">
            <template #default="scope">
              <el-tag :type="orgTagType(scope.row.orgType)">
                {{ orgTypeLabel(scope.row.orgType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="bizMode" label="经营性质" width="100" align="center">
            <template #default="scope">
              <span v-if="isOutlet(scope.row.orgType)">{{ bizModeLabel(scope.row.bizMode) }}</span>
              <span v-else class="org-cell-muted">—</span>
            </template>
          </el-table-column>
          <el-table-column label="库存 / 容量" width="130" align="center">
            <template #default="scope">
              <el-tag v-if="isOutletOverload(scope.row)" type="danger" size="small">
                {{ scope.row.currentStock ?? 0 }} / {{ scope.row.capacity ?? 0 }}
              </el-tag>
              <span v-else-if="isOutlet(scope.row.orgType)" class="org-cell-stock">
                {{ scope.row.currentStock ?? 0 }} / {{ scope.row.capacity ?? 0 }}
              </span>
              <span v-else class="org-cell-muted">—</span>
            </template>
          </el-table-column>
          <el-table-column prop="contractNumber" label="联系电话" width="120" show-overflow-tooltip align="center"/>
          <el-table-column prop="sortValue" label="排序" width="70" align="center" />
          <el-table-column prop="status" label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.status === CommonStatus.ENABLED" type="success">正常</el-tag>
              <el-tag v-else type="info">停用</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" align="center" width="150">
            <template #default="scope">
              <div class="table-actions">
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
                <!-- 低頻动作收进「更多」：4 个按钮平铺会把操作列撑到 280，1280 宽下必被裁（列宽预算） -->
                <el-dropdown
                  trigger="click"
                  @command="(cmd: string) => handleOrgRowCommand(cmd, scope.row as OrgNode)"
                >
                  <el-button type="info" link size="small">更多</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="child" v-hasPerm="['sys:org:create']">
                        新增下级
                      </el-dropdown-item>
                      <el-dropdown-item
                        v-if="isOutlet(scope.row.orgType)"
                        command="relocate"
                        v-hasPerm="['sys:outlet:relocate']"
                      >
                        搬家
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </AppTable>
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
        <!-- K1 村级网点扩展（仅 4网点/5自提点 承载；见《107》§SPEC-3.1） -->
        <template v-if="isOutlet(form.orgType)">
          <el-form-item label="行政层级">
            <el-tag :type="orgLevelTagType(form.level)" size="small">{{ levelLabel(form.level) }}</el-tag>
            <span class="org-form-tip">由上级网点自动派生，保存后生效，不可手工填写（《107》P1-1.b 方案A）</span>
          </el-form-item>
          <el-form-item label="经营性质" prop="bizMode">
            <el-select v-model="form.bizMode" placeholder="请选择经营性质" class="w-full">
              <el-option
                v-for="item in ORG_BIZ_MODE_OPTIONS"
                :key="item.value"
                :value="item.value"
                :label="item.label"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="最大容量" prop="capacity">
            <el-input-number v-model="form.capacity" :min="0" :max="1000000" controls-position="right" />
          </el-form-item>
          <el-form-item label="预警阈值" prop="alertThreshold">
            <el-input-number v-model="form.alertThreshold" :min="1" :max="100" controls-position="right" />
            <span class="org-form-tip">使用率达该百分比（%）触发爆仓预警</span>
          </el-form-item>
          <el-form-item label="服务半径" prop="serviceRadiusKm">
            <el-input-number v-model="form.serviceRadiusKm" :min="0" :max="200" :precision="2" :step="0.5" controls-position="right" />
            <span class="org-form-tip">km，留空按层级默认（县15/镇8/村5）</span>
          </el-form-item>
          <el-form-item label="联系人" prop="contactName">
            <el-input v-model="form.contactName" placeholder="请输入网点联系人" />
          </el-form-item>
          <el-form-item label="弱网模式" prop="weaknet">
            <el-switch
              v-model="form.weaknet"
              :active-value="1"
              :inactive-value="0"
              inline-prompt
              active-text="弱网"
              inactive-text="正常"
            />
          </el-form-item>
        </template>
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

    <!-- 网点搬家（K1《107》§SPEC-4.2）：改 parent_id，后端同步平移子树 tree_path -->
    <el-dialog v-model="relocate.visible" :title="`搬家 - ${relocate.name}`" width="520px">
      <el-form label-width="92px">
        <el-form-item label="新上级组织" required>
          <el-tree-select
            v-model="relocate.parentId"
            :data="relocateOptions"
            :props="{ label: 'name', children: 'children' }"
            node-key="id"
            check-strictly
            :render-after-expand="false"
            placeholder="请选择新上级组织"
            clearable
            class="w-full"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="relocate.visible = false">取消</el-button>
          <el-button type="primary" :loading="relocate.submitting" @click="submitRelocate">确定搬家</el-button>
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
  ORG_BIZ_MODE_OPTIONS,
  orgTagType,
  orgTypeLabel,
  bizModeLabel,
  levelLabel,
  orgLevelTagType,
  isOutlet,
  isOutletOverload,
  type OrgForm,
  type OrgNode,
} from "@/api/org";
import AreaAPI, { type Area, type AreaLevel } from "@/api/area";
import OutletAPI from "@/api/outlet";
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
  // K1 网点默认值（仅 orgType 4/5 时生效提交；非网点后端不读这些列）
  bizMode: 1,
  capacity: 500,
  alertThreshold: 80,
  weaknet: 0,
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

// ===== 网点搬家（K1《107》§SPEC-4.2）=====
const relocate = ref({
  visible: false,
  submitting: false,
  id: undefined as number | undefined,
  name: "",
  parentId: undefined as number | undefined,
});

/** 候选上级：整棵树铺平后剔除自身与其子孙（后端同样拒绝成环，前端先过滤避免无效提交） */
function flattenExcludeSubtree(nodes: OrgNode[], excludeId: number): OrgNode[] {
  const out: OrgNode[] = [];
  const walk = (list: OrgNode[]) => {
    for (const node of list) {
      if (node.id === excludeId) {
        continue; // 跳过自身及其整棵子树
      }
      out.push({ ...node, children: undefined });
      if (node.children?.length) {
        walk(node.children);
      }
    }
  };
  walk(nodes);
  return out;
}

const relocateOptions = computed<OrgNode[]>(() => [
  { id: 0, name: "顶级组织（根）", parentId: 0, orgType: 1, status: CommonStatus.ENABLED },
  ...(relocate.value.id === undefined ? [] : flattenExcludeSubtree(tree.value, relocate.value.id)),
]);

function openRelocate(row: OrgNode) {
  relocate.value = { visible: true, submitting: false, id: row.id, name: row.name, parentId: undefined };
}

/** 行内「更多」分发：与原来按钮走同一路径，权限仍由 dropdown-item 上的 v-hasPerm 守 */
function handleOrgRowCommand(command: string, row: OrgNode) {
  if (command === "child") {
    openDialog("child", row);
  } else if (command === "relocate") {
    openRelocate(row);
  }
}

async function submitRelocate() {
  const id = relocate.value.id;
  if (id === undefined) {
    return;
  }
  try {
    await ElMessageBox.confirm(
      `确定把「${relocate.value.name}」搬到所选上级下吗？其后代组织将随之一并迁移。`,
      "搬家确认",
      { type: "warning", confirmButtonText: "确定搬家", cancelButtonText: "取消" }
    );
  } catch {
    return; // 用户取消
  }
  relocate.value.submitting = true;
  try {
    await OutletAPI.relocate(id, { parentId: relocate.value.parentId ?? null });
  } catch {
    return; // 失败由拦截器统一提示；保持弹窗打开供重选
  } finally {
    relocate.value.submitting = false;
  }
  ElMessage.success("搬家成功");
  relocate.value.visible = false;
  await loadTree();
}

onMounted(loadTree);
</script>

<style scoped>
.org-weaknet-tag {
  margin-left: var(--space-1);
}
.org-cell-muted {
  color: var(--text-placeholder);
}
.org-cell-stock {
  color: var(--text-body);
  font-variant-numeric: tabular-nums;
}
.org-form-tip {
  margin-left: var(--space-2);
  font-size: var(--font-tip);
  color: var(--text-caption);
}
</style>
