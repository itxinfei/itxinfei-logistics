<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="courier-toolbar">
        <div class="courier-toolbar__hint">
          渠道表决定电子面单走哪家快递：承运商编码（如 SF / YTO）按
          <code>xinfei.courier.routing</code> 映射到这里的渠道编码；月限额用满后扫描任务会自动停用渠道，需要时在这里重新启用。
        </div>
        <el-button type="primary" :loading="scanning" @click="handleScan">手动执行配额扫描</el-button>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无渠道，先执行建表种子脚本" />
          </template>
          <el-table-column prop="code" label="渠道编码" width="160" show-overflow-tooltip />
          <el-table-column prop="name" label="渠道名称" min-width="140" show-overflow-tooltip />
          <el-table-column label="实现" width="88" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.implemented ? 'success' : 'info'" effect="plain">
                {{ scope.row.implemented ? "已注册" : "未上线" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="scope">
              <el-switch
                :model-value="scope.row.enabled === 1"
                :loading="togglingId === scope.row.id"
                :disabled="!scope.row.implemented"
                @change="handleToggle(scope.row, $event as boolean)"
              />
            </template>
          </el-table-column>
          <el-table-column prop="priority" label="优先级" width="76" align="center" />
          <el-table-column label="本月用量" min-width="200">
            <template #default="scope">
              <div class="courier-usage">
                <span class="courier-usage__text" :class="{ 'courier-usage__text--muted': (scope.row.monthlyQuota ?? 0) <= 0 }">
                  {{ usageLabel(scope.row) }}
                </span>
                <el-progress
                  v-if="(scope.row.monthlyQuota ?? 0) > 0"
                  :percentage="usagePercent(scope.row)"
                  :stroke-width="8"
                  :color="usageColor(scope.row)"
                />
              </div>
            </template>
          </el-table-column>
          <el-table-column label="预警阈值" width="92" align="center">
            <template #default="scope">{{ thresholdText(scope.row) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="84" align="center">
            <template #default="scope">
              <el-button type="primary" link @click="openEdit(scope.row)">配置</el-button>
            </template>
          </el-table-column>
        </AppTable>
      </div>
    </el-card>

    <el-dialog v-model="editVisible" title="渠道配置" width="480px" :close-on-click-modal="false">
      <el-form ref="editFormRef" :model="editForm" :rules="editRules" label-width="110px">
        <el-form-item label="渠道编码">
          <span class="courier-readonly">{{ current?.code || "-" }}</span>
        </el-form-item>
        <el-form-item v-if="current?.credentialRef" label="凭据引用">
          <span class="courier-readonly">{{ current.credentialRef }}</span>
          <span class="courier-form-tip">对应配置项名，密钥值不在此展示</span>
        </el-form-item>
        <el-form-item label="渠道名称" prop="name">
          <el-input v-model="editForm.name" maxlength="64" show-word-limit placeholder="如 本地渲染 / 快递100" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="editForm.enabled" :active-value="1" :inactive-value="0" />
        </el-form-item>
        <el-form-item label="优先级" prop="priority">
          <el-input-number v-model="editForm.priority" :min="1" :max="999" controls-position="right" />
        </el-form-item>
        <el-form-item label="月限额" prop="monthlyQuota">
          <el-input-number v-model="editForm.monthlyQuota" :min="0" :max="99999999" controls-position="right" />
          <span class="courier-form-tip">填 0 表示不限量</span>
        </el-form-item>
        <el-form-item label="预警阈值" prop="alertThreshold">
          <el-input-number v-model="editForm.alertThreshold" :min="1" :max="100" controls-position="right" />
          <span class="courier-form-tip">用量达到该百分比时告警</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref, onMounted } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import CourierProviderAPI, {
  type CourierProviderRecord,
  type QuotaScanResult,
} from "@/api/courierProvider";

const loading = ref(false);
const loadError = ref(false);
const scanning = ref(false);
const saving = ref(false);
const togglingId = ref<string>("");
const list = ref<CourierProviderRecord[]>([]);

const editVisible = ref(false);
const current = ref<CourierProviderRecord | null>(null);
const editFormRef = ref<FormInstance>();
const editForm = reactive<{
  name: string;
  enabled: number;
  priority: number;
  monthlyQuota: number;
  alertThreshold: number;
}>({
  name: "",
  enabled: 1,
  priority: 10,
  monthlyQuota: 0,
  alertThreshold: 80,
});

const editRules: FormRules = {
  name: [{ required: true, message: "请填写渠道名称", trigger: "blur" }],
  priority: [{ required: true, message: "请填写优先级", trigger: "change" }],
  monthlyQuota: [{ required: true, message: "请填写月限额（0 表示不限）", trigger: "change" }],
  alertThreshold: [{ required: true, message: "请填写预警阈值", trigger: "change" }],
};

function usageLabel(row: CourierProviderRecord): string {
  const quota = row.monthlyQuota ?? 0;
  const used = row.usedQuota ?? 0;
  return quota > 0 ? `${used} / ${quota}` : `已用 ${used}，不限量`;
}

function thresholdText(row: CourierProviderRecord): string {
  const threshold = row.alertThreshold;
  return threshold == null ? "80%" : `${Number(threshold)}%`;
}

function usagePercent(row: CourierProviderRecord): number {
  const quota = row.monthlyQuota ?? 0;
  if (quota <= 0) return 0;
  const percent = Math.round(((row.usedQuota ?? 0) / quota) * 100);
  return Math.min(100, Math.max(0, percent));
}

function usageColor(row: CourierProviderRecord): string {
  const percent = usagePercent(row);
  const threshold = row.alertThreshold == null ? 80 : Number(row.alertThreshold);
  if (percent >= 100) return "var(--el-color-danger)";
  if (percent >= threshold) return "var(--el-color-warning)";
  return "var(--el-color-primary)";
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    list.value = (await CourierProviderAPI.list()) ?? [];
  } catch {
    // 失败由拦截器统一提示，这里只置错误态避免展示旧数据
    loadError.value = true;
    list.value = [];
  } finally {
    loading.value = false;
  }
}

