<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form ref="queryFormRef" :model="params" :inline="true" label-suffix=":" @submit.prevent>
        <el-form-item label="标题" prop="title">
          <el-input
            v-model="params.title"
            placeholder="标题"
            clearable
            @keyup.enter="handleQuery()"
          />
        </el-form-item>

        <el-form-item label="发布状态" prop="publishStatus">
          <el-select
            v-model="params.publishStatus"
            clearable
            placeholder="全部"
            class="field-w100"
          >
            <el-option :value="NoticePublishStatus.DRAFT" label="未发布" />
            <el-option :value="NoticePublishStatus.PUBLISHED" label="已发布" />
            <el-option :value="NoticePublishStatus.REVOKED" label="已撤回" />
          </el-select>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="handleQuery()">搜索</el-button>
          <el-button @click="handleResetQuery()">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card ref="tableWrapperRef" class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-button v-hasPerm="['sys:notice:create']" type="primary" @click="openDialog()">
            新增通知
          </el-button>
          <el-button
            v-hasPerm="['sys:notice:delete']"
            type="danger"
            :disabled="!hasSelection"
            @click="handleDelete()"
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
        <el-table
          ref="dataTableRef"
          v-loading="loading"
          :data="list"
          class="page-table"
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
          <el-table-column label="通知标题" prop="title" min-width="180" show-overflow-tooltip align="center"/>
          <el-table-column align="center" label="通知类型" width="100">
            <template #default="scope">
              <DictTag v-model="scope.row.type" :code="'notice_type'" />
            </template>
          </el-table-column>
          <el-table-column align="center" label="发布人" prop="publisherName" width="90" show-overflow-tooltip />
          <el-table-column align="center" label="通知等级" width="85">
            <template #default="scope">
              <DictTag v-model="scope.row.level" code="notice_level" />
            </template>
          </el-table-column>
          <el-table-column align="center" label="目标" width="80">
            <template #default="scope">
              <el-tag v-if="scope.row.targetType === NOTICE_TARGET_ALL" type="warning">全体</el-tag>
              <el-tag v-if="scope.row.targetType === NOTICE_TARGET_SPECIFIED" type="success">
                指定
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column align="center" label="发布状态" width="85">
            <template #default="scope">
              <el-tag v-if="scope.row.publishStatus === NoticePublishStatus.DRAFT" type="info">
                未发布
              </el-tag>
              <el-tag
                v-else-if="scope.row.publishStatus === NoticePublishStatus.PUBLISHED"
                type="success"
              >
                已发布
              </el-tag>
              <el-tag v-else-if="scope.row.publishStatus === NoticePublishStatus.REVOKED" type="warning">
                已撤回
              </el-tag>
            </template>
          </el-table-column>
          <!-- 创建时间与发布/撤回时间堆成两行，省一列宽度 -->
          <el-table-column label="时间" width="175" align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.createTime || "-" }}</div>
              <div
                v-if="scope.row.publishStatus === NoticePublishStatus.PUBLISHED"
                class="page-text-sub page-cell-nowrap"
              >
                发布 {{ scope.row.publishTime || "-" }}
              </div>
              <div
                v-else-if="scope.row.publishStatus === NoticePublishStatus.REVOKED"
                class="page-text-sub page-cell-nowrap"
              >
                撤回 {{ scope.row.revokeTime || "-" }}
              </div>
            </template>
          </el-table-column>
          <el-table-column align="center" label="操作" width="160">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" size="small" link @click="openDetailDialog(scope.row.id)">
                  查看
                </el-button>
                <el-button
                  v-if="scope.row.publishStatus !== NoticePublishStatus.PUBLISHED"
                  v-hasPerm="['sys:notice:publish']"
                  type="primary"
                  size="small"
                  link
                  @click="handlePublish(scope.row.id)"
                >
                  发布
                </el-button>
                <el-button
                  v-if="scope.row.publishStatus === NoticePublishStatus.PUBLISHED"
                  v-hasPerm="['sys:notice:revoke']"
                  type="primary"
                  size="small"
                  link
                  @click="handleRevoke(scope.row.id)"
                >
                  撤回
                </el-button>
                <el-dropdown
                  v-if="scope.row.publishStatus !== NoticePublishStatus.PUBLISHED"
                  trigger="click"
                  @command="(cmd: string) => handleNoticeRowCommand(cmd, scope.row as NoticeItem)"
                >
                  <el-button type="info" size="small" link>更多</el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item v-if="hasPerm('sys:notice:update')" command="edit">编辑</el-dropdown-item>
                      <el-dropdown-item v-if="hasPerm('sys:notice:delete')" command="delete" divided>
                        删除
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </el-table>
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

    <el-dialog
      v-model="dialogState.visible"
      :show-close="false"
      :fullscreen="dialogState.fullscreen"
      top="6vh"
      width="70%"
      class="notice-dialog"
      @close="closeDialog"
    >
      <template #header>
        <div class="flex-x-between">
          <span>{{ dialogState.title }}</span>
          <div class="dialog-toolbar">
            <el-button circle aria-label="切换全屏" @click="toggleDialogFullscreen">
              <template #icon>
                <FullScreen v-if="!dialogState.fullscreen" />
                <CopyDocument v-else />
              </template>
            </el-button>
            <el-button circle aria-label="关闭" @click="closeDialog">
              <template #icon>
                <Close />
              </template>
            </el-button>
          </div>
        </div>
      </template>
      <el-form ref="noticeFormRef" :model="formData" :rules="rules" label-width="100px" @submit.prevent>
        <el-form-item label="通知标题" prop="title">
          <el-input v-model="formData.title" placeholder="通知标题" clearable />
        </el-form-item>

        <el-form-item label="通知类型" prop="type">
          <DictSelect v-model="formData.type" code="notice_type" />
        </el-form-item>
        <el-form-item label="通知等级" prop="level">
          <DictSelect v-model="formData.level" code="notice_level" />
        </el-form-item>
        <el-form-item label="目标类型" prop="targetType">
          <el-radio-group
            v-model="formData.targetType"
            @change="noticeFormRef?.clearValidate('targetUsers')"
          >
            <el-radio :value="NOTICE_TARGET_ALL">全体</el-radio>
            <el-radio :value="NOTICE_TARGET_SPECIFIED">指定</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item
          v-if="formData.targetType === NOTICE_TARGET_SPECIFIED"
          label="指定用户"
          prop="targetUsers"
        >
          <el-select
            v-model="formData.targetUsers"
            multiple
            filterable
            placeholder="请选择指定用户"
            class="w-full"
          >
            <el-option
              v-for="item in userOptions"
              :key="item.value"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="通知内容" prop="content">
          <WangEditor v-model="formData.content" height="350px" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="submitting" @click="handleSubmit()">保存</el-button>
          <el-button :disabled="submitting" @click="closeDialog()">取消</el-button>
        </div>
      </template>
    </el-dialog>
    <el-dialog
      v-model="detailDialog.visible"
      :show-close="false"
      width="50%"
      append-to-body
      @close="closeDetailDialog"
    >
      <template #header>
        <div class="flex-x-between">
          <span>通知公告详情</span>
          <div class="dialog-toolbar">
            <el-button circle aria-label="关闭" @click="closeDetailDialog">
              <template #icon>
                <Close />
              </template>
            </el-button>
          </div>
        </div>
      </template>
      <el-descriptions :column="1">
        <el-descriptions-item label="标题：">
          {{ currentNotice.title }}
        </el-descriptions-item>
        <el-descriptions-item label="发布状态：">
          <el-tag v-if="currentNotice.publishStatus === NoticePublishStatus.DRAFT" type="info">
            未发布
          </el-tag>
          <el-tag
            v-else-if="currentNotice.publishStatus === NoticePublishStatus.PUBLISHED"
            type="success"
          >
            已发布
          </el-tag>
          <el-tag v-else-if="currentNotice.publishStatus === NoticePublishStatus.REVOKED" type="warning">
            已撤回
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="发布人：">
          {{ currentNotice.publisherName }}
        </el-descriptions-item>
        <el-descriptions-item label="发布时间：">
          {{ currentNotice.publishTime }}
        </el-descriptions-item>
        <el-descriptions-item label="公告内容：">
          <div class="notice-content" v-html="sanitizedContent" />
        </el-descriptions-item>
      </el-descriptions>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { Close, CopyDocument, FullScreen, Refresh } from "@element-plus/icons-vue";

