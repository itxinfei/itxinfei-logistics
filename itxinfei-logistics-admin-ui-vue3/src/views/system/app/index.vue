<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form ref="queryFormRef" :model="params" :inline="true" @submit.prevent>
        <el-form-item label="关键字" prop="keywords">
          <el-input
            v-model="params.keywords"
            placeholder="应用名称/编码/AppId"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item label="平台" prop="platform">
          <el-select
            v-model="params.platform"
            class="query-platform-select"
            placeholder="全部"
            clearable
          >
            <el-option
              v-for="item in platformOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="状态" prop="status">
          <el-select v-model="params.status" class="query-status-select" placeholder="全部" clearable>
            <el-option label="正常" :value="CommonStatus.ENABLED" />
            <el-option label="禁用" :value="CommonStatus.DISABLED" />
          </el-select>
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
          <el-button v-hasPerm="['sys:app:create']" type="primary" @click="handleCreateClick">
            新增
          </el-button>
          <el-button
            v-hasPerm="['sys:app:delete']"
            type="danger"
            :disabled="!hasSelection"
            @click="handleBatchDelete"
          >
            删除
          </el-button>
        </div>
        <div class="page-toolbar__right">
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
          ref="dataTableRef"
          v-loading="loading"
          class="page-table"
          :data="list"
          border
          highlight-current-row
          @selection-change="handleSelectionChange"
        >
          <template #empty>
            <el-empty v-if="error" description="加载失败">
              <el-button type="primary" @click="fetchData">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column type="selection" width="55" align="center" />
          <!-- 应用名称与应用编码合并双行，1280 下不再横向滚动 -->
          <el-table-column label="应用" min-width="160" show-overflow-tooltip align="center">
            <template #default="scope">
              <div>{{ scope.row.appName }}</div>
              <div class="page-text-sub">{{ scope.row.appCode }}</div>
            </template>
          </el-table-column>
          <el-table-column key="platform" label="平台" width="100" align="center">
            <template #default="scope">
              <el-tag v-if="resolvePlatformLabel(scope.row.platform) !== '-'">
                {{ resolvePlatformLabel(scope.row.platform) }}
              </el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column
            key="appId"
            label="AppId"
            prop="appId"
            min-width="150"
            show-overflow-tooltip align="center"/>
          <el-table-column label="状态" width="85" align="center">
            <template #default="scope">
              <el-switch
                v-model="scope.row.status"
                v-hasPerm="['sys:app:change-status']"
                :active-value="CommonStatus.ENABLED"
                :inactive-value="CommonStatus.DISABLED"
                @change="handleStatusChange(scope.row as AppItem)"
              />
            </template>
          </el-table-column>
          <el-table-column
            key="remark"
            label="备注"
            prop="remark"
            min-width="140"
            show-overflow-tooltip align="center"/>
          <el-table-column key="createTime" label="创建时间" width="165" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.createTime || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="130" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button
                  v-hasPerm="['sys:app:update']"
                  type="primary"
                  size="small"
                  link
                  @click="handleEditClick(String(scope.row.id))"
                >
                  编辑
                </el-button>
                <el-button
                  v-hasPerm="['sys:app:delete']"
                  type="danger"
                  size="small"
                  link
                  @click="handleDelete(String(scope.row.id))"
                >
                  删除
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
        class="page-pagination"
        @pagination="fetchData"
      />
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.title" width="640px" @close="closeDialog">
      <el-form ref="dataFormRef" :model="formData" :rules="rules" label-width="100px" @submit.prevent>
        <el-form-item label="应用名称" prop="appName">
          <el-input v-model="formData.appName" placeholder="请输入应用名称" :maxlength="100" />
        </el-form-item>

        <el-form-item label="应用编码" prop="appCode">
          <el-input v-model="formData.appCode" placeholder="请输入应用编码" :maxlength="100" />
        </el-form-item>

        <el-form-item label="平台" prop="platform">
          <el-select v-model="formData.platform" class="w-full" placeholder="请选择平台">
            <el-option
              v-for="item in platformOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>

        <el-form-item label="AppId" prop="appId">
          <el-input v-model="formData.appId" placeholder="请输入微信/平台 AppId" :maxlength="64" />
        </el-form-item>

        <el-form-item label="AppSecret" prop="appSecret">
          <el-input
            v-model="formData.appSecret"
            placeholder="请输入 AppSecret（可选）"
            :maxlength="256"
            show-password
          />
        </el-form-item>

        <el-form-item label="商户号" prop="merchantId">
          <el-input
            v-model="formData.merchantId"
            placeholder="请输入商户号（可选）"
            :maxlength="64"
          />
        </el-form-item>

        <el-form-item label="商户密钥" prop="merchantKey">
          <el-input
            v-model="formData.merchantKey"
            placeholder="请输入商户密钥（可选）"
            :maxlength="512"
            show-password
          />
        </el-form-item>

        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="formData.status">
            <el-radio :value="CommonStatus.ENABLED">正常</el-radio>
            <el-radio :value="CommonStatus.DISABLED">禁用</el-radio>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="备注" prop="remark">
          <el-input
            v-model="formData.remark"
            :rows="3"
            :maxlength="255"
            show-word-limit
            type="textarea"
            placeholder="请输入备注（可选）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="submitting" @click="handleSubmit">保存</el-button>
          <el-button @click="closeDialog">取消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { useFullscreen } from "@vueuse/core";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { FullScreen, Refresh } from "@element-plus/icons-vue";
import { usePageTable, useTableSelection } from "@/composables";
import AppAPI from "@/api/system/app";
import type { AppItem, AppForm, AppQueryParams, AppPlatform } from "@/api/system/app";
import { CommonStatus } from "@/enums";

