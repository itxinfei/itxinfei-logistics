<!-- 用户管理 -->
<template>
  <div class="page-container page-container--split user-page">
    <aside class="page-aside" :class="{ 'is-collapsed': sidebarCollapsed }">
      <div class="page-aside__inner">
        <UserDeptTree v-model="params.deptId" @node-click="handleQuery" />
      </div>
      <button
        class="page-aside__toggle"
        :title="sidebarCollapsed ? '展开组织树' : '收起组织树'"
        @click="sidebarCollapsed = !sidebarCollapsed"
      >
        <el-icon :size="14">
          <ArrowLeft v-if="!sidebarCollapsed" />
          <ArrowRight v-else />
        </el-icon>
      </button>
    </aside>

    <div class="page-main">
      <el-card class="page-search" shadow="never">
        <el-form ref="queryFormRef" :model="params" :inline="true" label-width="auto" @submit.prevent>
          <el-form-item label="关键字" prop="keywords">
            <el-input
              v-model="params.keywords"
              placeholder="用户名/昵称/手机号"
              clearable
              class="field-w180"
              @keyup.enter="handleQuery"
            />
          </el-form-item>

          <el-form-item label="状态" prop="status">
            <el-select v-model="params.status" placeholder="全部" clearable class="field-w112">
              <el-option label="正常" :value="CommonStatus.ENABLED" />
              <el-option label="禁用" :value="CommonStatus.DISABLED" />
            </el-select>
          </el-form-item>

          <el-form-item label="创建时间" prop="createTime">
            <el-date-picker
              v-model="params.createTime"
              :editable="false"
              type="daterange"
              range-separator="~"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              value-format="YYYY-MM-DD"
            />
          </el-form-item>

          <el-form-item>
            <el-button type="primary" @click="handleQuery">搜索</el-button>
            <el-button @click="handleResetQuery">重置</el-button>
          </el-form-item>
        </el-form>
      </el-card>

      <el-card ref="tableWrapperRef" class="page-content" shadow="never">
        <div class="page-toolbar">
          <div class="page-toolbar__left">
            <el-button v-hasPerm="['sys:user:create']" type="primary" @click="handleCreateClick">
              新增
            </el-button>
            <el-button
              v-hasPerm="'sys:user:delete'"
              type="danger"
              :disabled="!hasSelection"
              @click="handleDelete()"
            >
              删除
            </el-button>
          </div>
          <div class="page-toolbar__right">
            <el-tooltip content="导入" placement="top">
              <el-button
                v-hasPerm="'sys:user:import'"
                class="page-icon-btn"
                @click="openImportDialog"
              >
                <el-icon><Upload /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip content="导出" placement="top">
              <el-button
                v-hasPerm="'sys:user:export'"
                class="page-icon-btn"
                :loading="exporting"
                @click="handleExport"
              >
                <el-icon><Download /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip content="刷新" placement="top">
              <el-button class="page-icon-btn" @click="fetchData">
                <el-icon><Refresh /></el-icon>
              </el-button>
            </el-tooltip>
            <el-tooltip content="全屏" placement="top">
              <el-button class="page-icon-btn" @click="toggleFullscreen">
                <el-icon><FullScreen /></el-icon>
              </el-button>
            </el-tooltip>
          </div>
        </div>

        <div class="page-table-wrapper">
          <AppTable
            v-loading="loading"
            class="page-table user-table"
            :data="list"
            border
            highlight-current-row
            row-key="id"
            @selection-change="handleSelectionChange"
          >
            <template #empty>
              <el-empty v-if="error" description="加载失败">
                <el-button type="primary" @click="fetchData">重试</el-button>
              </el-empty>
              <el-empty v-else description="暂无数据" />
            </template>
            <!-- 昵称/用户名合并双行；性别、邮箱、创建时间在编辑弹窗里可查，列表不再各占一列，1280 下不横向滚动 -->
            <el-table-column type="selection" width="42" align="center" />
            <el-table-column label="用户" min-width="148" show-overflow-tooltip align="center">
              <template #default="scope">
                <div class="user-name-cell">
                  <el-avatar v-if="scope.row.avatar" :src="scope.row.avatar" :size="24" />
                  <span v-else class="user-name-cell__text">
                    {{ getAvatarText(scope.row as UserItem) }}
                  </span>
                  <div class="user-name-cell__main">
                    <div>{{ scope.row.nickname || "-" }}</div>
                    <div class="page-text-sub">{{ scope.row.username }}</div>
                  </div>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="组织" min-width="105" show-overflow-tooltip align="center">
              <template #default="scope">{{ scope.row.deptName || "-" }}</template>
            </el-table-column>
            <el-table-column label="角色" min-width="96" show-overflow-tooltip align="center">
              <template #default="scope">{{ scope.row.roleNames || "-" }}</template>
            </el-table-column>
            <el-table-column prop="mobile" label="手机号码" width="130" align="center">
              <template #default="scope">{{ displayPhone(scope.row.mobile) }}</template>
            </el-table-column>
            <el-table-column label="状态" align="center" width="95">
              <template #default="scope">
                <el-switch
                  v-model="scope.row.status"
                  v-hasPerm="['sys:user:update']"
                  class="status-switch"
                  inline-prompt
                  active-text="正常"
                  inactive-text="禁用"
                  :active-value="CommonStatus.ENABLED"
                  :inactive-value="CommonStatus.DISABLED"
                  @change="handleStatusChange(scope.row as UserItem)"
                />
              </template>
            </el-table-column>
            <el-table-column label="操作" align="center" width="160">
              <template #default="scope">
                <div class="table-actions">
                  <el-button
                    v-hasPerm="'sys:user:update'"
                    type="primary"
                    size="small"
                    link
                    @click="handleEditClick(scope.row.id)"
                  >
                    编辑
                  </el-button>
                  <el-button
                    v-hasPerm="'sys:user:delete'"
                    type="danger"
                    size="small"
                    link
                    @click="handleDelete(scope.row.id)"
                  >
                    删除
                  </el-button>
                  <el-button
                    v-hasPerm="'sys:user:reset'"
                    type="primary"
                    size="small"
                    link
                    @click="openResetPasswordDialog(scope.row as UserItem)"
                  >
                    重置密码
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </AppTable>
        </div>

        <pagination
          v-if="total > 0"
          v-model:total="total"
          v-model:page="params.pageNum"
          v-model:limit="params.pageSize"
          @pagination="fetchData"
        />
      </el-card>
    </div>

    <!-- 用户表单 -->
    <el-drawer
      v-model="dialogState.visible"
      :title="dialogState.title"
      append-to-body
      :size="drawerSize"
      @close="closeDialog"
    >
      <el-form ref="userFormRef" :model="formData" :rules="rules" label-width="80px" @submit.prevent>
        <el-form-item label="用户名" prop="username">
          <el-input
            v-model="formData.username"
            :readonly="!!formData.id"
            placeholder="请输入用户名"
          />
        </el-form-item>

        <el-form-item label="用户昵称" prop="nickname">
          <el-input v-model="formData.nickname" placeholder="请输入用户昵称" />
        </el-form-item>

        <el-form-item label="所属组织" prop="deptId">
          <el-tree-select
            v-model="formData.deptId"
            placeholder="请选择所属组织"
            :data="deptOptions"
            filterable
            check-strictly
            :render-after-expand="false"
            @change="handleDeptChange"
          />
        </el-form-item>

        <el-form-item label="所属岗位" prop="stationId">
          <el-select
            v-model="formData.stationId"
            placeholder="请先选择所属组织"
            :disabled="!formData.deptId"
            :loading="stationLoading"
            clearable
            filterable
            class="w-full"
          >
            <el-option
              v-for="item in stationOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="性别" prop="gender">
          <el-select
            v-model="formData.gender"
            placeholder="请选择性别"
            clearable
            class="w-full"
          >
            <el-option label="男" :value="UserGender.MALE" />
            <el-option label="女" :value="UserGender.FEMALE" />
          </el-select>
        </el-form-item>

        <el-form-item label="角色" prop="roleIds">
          <el-select v-model="formData.roleIds" multiple placeholder="请选择">
            <el-option
              v-for="item in roleOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="手机号码" prop="mobile">
          <el-input v-model="formData.mobile" placeholder="请输入手机号码" maxlength="11" />
        </el-form-item>

        <el-form-item label="邮箱" prop="email">
          <el-input v-model="formData.email" placeholder="请输入邮箱" maxlength="50" />
        </el-form-item>

        <el-form-item label="状态" prop="status">
          <el-switch
            v-model="formData.status"
            class="status-switch"
            inline-prompt
            active-text="正常"
            inactive-text="禁用"
            :active-value="CommonStatus.ENABLED"
            :inactive-value="CommonStatus.DISABLED"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="submitting" @click="handleSubmit">保存</el-button>
          <el-button @click="closeDialog">取消</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 重置密码 -->
    <el-dialog
      v-model="resetPasswordDialog.visible"
      title="重置密码"
      :width="resetPasswordDialogWidth"
      append-to-body
      @closed="resetResetPasswordForm"
    >
      <div class="mb-16px">
        用户：{{ resetPasswordDialog.nickname || resetPasswordDialog.username || "-" }}
        <span v-if="resetPasswordDialog.nickname && resetPasswordDialog.username">
          （{{ resetPasswordDialog.username }}）
        </span>
      </div>

      <el-form
        ref="resetPasswordFormRef"
        :model="resetPasswordForm"
        :rules="resetPasswordRules"
        label-width="84px"
       @submit.prevent>
        <el-form-item label="新密码" prop="password">
          <el-input
            v-model="resetPasswordForm.password"
            type="password"
            show-password
            autocomplete="new-password"
            placeholder="请输入新密码"
            @keyup.enter="handleResetPasswordSubmit"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="dialog-footer">
          <el-button
            type="primary"
            :loading="resetPasswordSubmitting"
            @click="handleResetPasswordSubmit"
          >
            确定
          </el-button>
          <el-button @click="closeResetPasswordDialog">取消</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 用户导入 -->
    <UserImportDialog v-model="importDialogVisible" @import-success="handleQuery()" />
  </div>