import DOMPurify from "dompurify";

import NoticeAPI from "@/api/system/notice";
import type { NoticeDetail, NoticeForm, NoticeItem, NoticeQueryParams } from "@/api/system/notice";
import UserAPI from "@/api/system/user";
import type { OptionItem } from "@/api/common";
import { usePageTable, useTableSelection } from "@/composables";
import { NoticePublishStatus } from "@/enums";
import { hasPerm } from "@/utils/auth";

defineOptions({
  name: "Notice",
  inheritAttrs: false,
});

const tableWrapperRef = ref<HTMLElement | null>(null);
const { toggle: toggleFullscreen } = useFullscreen(tableWrapperRef);

const queryFormRef = ref<FormInstance>();
const noticeFormRef = ref<FormInstance>();

// 通知目标类型：1=全体，2=指定用户
const NOTICE_TARGET_ALL = 1;
const NOTICE_TARGET_SPECIFIED = 2;

// 分页表格数据管理
const { loading, error, list, total, params, fetchData, handleQuery, handleResetQuery } =
  usePageTable<NoticeItem, NoticeQueryParams>({
    initialParams: {
      pageNum: 1,
      pageSize: 10,
      title: "",
      publishStatus: undefined,
    },
    request: NoticeAPI.getPage,
    onBeforeReset: () => queryFormRef.value?.resetFields(),
  });