async function handleToggle(row: CourierProviderRecord, enabled: boolean) {
  togglingId.value = row.id;
  try {
    await CourierProviderAPI.update({ id: row.id, enabled: enabled ? 1 : 0 });
    ElMessage.success(enabled ? `已启用 ${row.code}` : `已停用 ${row.code}`);
    await loadList();
  } catch {
    // 失败由拦截器提示，保持列表原状
  } finally {
    togglingId.value = "";
  }
}

function openEdit(row: CourierProviderRecord) {
  current.value = row;
  editForm.name = row.name || row.code;
  editForm.enabled = row.enabled ?? 1;
  editForm.priority = row.priority ?? 10;
  editForm.monthlyQuota = row.monthlyQuota ?? 0;
  editForm.alertThreshold = row.alertThreshold == null ? 80 : Number(row.alertThreshold);
  editVisible.value = true;
}

async function handleSave() {
  if (!current.value) return;
  try {
    await editFormRef.value?.validate();
  } catch {
    // 校验未通过，字段下方已有提示
    return;
  }
  saving.value = true;
  try {
    await CourierProviderAPI.update({
      id: current.value.id,
      name: editForm.name,
      enabled: editForm.enabled,
      priority: editForm.priority,
      monthlyQuota: editForm.monthlyQuota,
      alertThreshold: editForm.alertThreshold,
    });
    ElMessage.success("渠道配置已保存");
    editVisible.value = false;
    await loadList();
  } catch {
    // 失败由拦截器提示，保持弹窗供修正
  } finally {
    saving.value = false;
  }
}

async function handleScan() {
  scanning.value = true;
  try {
    const result: QuotaScanResult = await CourierProviderAPI.quotaScan();
    const alerts = result?.alerts ?? [];
    const summary = `本次扫描 ${result?.scanned ?? 0} 个计费渠道，告警 ${alerts.length} 条，自动停用 ${result?.disabled ?? 0} 个`;
    if (alerts.length > 0) {
      await ElMessageBox.alert(
        `${summary}\n\n${alerts.map((a) => `${a.code}：${a.message}`).join("\n")}`,
        "配额扫描结果",
        { type: "warning" }
      );
    } else {
      ElMessage.success(summary);
    }
    await loadList();
  } catch {
    // 失败由拦截器提示
  } finally {
    scanning.value = false;
  }
}

onMounted(loadList);
</script>

<style scoped>
.courier-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-4);
  margin-bottom: var(--space-4);
}
.courier-toolbar__hint {
  flex: 1 1 auto;
  min-width: 0;
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
  line-height: 1.6;
}
.courier-usage {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding-block: var(--space-1);
}
.courier-usage__text {
  color: var(--el-text-color-regular);
  font-size: var(--el-font-size-small);
  font-variant-numeric: tabular-nums;
  line-height: 1.4;
}
.courier-usage__text--muted {
  color: var(--el-text-color-secondary);
}
.courier-readonly {
  color: var(--el-text-color-regular);
}
.courier-form-tip {
  margin-left: var(--space-3);
  color: var(--el-text-color-secondary);
  font-size: var(--el-font-size-small);
}

@media (max-width: 767px) {
  .courier-toolbar {
    flex-direction: column;
    align-items: stretch;
  }
  .courier-toolbar > .el-button {
    width: 100%;
  }
}
</style>