</template>

<script setup lang="ts">
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";

import UserAPI from "@/api/system/user";
import OrgAPI from "@/api/org";
import StationAPI from "@/api/station";
import RoleAPI from "@/api/system/role";
import type { UserForm, UserItem, UserQueryParams } from "@/api/system/user";
import type { OptionItem } from "@/api/common";
import { useAppStore, useUserStore } from "@/stores";
import { usePageTable, useTableSelection } from "@/composables";
import { CommonStatus, DeviceEnum, DialogMode, UserGender } from "@/enums";
import { downloadFile } from "@/utils";
import { displayPhone } from "@/utils/phone-display";

import UserDeptTree from "./components/UserDeptTree.vue";
import UserImportDialog from "./components/UserImportDialog.vue";

// 提交态：与列表 loading 分离，避免保存期间整表转圈、按钮无反馈
const submitting = ref(false);
// 导出中禁用重复点击
const exporting = ref(false);

defineOptions({
  name: "User",
  inheritAttrs: false,
});

const appStore = useAppStore();
const userStore = useUserStore();

const tableWrapperRef = ref<HTMLElement | null>(null);
const { toggle: toggleFullscreen } = useFullscreen(tableWrapperRef);

const queryFormRef = ref<FormInstance>();
const userFormRef = ref<FormInstance>();
const resetPasswordFormRef = ref<FormInstance>();
const sidebarCollapsed = ref(false);

