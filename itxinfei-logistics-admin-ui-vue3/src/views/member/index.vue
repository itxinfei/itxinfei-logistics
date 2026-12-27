<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 + 新增 -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent>
            <el-form-item label="手机号" prop="phone">
              <el-input
                v-model="query.phone"
                placeholder="按手机号模糊查询"
                clearable
                class="field-w200"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w120">
                <el-option label="正常" :value="MemberStatus.ENABLED" />
                <el-option label="禁用" :value="MemberStatus.DISABLED" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'member:create'" type="primary" :icon="Plus" @click="openCreate">新增会员</el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column prop="phone" label="手机号" min-width="140" show-overflow-tooltip align="center"/>
          <el-table-column label="姓名" min-width="120" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.name || "-" }}</template>
          </el-table-column>
          <el-table-column label="身份证号" min-width="180" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.idCardNo || "-" }}</template>
          </el-table-column>
          <el-table-column label="实名认证" min-width="100" align="center">
            <template #default="scope">
              <el-tag :type="verifyTagType(scope.row.idCardNoVerify)" size="small">
                {{ verifyText(scope.row.idCardNoVerify) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" min-width="90" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.status === MemberStatus.ENABLED ? 'success' : 'danger'" size="small">
                {{ scope.row.status === MemberStatus.ENABLED ? "正常" : "禁用" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center">
            <template #default="scope">
              <!-- 行内收敛为「1 主操作 + 更多」：编辑最常用，其余收进下拉不丢能力 -->
              <el-button v-hasPerm="'member:update'" type="primary" link size="small" @click="openEdit(scope.row as MemberRecord)">编辑</el-button>
              <el-dropdown
                trigger="click"
                @command="(command: string) => onRowCommand(command, scope.row as MemberRecord)"
              >
                <el-button type="primary" link size="small" @click.stop>
                  更多<el-icon class="row-more__icon"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="hasPerm(['member:reveal'])" command="reveal">明文</el-dropdown-item>
                    <el-dropdown-item
                      v-if="hasPerm(['member:update']) && scope.row.status === MemberStatus.ENABLED"
                      command="disable"
                    >
                      禁用
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="hasPerm(['member:update']) && scope.row.status !== MemberStatus.ENABLED"
                      command="enable"
                    >
                      启用
                    </el-dropdown-item>
                    <el-dropdown-item v-if="hasPerm(['member:delete'])" command="delete" divided>
                      删除
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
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

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="formVisible" :title="formTitle" width="520px" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px" @submit.prevent>
        <el-form-item label="手机号" prop="phone">
          <el-input
            v-model="form.phone"
            placeholder="请输入 11 位手机号"
            maxlength="11"
            :disabled="!!editingId"
          />
          <div v-if="editingId" class="member-form__hint">手机号为登录账号，建档后不可修改</div>
        </el-form-item>
        <el-form-item label="姓名" prop="name">
          <el-input v-model="form.name" placeholder="选填" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item label="身份证号" prop="idCardNo">
          <el-input v-model="form.idCardNo" placeholder="选填" maxlength="18" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="formVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSubmit">保存</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from "vue";
import { Plus, ArrowDown } from "@element-plus/icons-vue";
import type { FormInstance, FormRules } from "element-plus";
import MemberAPI, { MemberStatus, IdCardVerifyStatus, type MemberRecord, type MemberPageQuery } from "@/api/member";
import { hasPerm } from "@/utils/auth";

/** 实名认证状态文案（后端 idCardVerify：0未验证 1通过 2未通过） */
function verifyText(status?: number): string {
  if (status === IdCardVerifyStatus.VERIFIED) {
    return "已认证";
  }
  if (status === IdCardVerifyStatus.REJECTED) {
    return "认证未通过";
  }
  return "未认证";
}

function verifyTagType(status?: number): "success" | "danger" | "info" {
  if (status === IdCardVerifyStatus.VERIFIED) {
    return "success";
  }
  if (status === IdCardVerifyStatus.REJECTED) {
    return "danger";
  }
  return "info";
}

/** 查询与列表状态 */
const loading = ref(false);
const loadError = ref(false);
const list = ref<MemberRecord[]>([]);
const total = ref(0);
const query = ref<MemberPageQuery>({ page: 1, pageSize: 10 });

/** 组装查询参数：剔除空字符串/空值，仅提交有效过滤条件 */
function buildParams(): MemberPageQuery {
  const { page, pageSize, ...filters } = query.value;
  const params: MemberPageQuery = { page, pageSize };
  Object.entries(filters).forEach(([key, value]) => {
    if (value !== "" && value !== null && value !== undefined) {
      (params as unknown as Record<string, unknown>)[key] = value;
    }
  });
  return params;
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await MemberAPI.page(buildParams());
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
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

/** 新增/编辑弹窗 */
const formVisible = ref(false);
const saving = ref(false);
const editingId = ref<string>();
const formRef = ref<FormInstance>();

const createDefaultForm = (): MemberRecord => ({
  phone: "",
  name: "",
  idCardNo: "",
});
const form = reactive<MemberRecord>(createDefaultForm());

const rules: FormRules<MemberRecord> = {
  phone: [
    { required: true, message: "请输入手机号", trigger: "blur" },
    { pattern: /^1\d{10}$/, message: "请输入正确的 11 位手机号", trigger: "blur" },
  ],
  idCardNo: [{ pattern: /(^$)|(^\d{17}[\dXx]$)/, message: "身份证号格式不正确", trigger: "blur" }],
};

const formTitle = computed(() => (editingId.value ? "编辑会员" : "新增会员"));

function openCreate() {
  editingId.value = undefined;
  Object.assign(form, createDefaultForm());
  formVisible.value = true;
}

/**
 * 行内「更多」下拉的命令分发
 *
 * @param command 命令名
 * @param row 当前会员行
 */
function onRowCommand(command: string, row: MemberRecord): void {
  switch (command) {
    case "reveal":
      void handleRevealIdCard(row);
      break;
    case "disable":
      void handleDisable(row);
      break;
    case "enable":
      void handleEnable(row);
      break;
    case "delete":
      void handleDelete(row);
      break;
    default:
      break;
  }
}

/** 查看身份证明文（敏感操作，后端独立权限+审计） */
async function handleRevealIdCard(row: MemberRecord) {
  if (!row.id) return;
  try {
    const plain = await MemberAPI.getPlaintext(row.id);
    await ElMessageBox.alert(`身份证号：${plain.idCardNo || "-"}`, "证件明文", { confirmButtonText: "关闭" });
  } catch {
    // 接口失败或用户关闭提示框：不再向下执行，避免未捕获 rejection
    return;
  }
}

async function openEdit(row: MemberRecord) {
  if (!row.id) return;
  try {
    const detail = await MemberAPI.getDetail(row.id);
    editingId.value = row.id;
    Object.assign(form, createDefaultForm(), detail);
    formVisible.value = true;
  } catch {
    // 加载失败提示由请求拦截器统一弹出
    return;
  }
}

/** 提交体只取表单字段，避免 id/status 等回显字段透传到后端 */
function buildPayload(): MemberRecord {
  return {
    phone: form.phone.trim(),
    name: form.name?.trim() || undefined,
    idCardNo: form.idCardNo?.trim() || undefined,
  };
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) {
    return;
  }
  saving.value = true;
  try {
    if (editingId.value) {
      await MemberAPI.update(editingId.value, buildPayload());
      ElMessage.success("更新成功");
    } else {
      await MemberAPI.save(buildPayload());
      ElMessage.success("新增成功");
    }
    formVisible.value = false;
    loadList();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

function resetForm() {
  formRef.value?.resetFields();
  Object.assign(form, createDefaultForm());
  editingId.value = undefined;
}

async function handleDisable(row: MemberRecord) {
  try {
    await ElMessageBox.confirm(
      `确认禁用会员「${row.name || row.phone}」？禁用后该账号将无法在客户端下单及预估价，历史订单不受影响，可随时重新启用。`,
      "禁用确认",
      { type: "warning", confirmButtonText: "禁用", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  try {
    await MemberAPI.disable(row.id!);
    ElMessage.success("已禁用");
    // 筛选"正常"状态时，禁用后记录会从结果消失；末页仅剩一条则回退一页，避免停在空页
    if (query.value.status === MemberStatus.ENABLED && list.value.length === 1 && query.value.page > 1) {
      query.value.page -= 1;
    }
    loadList();
  } catch {
    // 失败由拦截器统一提示，列表保持原状
  }
}

async function handleEnable(row: MemberRecord) {
  try {
    await ElMessageBox.confirm(`确认重新启用会员「${row.name || row.phone}」？启用后将恢复下单资格。`, "启用确认", {
      type: "info",
      confirmButtonText: "启用",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  try {
    await MemberAPI.enable(row.id!);
    ElMessage.success("已启用");
    loadList();
  } catch {
    // 失败由拦截器统一提示，列表保持原状
  }
}

async function handleDelete(row: MemberRecord) {
  try {
    await ElMessageBox.confirm(
      `确认删除会员「${row.name || row.phone}」？删除为逻辑删除，列表不再展示，操作不可恢复。`,
      "删除确认",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  try {
    await MemberAPI.remove(row.id!);
    ElMessage.success("已删除");
    // 末页仅剩一条时回退一页，避免停在空页
    if (list.value.length === 1 && query.value.page > 1) {
      query.value.page -= 1;
    }
    loadList();
  } catch {
    // 失败由拦截器统一提示，列表保持原状
  }
}

onMounted(() => {
  loadList();
});
</script>

<style scoped lang="scss">
/* 「更多」下拉的箭头，与文字留一点呼吸 */
.row-more__icon {
  margin-left: var(--space-1);
  font-size: var(--font-tip);
}

/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

.member-form__hint {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}
</style>