const { selectedIds, hasSelection, handleSelectionChange } = useTableSelection<NoticeItem>();

const userOptions = ref<OptionItem[]>([]);

// 弹窗提交中：禁用确定/取消，防止重复提交
const submitting = ref(false);

const dialogState = reactive({
  title: "",
  visible: false,
  fullscreen: false,
});

const initialFormData: NoticeForm = {
  level: "L",
  targetType: NOTICE_TARGET_ALL,
};

const formData = reactive<NoticeForm>({ ...initialFormData });

const rules: FormRules<NoticeForm> = {
  title: [{ required: true, message: "请输入通知标题", trigger: "blur" }],
  content: [
    {
      required: true,
      message: "请输入通知内容",
      trigger: "blur",
      validator: (rule, value: string, callback) => {
        if (!value.replace(/<[^>]+>/g, "").trim()) {
          callback(new Error("请输入通知内容"));
        } else {
          callback();
        }
      },
    },
  ],
  type: [{ required: true, message: "请选择通知类型", trigger: "change" }],
  targetUsers: [
    {
      trigger: "change",
      validator: (_rule, value: number[], callback) => {
        if (formData.targetType === NOTICE_TARGET_SPECIFIED && (!value || value.length === 0)) {
          callback(new Error("请选择指定用户"));
        } else {
          callback();
        }
      },
    },
  ],
};

const detailDialog = reactive({
  visible: false,
});
const currentNotice = ref<NoticeDetail>({});
/** 公告正文（XSS 净化后再 v-html，f5 安全项） */
const sanitizedContent = computed(() => DOMPurify.sanitize(currentNotice.value?.content ?? ""));

/**
 * 将目标用户值（可能是数组、JSON 字符串、逗号分隔字符串）标准化为数字数组
 * 用于编辑回显时兼容后端返回的多种形态
 *
 * @param value 后端返回的原始值
 */
function normalizeTargetUsers(value?: unknown): number[] {
  if (!value) {
    return [];
  }
  /**
   * 把数组转成数字数组，过滤掉非数字
   */
  const toNumberArray = (arr: unknown[]): number[] =>
    arr.map((v) => Number(v)).filter((v) => Number.isFinite(v));
  if (Array.isArray(value)) {
    return toNumberArray(value);
  }
  if (typeof value === "string") {
    try {
      const parsed = JSON.parse(value);
      if (Array.isArray(parsed)) {
        return toNumberArray(parsed);
      }
      return value
        .split(",")
        .filter(Boolean)
        .map((v) => Number(v))
        .filter((v) => Number.isFinite(v));
    } catch {
      return value
        .split(",")
        .filter(Boolean)
        .map((v) => Number(v))
        .filter((v) => Number.isFinite(v));
    }
  }
  return [];
}

/**
 * 构造提交给后端的 payload
 * 目标类型为"全体"时清空指定用户，避免残留上一次"指定"时的选择
 */
function buildSubmitPayload(): NoticeForm {
  return {
    ...formData,
    targetUsers:
      formData.targetType === NOTICE_TARGET_SPECIFIED ? (formData.targetUsers ?? []) : [],
  };
}

/**
 * 重置表单数据和验证状态
 * 重置表单数据
 */
function resetForm(): void {
  noticeFormRef.value?.resetFields();
  noticeFormRef.value?.clearValidate();
  Object.keys(formData).forEach((key) => {
    delete (formData as Record<string, unknown>)[key];
  });
  Object.assign(formData, initialFormData);
}

/**
 * 切换表单弹窗的全屏状态
 */
function toggleDialogFullscreen(): void {
  dialogState.fullscreen = !dialogState.fullscreen;
}

/**
 * 打开新增/编辑通知弹窗
 *
 * @param id 通知 ID（编辑时传入）
 */