// 分页表格数据管理
const { loading, error, list, total, params, fetchData, handleQuery, handleResetQuery } =
  usePageTable<UserItem, UserQueryParams>({
    initialParams: {
      pageNum: 1,
      pageSize: 10,
    },
    request: UserAPI.getPage,
    onBeforeReset: () => queryFormRef.value?.resetFields(),
  });

const { selectedIds, hasSelection, handleSelectionChange } = useTableSelection<UserItem>();

const dialogState = reactive({
  visible: false,
  title: "",
  mode: DialogMode.CREATE,
});

const importDialogVisible = ref(false);
const resetPasswordSubmitting = ref(false);

const initialFormData: UserForm = {
  status: CommonStatus.ENABLED,
};

const formData = reactive<UserForm>({ ...initialFormData });

type ResetPasswordForm = {
  password: string;
};

const resetPasswordDialog = reactive({
  visible: false,
  userId: "",
  username: "",
  nickname: "",
});

const resetPasswordForm = reactive<ResetPasswordForm>({
  password: "",
});

const deptOptions = ref<OptionItem[]>([]);
const roleOptions = ref<OptionItem[]>([]);
const stationOptions = ref<OptionItem[]>([]);
const stationLoading = ref(false);

const drawerSize = computed(() => (appStore.device === DeviceEnum.DESKTOP ? "600px" : "90%"));

const resetPasswordDialogWidth = computed(() =>
  appStore.device === DeviceEnum.DESKTOP ? "420px" : "90%"
);

const rules: FormRules<UserForm> = {
  username: [{ required: true, message: "请输入用户名", trigger: "blur" }],
  nickname: [{ required: true, message: "请输入用户昵称", trigger: "blur" }],
  // 字段名 deptId 为跨端契约（后端 UserService 注释：deptId ↔ AuthUser.orgId），实际语义是组织，勿改名
  deptId: [{ required: true, message: "请选择所属组织", trigger: "change" }],
  roleIds: [{ required: true, message: "请选择用户角色", trigger: "change" }],
  email: [{ type: "email", message: "请输入正确的邮箱地址", trigger: "blur" }],
  mobile: [{ pattern: /^1[3-9]\d{9}$/, message: "请输入正确的手机号码", trigger: "blur" }],
};

