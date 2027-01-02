<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline>
        <el-form-item label="来源" prop="sourceType">
          <el-select v-model="query.sourceType" placeholder="全部" clearable>
            <el-option
              v-for="(label, value) in REMINDER_SOURCE_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="证照类型" prop="licenseType">
          <el-select v-model="query.licenseType" placeholder="全部" clearable>
            <el-option v-for="item in LICENSE_TYPES" :key="item" :value="item" :label="item" />
          </el-select>
        </el-form-item>
        <el-form-item label="剩余天数" prop="level">
          <el-select v-model="query.level" placeholder="全部" clearable>
            <el-option
              v-for="(label, value) in REMINDER_LEVEL_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="query.status" placeholder="全部" clearable>
            <el-option
              v-for="(label, value) in REMINDER_STATUS_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column label="来源" width="80" align="center">
            <template #default="scope">
              <el-tag :type="sourceTagType(scope.row.sourceType)" effect="plain">
                {{ REMINDER_SOURCE_LABELS[scope.row.sourceType] ?? scope.row.sourceType }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="licenseType" label="证照类型" min-width="106" show-overflow-tooltip align="center"/>
          <el-table-column label="车辆/司机/承运商" min-width="140" show-overflow-tooltip align="center">
            <template #default="scope">{{ ownerText(scope.row) }}</template>
          </el-table-column>
          <el-table-column prop="dueDate" label="到期日" width="115" align="center" />
          <el-table-column label="剩余天数" width="107" align="center">
            <template #default="scope">
              <span :class="{ 'license-reminder-overdue': scope.row.remainingDays < 0 }">
                {{ remainingText(scope.row) }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="预警档位" width="98" align="center">
            <template #default="scope">
              <el-tag :type="levelTagType(scope.row.level)" effect="plain">
                {{ REMINDER_LEVEL_LABELS[scope.row.level] ?? scope.row.level }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="98" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ REMINDER_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="remindTime" label="最近提醒时间" width="162" align="center">
            <template #default="scope">{{ scope.row.remindTime || "-" }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'base:license-reminder:deal'"
                type="primary"
                link
                :disabled="scope.row.status === ReminderStatus.HANDLED"
                @click="openDeal(scope.row as LicenseReminderRecord)"
              >
                处理
              </el-button>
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

    <!-- 处理提醒：登记新到期日（换证）或仅标记已处理 -->
    <el-dialog v-model="dealVisible" title="处理证照到期提醒" width="520px" append-to-body>
      <el-descriptions v-if="current" :column="2" border size="small">
        <el-descriptions-item label="来源">
          {{ REMINDER_SOURCE_LABELS[current.sourceType] ?? current.sourceType }}
        </el-descriptions-item>
        <el-descriptions-item label="证照类型">{{ current.licenseType }}</el-descriptions-item>
        <el-descriptions-item label="车辆/司机/承运商">{{ ownerText(current) }}</el-descriptions-item>
        <el-descriptions-item label="原到期日">{{ current.dueDate }}</el-descriptions-item>
        <el-descriptions-item label="备注" :span="2">{{ current.handleRemark || "-" }}</el-descriptions-item>
      </el-descriptions>

      <el-form ref="dealFormRef" :model="dealForm" :rules="dealRules" label-width="100px" class="deal-form">
        <el-form-item label="新到期日" prop="newDueDate">
          <el-date-picker
            v-model="dealForm.newDueDate"
            type="date"
            value-format="YYYY-MM-DD"
            placeholder="换证后登记，留空则仅标记已处理"
          />
        </el-form-item>
        <el-form-item label="处理备注" prop="remark">
          <el-input v-model="dealForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dealVisible = false">取消</el-button>
        <el-button type="primary" :loading="dealing" @click="handleDealConfirm">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import LicenseReminderAPI, {
  LICENSE_TYPES,
  REMINDER_LEVEL_LABELS,
  REMINDER_SOURCE_LABELS,
  REMINDER_STATUS_LABELS,
  ReminderLevel,
  ReminderSource,
  ReminderStatus,
  type LicenseReminderRecord,
} from "@/api/license-reminder";

const loading = ref(false);
const loadError = ref(false);
const list = ref<LicenseReminderRecord[]>([]);
const total = ref(0);
const query = reactive({
  page: 1,
  pageSize: 10,
  sourceType: undefined as number | undefined,
  licenseType: undefined as string | undefined,
  level: undefined as number | undefined,
  status: undefined as number | undefined,
});

const dealVisible = ref(false);
const dealing = ref(false);
const current = ref<LicenseReminderRecord | null>(null);
const dealFormRef = ref<FormInstance>();
const dealForm = reactive<{ newDueDate: string | undefined; remark: string }>({
  newDueDate: undefined,
  remark: "",
});

const dealRules: FormRules = {
  newDueDate: [
    {
      validator: (_rule, value, callback) => {
        if (value && !/^\d{4}-\d{2}-\d{2}$/.test(value)) {
          callback(new Error("日期格式应为 yyyy-MM-dd"));
          return;
        }
        callback();
      },
      trigger: "change",
    },
  ],
};

/** 来源标签配色：车辆证件主色，司机中性，维保/保险/承运商（CMP-03、CAP-01）用警示色区分 */
function sourceTagType(sourceType: number): "primary" | "info" | "warning" {
  if (sourceType === ReminderSource.VEHICLE) return "primary";
  if (
    sourceType === ReminderSource.MAINTENANCE ||
    sourceType === ReminderSource.INSURANCE ||
    sourceType === ReminderSource.CARRIER
  ) {
    return "warning";
  }
  return "info";
}

function ownerText(row: LicenseReminderRecord): string {
  if (row.ownerName) return row.ownerName;
  if (row.sourceType === ReminderSource.DRIVER) return `司机 ${row.ownerId}`;
  if (row.sourceType === ReminderSource.CARRIER) return `承运商 ${row.ownerId}`;
  // 车辆证件/维保/保险的 ownerId 均为车辆 id
  return `车辆 ${row.ownerId}`;
}

function remainingText(row: LicenseReminderRecord): string {
  if (row.remainingDays == null) return "-";
  return row.remainingDays < 0 ? `已过期 ${-row.remainingDays} 天` : `${row.remainingDays} 天`;
}

function levelTagType(level: number): "danger" | "warning" | "primary" | "info" {
  if (level === ReminderLevel.EXPIRED) return "danger";
  if (level === ReminderLevel.D7) return "warning";
  if (level === ReminderLevel.D15) return "primary";
  return "info";
}

function statusTagType(status: number): "warning" | "primary" | "success" {
  if (status === ReminderStatus.HANDLED) return "success";
  if (status === ReminderStatus.REMINDED) return "primary";
  return "warning";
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
    const res = await LicenseReminderAPI.page({ ...query });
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
  query.page = 1;
  loadList();
}

function handleReset() {
  query.sourceType = undefined;
  query.licenseType = undefined;
  query.level = undefined;
  query.status = undefined;
  handleSearch();
}

function openDeal(row: LicenseReminderRecord) {
  current.value = row;
  dealForm.newDueDate = undefined;
  dealForm.remark = "";
  dealVisible.value = true;
}

async function handleDealConfirm() {
  try {
    await dealFormRef.value?.validate();
  } catch {
    // 校验未通过：错误已在字段下方展示，直接返回
    return;
  }
  if (!current.value) return;
  dealing.value = true;
  try {
    await LicenseReminderAPI.deal(current.value.id, {
      newDueDate: dealForm.newDueDate || undefined,
      remark: dealForm.remark || undefined,
    });
    ElMessage.success("处理成功");
    dealVisible.value = false;
    loadList();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    dealing.value = false;
  }
}

onMounted(loadList);
</script>

<style scoped>
.license-reminder-overdue {
  color: var(--el-color-danger);
}
.deal-form {
  margin-top: var(--space-4);
}
</style>