defineOptions({
  name: "App",
  inheritAttrs: false,
});

const queryFormRef = ref<FormInstance>();
const dataFormRef = ref<FormInstance>();
const tableWrapperRef = ref<HTMLElement | null>(null);
const { toggle: toggleFullscreen } = useFullscreen(tableWrapperRef);

// 三方平台下拉选项
const platformOptions: Array<{ value: AppPlatform; label: string }> = [
  { value: "WECHAT_MP", label: "微信公众号" },
  { value: "WECHAT_MINI", label: "微信小程序" },
  { value: "ALIPAY", label: "支付宝" },
  { value: "APPLE", label: "苹果" },
  { value: "QQ", label: "QQ" },
];

/**
 * 根据平台值解析中文名称
 */
function resolvePlatformLabel(platform?: string): string {
  return platformOptions.find((item) => item.value === platform)?.label || "-";
}

const initialFormData: AppForm = {
  appName: "",
  appCode: "",
  platform: "WECHAT_MINI",
  appId: "",
  appSecret: "",
  merchantId: "",
  merchantKey: "",
  status: CommonStatus.ENABLED,
  remark: "",
};

// 应用表格数据
const { loading, error, list, total, params, fetchData, handleQuery, handleResetQuery } =
  usePageTable<AppItem, AppQueryParams>({
    initialParams: {
      pageNum: 1,
      pageSize: 10,
      keywords: "",
      status: undefined,
      platform: undefined,
    },
    request: AppAPI.getPage,
    onBeforeReset: () => queryFormRef.value?.resetFields(),
  });

// 提交态：与列表 loading 分离，避免保存期间整表转圈、按钮无反馈
const submitting = ref(false);

const { selectedIds, hasSelection, handleSelectionChange } = useTableSelection<AppItem>();

const dialog = reactive({
  title: "",
  visible: false,
});

const formData = reactive<AppForm>({ ...initialFormData });

const rules: FormRules<AppForm> = {
  appName: [{ required: true, message: "请输入应用名称", trigger: "blur" }],
  appCode: [{ required: true, message: "请输入应用编码", trigger: "blur" }],
  platform: [{ required: true, message: "请选择平台", trigger: "change" }],
  appId: [{ required: true, message: "请输入 AppId", trigger: "blur" }],
};

/**
 * 关闭弹窗并重置表单
 */
function closeDialog(): void {
  dialog.visible = false;
  resetForm();
}

/**
 * 重置表单数据为初始值并清理校验
 */
function resetForm(): void {
  dataFormRef.value?.resetFields();
  dataFormRef.value?.clearValidate();
  Object.keys(formData).forEach((key) => {
    delete (formData as Record<string, unknown>)[key];
  });
  Object.assign(formData, initialFormData);
}

/**
 * 打开新增弹窗
 */
function handleCreateClick(): void {
  dialog.title = "新增应用";
  dialog.visible = true;
}

/**
 * 打开编辑弹窗并回填数据
 */
async function handleEditClick(id: string): Promise<void> {
  dialog.title = "修改应用";
  let data: Awaited<ReturnType<typeof AppAPI.getFormData>>;
  try {
    data = await AppAPI.getFormData(id);
  } catch {
    // 失败提示由请求拦截器统一弹出，此处不开弹窗，避免展示残缺表单
    return;
  }
  Object.assign(formData, data);
  dialog.visible = true;
}

/**
 * 切换应用状态
 */
async function handleStatusChange(row: AppItem): Promise<void> {
  const id = String(row.id);
  const status = row.status as number;
  const previous = status === CommonStatus.ENABLED ? CommonStatus.DISABLED : CommonStatus.ENABLED;
  try {
    await ElMessageBox.confirm(
      status === CommonStatus.DISABLED ? "确认停用该应用吗？" : "确认启用该应用吗？",
      "提示",
      {
        confirmButtonText: status === CommonStatus.DISABLED ? "停用" : "启用",
        cancelButtonText: "取消",
        type: "warning",
      }
    );
  } catch {
    row.status = previous;
    return;
  }
  try {
    await AppAPI.updateStatus(id, status);
    ElMessage.success("状态已更新");
  } catch {
    row.status = previous;
  }
}

/**
 * 提交应用表单
 */
async function handleSubmit(): Promise<void> {
  const valid = await dataFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;

  submitting.value = true;
  try {
    const id = formData.id;
    if (id) {
      await AppAPI.update(id, formData);
      ElMessage.success("修改成功");
    } else {
      await AppAPI.create(formData);
      ElMessage.success("新增成功");
    }
    closeDialog();
    handleResetQuery();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    submitting.value = false;
  }
}

/**
 * 批量删除应用
 */
function handleBatchDelete(): void {
  handleDelete();
}

/**
 * 删除应用（单个或批量）
 */
async function handleDelete(id?: string): Promise<void> {
  const ids = id || selectedIds.value.join(",");
  if (!ids) {
    ElMessage.warning("请勾选删除项");
    return;
  }

  try {
    await ElMessageBox.confirm("确认删除已选中的数据项?", "警告", {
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
    await AppAPI.deleteByIds(ids);
    ElMessage.success("删除成功");
    handleResetQuery();
  } catch {
    // 失败提示由请求拦截器统一弹出，静默返回
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  handleQuery();
});
</script>

<style scoped lang="scss">
/* 查询区控件固定宽度（原模板内联 style 收口为类） */
.query-platform-select {
  width: 140px;
}

.query-status-select {
  width: 120px;
}
</style>