const resetPasswordRules: FormRules<ResetPasswordForm> = {
  password: [
    { required: true, message: "请输入新密码", trigger: "blur" },
    { min: 6, message: "密码至少需要6位字符", trigger: "blur" },
  ],
};

/**
 * 取昵称/用户名首字母作为头像占位文本
 *
 * @param row 用户行数据
 */
function getAvatarText(row: UserItem): string {
  const text = row.nickname || row.username || "?";
  return text.slice(0, 1).toUpperCase();
}

/**
 * 加载表单所需的下拉选项（角色 + 组织），并行请求
 */
async function loadFormOptions(): Promise<void> {
  try {
    [roleOptions.value, deptOptions.value] = await Promise.all([
      RoleAPI.getOptions(),
      OrgAPI.getOptions(),
    ]);
  } catch {
    // 失败由请求拦截器统一提示，清空选项避免展示上一次的残留
    roleOptions.value = [];
    deptOptions.value = [];
  }
}

/**
 * 按机构加载岗位下拉选项（stationId 为字符串，与后端 v1 契约一致）
 */
async function loadStationsByOrg(deptId?: string): Promise<void> {
  stationOptions.value = [];
  formData.stationId = undefined;
  if (!deptId) return;
  stationLoading.value = true;
  try {
    const orgId = Number(deptId);
    const result = await StationAPI.page({ pageNo: 1, size: 100, orgId });
    stationOptions.value = (result.records ?? []).map((s) => ({
      value: String(s.id),
      label: s.name,
    }));
  } catch {
    // 失败由请求拦截器统一提示，保持选项为空，供重试
    return;
  } finally {
    stationLoading.value = false;
  }
}

/**
 * 表单内切换组织时联动刷新岗位选项（参数名 deptId 为历史契约，承载的是 orgId）
 */
function handleDeptChange(deptId?: string): void {
  loadStationsByOrg(deptId);
}

/**
 * 行内启停用用户；失败回滚开关状态
 */
async function handleStatusChange(row: UserItem): Promise<void> {
  const target = row.status === CommonStatus.ENABLED ? CommonStatus.DISABLED : CommonStatus.ENABLED;
  const status = row.status ?? CommonStatus.DISABLED;
  try {
    await ElMessageBox.confirm(
      status === CommonStatus.DISABLED ? "确认停用该用户吗？" : "确认启用该用户吗？",
      "提示",
      {
        confirmButtonText: status === CommonStatus.DISABLED ? "停用" : "启用",
        cancelButtonText: "取消",
        type: "warning",
      }
    );
  } catch {
    row.status = target;
    return;
  }
  try {
    await UserAPI.changeStatus(String(row.id), status);
    ElMessage.success(status === CommonStatus.ENABLED ? "已启用" : "已禁用");
  } catch {
    row.status = target;
  }
}

/**
 * 打开用户表单弹窗
 */
function openDialog(): void {
  dialogState.visible = true;
}

/**
 * 关闭用户表单弹窗并清理临时状态
 */
function closeDialog(): void {
  dialogState.visible = false;
  resetForm();
}

/**
 * 重置表单数据和验证状态
 */
function resetForm(): void {
  userFormRef.value?.resetFields();
  userFormRef.value?.clearValidate();
  Object.keys(formData).forEach((key) => {
    delete (formData as Record<string, unknown>)[key];
  });
  Object.assign(formData, initialFormData);
}

/**
 * 打开新增弹窗
 */
async function handleCreateClick(): Promise<void> {
  dialogState.title = "新增用户";
  dialogState.mode = DialogMode.CREATE;
  await loadFormOptions();
  openDialog();
}

/**
 * 打开编辑弹窗并回填数据
 */
async function handleEditClick(id: string): Promise<void> {
  dialogState.title = "修改用户";
  dialogState.mode = DialogMode.EDIT;
  try {
    await loadFormOptions();
    const data = await UserAPI.getFormData(id);
    Object.assign(formData, data);
    await loadStationsByOrg(data.deptId);
    // 回显岗位选择（loadStationsByOrg 会清空 stationId，需在选项加载后回填）
    formData.stationId = data.stationId;
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回，不打开残缺表单
    return;
  }
  openDialog();
}