async function openDialog(id?: string): Promise<void> {
  dialogState.fullscreen = false;
  // 先取数回填再开弹窗，避免空表单闪现或在 id 回填前误走新增
  let users: OptionItem[];
  let form: NoticeForm | undefined;
  try {
    [users, form] = await Promise.all([
      UserAPI.getOptions(),
      id ? NoticeAPI.getFormData(id) : Promise.resolve(undefined),
    ]);
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回，不打开残缺表单
    return;
  }
  userOptions.value = users;

  if (id && form) {
    dialogState.title = "修改公告";
    Object.assign(formData, {
      ...form,
      targetUsers: normalizeTargetUsers(form.targetUsers),
    });
  } else {
    resetForm();
    dialogState.title = "新增公告";
  }
  dialogState.visible = true;
}

/**
 * 关闭表单弹窗并重置表单
 */
function closeDialog(): void {
  dialogState.visible = false;
  dialogState.fullscreen = false;
  resetForm();
}

/**
 * 校验并提交通知表单
 */
async function handleSubmit(): Promise<void> {
  const valid = await noticeFormRef.value?.validate().then(
    () => true,
    () => false
  );
  if (!valid) return;

  submitting.value = true;
  try {
    const payload = buildSubmitPayload();
    const id = formData.id;
    if (id) {
      await NoticeAPI.update(id, payload);
      ElMessage.success("修改成功");
    } else {
      await NoticeAPI.create(payload);
      ElMessage.success("新增成功");
    }
    closeDialog();
    handleResetQuery();
  } catch {
    // 失败（含后端业务错误）已由请求拦截器统一提示，保持弹窗与填写内容供重试
  } finally {
    submitting.value = false;
  }
}

/**
 * 发布通知公告
 *
 * @param id 通知 ID
 */
async function handlePublish(id: string): Promise<void> {
  try {
    await ElMessageBox.confirm("确认发布该通知吗？发布后目标用户即可见。", "发布确认", {
      confirmButtonText: "发布",
      cancelButtonText: "取消",
      type: "warning",
    });
  } catch {
    ElMessage.info("已取消发布");
    return;
  }

  try {
    await NoticeAPI.publish(id);
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回
    return;
  }
  ElMessage.success("发布成功");
  fetchData();
}

/**
 * 撤回通知公告
 *
 * @param id 通知 ID
 */
async function handleRevoke(id: string): Promise<void> {
  try {
    await ElMessageBox.confirm("确认撤回该通知吗？撤回后目标用户不可见。", "撤回确认", {
      confirmButtonText: "撤回",
      cancelButtonText: "取消",
      type: "warning",
    });
  } catch {
    ElMessage.info("已取消撤回");
    return;
  }

  try {
    await NoticeAPI.revoke(id);
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回
    return;
  }
  ElMessage.success("撤回成功");
  fetchData();
}

/**
 * 删除单个或批量通知
 *
 * @param id 指定时删除单个通知；不指定时删除表格勾选项
 */
/**
 * 列表「更多」下拉分发：编辑/删除收进菜单，调用路径与原按钮一致
 */
async function handleNoticeRowCommand(command: string, row: NoticeItem): Promise<void> {
  if (command === "edit") openDialog(row.id);
  else if (command === "delete") await handleDelete(row.id);
}

async function handleDelete(id?: string): Promise<void> {
  const deleteIds = id ?? selectedIds.value.join(",");
  if (!deleteIds) {
    ElMessage.warning("请勾选删除项");
    return;
  }

  try {
    await ElMessageBox.confirm("确认删除已选中的数据项吗？", "警告", {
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
    await NoticeAPI.deleteByIds(deleteIds);
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回，不改查询条件
    return;
  } finally {
    loading.value = false;
  }
  ElMessage.success("删除成功");
  handleResetQuery();
}

/**
 * 打开通知详情弹窗
 *
 * @param id 通知 ID
 */
async function openDetailDialog(id: string): Promise<void> {
  let detail: NoticeDetail;
  try {
    detail = await NoticeAPI.getDetail(id);
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回，不打开空详情
    return;
  }
  currentNotice.value = detail;
  detailDialog.visible = true;
}

/**
 * 关闭通知详情弹窗
 */
function closeDetailDialog(): void {
  detailDialog.visible = false;
}

onMounted(() => {
  handleQuery();
});
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */
.field-w100 {
  width: 100px;
}

/* 对话框头部工具行：圆形按钮横向排列 */
.dialog-toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
}

/* 公告富文本正文：基础排版，图片自适应 */
.notice-content {
  line-height: 1.7;
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;

  :deep(p) {
    margin: 0 0 8px;
  }

  :deep(img) {
    max-width: 100%;
    border-radius: var(--card-radius);
  }
}
</style>
