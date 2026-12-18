<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-alert
        class="tpl-hint"
        type="info"
        :closable="false"
        show-icon
        title="短信、站内通知、面单的文案都在这里维护，保存后 15 秒内生效（本实例立即生效），不用改代码、不用重启。模板停用或删除时业务侧自动回落内置文案，不会漏发。"
      />

      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="关键词">
              <el-input
                v-model="query.keyword"
                class="toolbar-input"
                placeholder="模板编码 / 名称 / 正文"
                clearable
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="场景">
              <el-select v-model="query.scene" class="toolbar-select" clearable placeholder="全部">
                <el-option label="短信" value="sms" />
                <el-option label="站内通知" value="notice" />
                <el-option label="面单" value="print" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="handleSearch">搜索</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'sys:message-template:save'" type="primary" :icon="Plus" @click="openForm()">
            新增模板
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无模板，可点击右上角新增" />
          </template>
          <el-table-column prop="tplCode" label="模板编码" width="170" show-overflow-tooltip align="center"/>
          <el-table-column label="名称 / 场景" width="150" align="center">
            <template #default="scope">
              <div class="cell-title">{{ (scope.row as MessageTemplateSummary).tplName }}</div>
              <div class="cell-sub">{{ sceneLabel((scope.row as MessageTemplateSummary).tplScene) }}</div>
            </template>
          </el-table-column>
          <el-table-column label="正文摘要" min-width="240" show-overflow-tooltip align="center">
            <template #default="scope">
              {{ (scope.row as MessageTemplateSummary).preview || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.status === CommonStatus.ENABLED ? 'success' : 'info'" effect="plain">
                {{ scope.row.status === CommonStatus.ENABLED ? "启用" : "停用" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="更新时间" width="150" align="center">
            <template #default="scope">{{ formatTime((scope.row as MessageTemplateSummary).updateTime) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'sys:message-template:detail'"
                link
                type="primary"
                @click="openForm(scope.row as MessageTemplateSummary)"
              >
                编辑
              </el-button>
              <el-button
                v-hasPerm="'sys:message-template:delete'"
                link
                type="danger"
                @click="handleDelete(scope.row as MessageTemplateSummary)"
              >
                删除
              </el-button>
            </template>
          </el-table-column>
        </AppTable>
      </div>

      <div class="page-pagination">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.pageSize"
          :page-sizes="[10, 20, 50]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <el-dialog
      v-model="formVisible"
      :title="form.id ? '编辑模板' : '新增模板'"
      width="900px"
      top="6vh"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px" @submit.prevent>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="模板编码" prop="tplCode">
              <el-input v-model="form.tplCode" maxlength="64" placeholder="如 order.signed" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="模板名称" prop="tplName">
              <el-input v-model="form.tplName" maxlength="100" placeholder="如 签收通知" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="场景">
              <el-select v-model="form.tplScene" class="full-width">
                <el-option label="短信" value="sms" />
                <el-option label="站内通知" value="notice" />
                <el-option label="面单" value="print" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="16">
          <el-col :span="8">
            <el-form-item label="状态">
              <el-radio-group v-model="form.status">
                <el-radio :value="1">启用</el-radio>
                <el-radio :value="0">停用</el-radio>
              </el-radio-group>
            </el-form-item>
          </el-col>
          <el-col :span="16">
            <el-form-item label="可用变量">
              <el-input v-model="form.variables" maxlength="500" placeholder="如 orderNo=运单号, eta=预计送达" />
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="模板正文" prop="content">
          <el-input
            v-model="form.content"
            type="textarea"
            class="tpl-editor"
            :autosize="{ minRows: 6, maxRows: 12 }"
            placeholder="用 ${变量名} 占位，例如：您的快件（${orderNo}）已发车，预计${eta}送达。"
            spellcheck="false"
          />
          <div class="form-tip">变量写 ${orderNo} 这种形式；缺失的变量按空串发送，不会把占位符发给客户。</div>
        </el-form-item>
        <el-form-item label="效果预览">
          <div class="preview-box">
            <div class="preview-box__text">{{ previewText || "点击右侧「刷新预览」查看渲染效果" }}</div>
            <div class="preview-box__actions">
              <el-button size="small" :loading="previewing" @click="handlePreview">刷新预览</el-button>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSubmit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { Plus } from "@element-plus/icons-vue";
import MessageTemplateAPI, {
  MESSAGE_TEMPLATE_SCENE_LABEL,
  MessageTemplateScene,
  type MessageTemplateDetail,
  type MessageTemplateSummary,
} from "@/api/message-template";
import { CommonStatus } from "@/enums";

defineOptions({ name: "MessageTemplate" });

/** 预览用示例变量：覆盖当前所有内置模板的占位 */
const SAMPLE_VARS: Record<string, string> = {
  orderNo: "XFY202612100001",
  receiverName: "张三",
  senderName: "李四",
  courierName: "王师傅",
  customerName: "张三",
  signer: "张三",
  eta: "12-11 18:00",
  reason: "收件人拒收",
};

const loading = ref(false);
const loadError = ref(false);
const list = ref<MessageTemplateSummary[]>([]);
const total = ref(0);
const query = reactive({ page: 1, pageSize: 10, keyword: "", scene: "" });

const saving = ref(false);
const previewing = ref(false);
const previewText = ref("");
const formVisible = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<MessageTemplateDetail>({
  tplCode: "",
  tplName: "",
  tplScene: MessageTemplateScene.SMS,
  content: "",
  variables: "",
  status: 1,
});

const rules: FormRules = {
  tplCode: [{ required: true, message: "请输入模板编码", trigger: "blur" }],
  tplName: [{ required: true, message: "请输入模板名称", trigger: "blur" }],
  content: [{ required: true, message: "请输入模板正文", trigger: "blur" }],
};

function sceneLabel(scene?: string): string {
  return (scene && MESSAGE_TEMPLATE_SCENE_LABEL[scene]) || scene || "-";
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await MessageTemplateAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      keyword: query.keyword || undefined,
      scene: query.scene || undefined,
    });
    list.value = res?.records ?? [];
    total.value = Number(res?.total ?? 0);
  } catch {
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.page = 1;
  loadList();
}

function handleReset() {
  query.page = 1;
  query.pageSize = 10;
  query.keyword = "";
  query.scene = "";
  loadList();
}

async function openForm(row?: MessageTemplateSummary) {
  Object.assign(form, {
    id: undefined,
    tplCode: "",
    tplName: "",
    tplScene: MessageTemplateScene.SMS,
    title: "",
    content: "",
    variables: "",
    status: 1,
    remark: "",
  });
  previewText.value = "";
  formVisible.value = true;
  formRef.value?.clearValidate();
  if (!row) return;
  try {
    const detail = await MessageTemplateAPI.detail(row.id);
    Object.assign(form, detail, { id: row.id, status: detail?.status ?? 1 });
    handlePreview();
  } catch {
    // 失败由请求拦截器统一提示，此处仅关闭弹窗，避免展示残缺表单
    formVisible.value = false;
  }
}

async function handlePreview() {
  if (!form.content) {
    previewText.value = "";
    return;
  }
  previewing.value = true;
  try {
    previewText.value = await MessageTemplateAPI.preview(form.content, SAMPLE_VARS);
  } catch {
    previewText.value = "预览失败，请检查模板正文";
  } finally {
    previewing.value = false;
  }
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await MessageTemplateAPI.save({ ...form });
  } catch {
    // 失败由请求拦截器统一提示，保持弹窗与填写内容供重试
    return;
  } finally {
    saving.value = false;
  }
  ElMessage.success("已保存，新文案立即生效");
  formVisible.value = false;
  loadList();
}

async function handleDelete(row: MessageTemplateSummary) {
  try {
    await ElMessageBox.confirm(
      `确认删除模板「${row.tplName}（${row.tplCode}）」？删除后该类通知会回落内置文案，不会中断发送。`,
      "删除确认",
      { type: "warning" },
    );
  } catch {
    // 用户取消，静默返回
    return;
  }

  try {
    await MessageTemplateAPI.remove(row.id);
  } catch {
    // 失败由请求拦截器统一提示，此处静默返回
    return;
  }
  ElMessage.success("已删除");
  loadList();
}

onMounted(loadList);
</script>

<style scoped lang="scss">
.tpl-hint {
  margin-bottom: var(--space-4);
}

.toolbar-input {
  width: 220px;
}

.toolbar-select {
  width: 140px;
}

.full-width {
  width: 100%;
}

.cell-title {
  font-size: var(--font-body);
  line-height: 1.4;
  color: var(--text-title);
}

.cell-sub {
  font-size: var(--font-tip);
  line-height: 1.4;
  color: var(--text-caption);
}

.tpl-editor :deep(textarea) {
  font-family: var(--font-num);
  font-size: var(--font-aux);
  line-height: 1.6;
  tab-size: 2;
}

.form-tip {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  line-height: 1.5;
  color: var(--text-caption);
}

.preview-box {
  display: flex;
  gap: var(--space-3);
  align-items: flex-start;
  width: 100%;
  padding: var(--space-2) var(--space-3);
  background: var(--surface-page);
  border-radius: var(--radius-sm);
}

.preview-box__text {
  flex: 1 1 0;
  min-width: 0;
  font-size: var(--font-aux);
  line-height: 1.6;
  color: var(--text-body);
  word-break: break-all;
}

.preview-box__actions {
  flex: none;
}
</style>