// 校验并提交用户表单
const handleSubmit = useDebounceFn(async () => {
  const valid = await userFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;

  submitting.value = true;
  try {
    if (formData.id) {
      await UserAPI.update(formData.id, formData);
      ElMessage.success("修改用户成功");
    } else {
      await UserAPI.create(formData);
      ElMessage.success("新增用户成功");
    }
    closeDialog();
    handleQuery();
  } catch {
    // 失败由请求拦截器统一提示，保持抽屉与填写内容供重试
    return;
  } finally {
    submitting.value = false;
  }
}, 300);

/**
 * 删除单个或批量用户，删除前拦住"把自己删掉"这条路径
 *
 * @param id 指定时按单个用户删除，不指定时删除表格勾选项
 */
async function handleDelete(id?: string): Promise<void> {
  const userIds = id ?? selectedIds.value.join(",");
  if (!userIds) {
    ElMessage.warning("请勾选删除项");
    return;
  }

  // 安全检查：防止删除当前登录用户
  const currentUserId = userStore.userInfo?.userId;
  if (currentUserId) {
    const isCurrentUserInList = id
      ? id === currentUserId
      : selectedIds.value.some((selectedId) => String(selectedId) === currentUserId);
    if (isCurrentUserInList) {
      ElMessage.error("不能删除当前登录用户");
      return;
    }
  }

  try {
    await ElMessageBox.confirm("确认删除选中的用户吗？", "警告", {
      confirmButtonText: "删除",
      cancelButtonText: "取消",
      type: "warning",
    });
  } catch {
    ElMessage.info("已取消删除");
    return;
  }

  loading.value = true;
  try {
    await UserAPI.deleteByIds(userIds);
  } catch {
    // 失败由请求拦截器统一提示，静默返回
    return;
  } finally {
    loading.value = false;
  }
  ElMessage.success("删除成功");
  handleQuery();
}

/**
 * 导出当前查询条件下的用户列表
 */
async function handleExport(): Promise<void> {
  exporting.value = true;
  try {
    const response = await UserAPI.export(params);
    downloadFile(response);
    ElMessage.success("导出成功");
  } catch {
    // 失败由请求拦截器统一提示，静默返回
    return;
  } finally {
    exporting.value = false;
  }
}

/**
 * 打开用户导入弹窗
 */
function openImportDialog(): void {
  importDialogVisible.value = true;
}

/**
 * 打开重置密码弹窗
 *
 * @param row 用户行数据
 */
function openResetPasswordDialog(row: UserItem): void {
  resetPasswordDialog.userId = row.id;
  resetPasswordDialog.username = row.username ?? "";
  resetPasswordDialog.nickname = row.nickname ?? "";
  resetPasswordDialog.visible = true;

  nextTick(() => {
    resetPasswordFormRef.value?.clearValidate();
  });
}

/**
 * 关闭重置密码弹窗
 */
function closeResetPasswordDialog(): void {
  resetPasswordDialog.visible = false;
}

/**
 * 重置密码表单状态
 */
function resetResetPasswordForm(): void {
  resetPasswordFormRef.value?.resetFields();
  resetPasswordFormRef.value?.clearValidate();
  resetPasswordForm.password = "";
  resetPasswordDialog.userId = "";
  resetPasswordDialog.username = "";
  resetPasswordDialog.nickname = "";
}

// 提交重置密码
const handleResetPasswordSubmit = useDebounceFn(async () => {
  const valid = await resetPasswordFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid || !resetPasswordDialog.userId) return;

  resetPasswordSubmitting.value = true;
  try {
    await UserAPI.resetPassword(resetPasswordDialog.userId, resetPasswordForm.password);
    closeResetPasswordDialog();
  } catch {
    // 失败由请求拦截器统一提示，保持弹窗与输入供重试
    return;
  } finally {
    resetPasswordSubmitting.value = false;
  }
  ElMessage.success("密码重置成功");
}, 300);

onMounted(() => {
  handleQuery();
});
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 用户状态属「已完成」语义，开启态用成功色，不占品牌红 */
.status-switch {
  --el-switch-on-color: var(--state-success);
}

.user-name-cell {
  display: inline-flex;
  gap: var(--space-2);
  align-items: center;
  min-width: 0;
  max-width: 100%;

  &__main {
    min-width: 0;
    line-height: 1.35;
  }

  &__text {
    display: inline-flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 24px;
    height: 24px;
    font-size: var(--font-tip);
    font-weight: var(--font-weight-medium);
    color: var(--el-color-primary);
    background: var(--el-color-primary-light-9);
    border-radius: 50%;
  }
}
</style>
