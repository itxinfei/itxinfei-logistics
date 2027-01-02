<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline>
        <el-form-item label="车牌" prop="truckId">
          <el-select
            v-model="query.truckId"
            placeholder="输入车牌搜索"
            clearable
            filterable
            remote
            :remote-method="searchTrucks"
            :loading="truckLoading"
          >
            <el-option v-for="t in truckOptions" :key="t.id" :value="t.id" :label="t.licensePlate" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型" prop="type">
          <el-select v-model="query.type" placeholder="全部" clearable>
            <el-option
              v-for="(label, value) in MAINTENANCE_TYPE_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="记录日期" prop="dateRange">
          <el-date-picker
            v-model="dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始"
            end-placeholder="结束"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <div class="page-toolbar">
        <el-button v-hasPerm="'base:maintenance:save'" type="primary" @click="openForm()">新增登记</el-button>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无数据" />
          </template>
          <el-table-column label="车牌" width="120" align="center">
            <template #default="scope">{{ scope.row.truckPlate || "-" }}</template>
          </el-table-column>
          <el-table-column label="类型" width="90" align="center">
            <template #default="scope">
              <el-tag :type="typeTagType(scope.row.type)" effect="plain">
                {{ MAINTENANCE_TYPE_LABELS[scope.row.type] ?? scope.row.type }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="item" label="项目" min-width="140" show-overflow-tooltip align="center"/>
          <el-table-column prop="recordDate" label="记录日期" width="120" align="center" />
          <el-table-column label="下次到期日" width="120" align="center">
            <template #default="scope">{{ scope.row.nextDate || "-" }}</template>
          </el-table-column>
          <el-table-column label="保险单号" width="160" align="center">
            <!-- CMP-03④：后端统一脱敏返回，仅保险记录有值 -->
            <template #default="scope">{{ scope.row.type === MaintenanceType.INSURANCE ? scope.row.policyNo || "-" : "-" }}</template>
          </el-table-column>
          <el-table-column prop="amount" label="金额(元)" width="110" align="center">
            <template #default="scope">{{ scope.row.amount ?? "-" }}</template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.remark || "-" }}</template>
          </el-table-column>
          <el-table-column label="操作" width="140" align="center">
            <template #default="scope">
              <el-button
                v-hasPerm="'base:maintenance:save'"
                type="primary"
                link
                @click="openForm(scope.row as TruckMaintenanceRecord)"
              >
                编辑
              </el-button>
              <el-button
                v-hasPerm="'base:maintenance:delete'"
                type="danger"
                link
                @click="handleRemove(scope.row as TruckMaintenanceRecord)"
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
          :page-sizes="[10, 20, 50, 100]"
          :total="total"
          background
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="loadList"
        />
      </div>
    </el-card>

    <!-- 新增/编辑登记 -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑登记' : '新增登记'" width="560px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="车辆" prop="truckId">
          <el-select
            v-model="form.truckId"
            placeholder="输入车牌搜索"
            filterable
            remote
            :remote-method="searchTrucks"
            :loading="truckLoading"
          >
            <el-option v-for="t in truckOptions" :key="t.id" :value="t.id" :label="t.licensePlate" />
          </el-select>
        </el-form-item>
        <el-form-item label="类型" prop="type">
          <el-select v-model="form.type" placeholder="请选择">
            <el-option
              v-for="(label, value) in MAINTENANCE_TYPE_LABELS"
              :key="value"
              :value="value"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="项目" prop="item">
          <el-input v-model="form.item" placeholder="如 二级保养 / 交强险 / 超速违章" />
        </el-form-item>
        <el-form-item label="记录日期" prop="recordDate">
          <el-date-picker v-model="form.recordDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="下次到期日" prop="nextDate">
          <el-date-picker v-model="form.nextDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item v-if="form.type === MaintenanceType.INSURANCE" label="保险单号" prop="policyNo">
          <el-input
            v-model="form.policyNo"
            placeholder="保险单号（列表展示为脱敏值）"
            maxlength="64"
          />
        </el-form-item>
        <el-form-item label="金额(元)" prop="amount">
          <el-input-number v-model="form.amount" :min="0" :precision="2" controls-position="right" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import TruckMaintenanceAPI, {
  MAINTENANCE_TYPE_LABELS,
  MaintenanceType,
  type TruckMaintenanceRecord,
} from "@/api/truck-maintenance";
import TruckAPI, { type TruckRecord } from "@/api/truck";

const loading = ref(false);
const loadError = ref(false);
const saving = ref(false);
const list = ref<TruckMaintenanceRecord[]>([]);
const total = ref(0);
const dateRange = ref<[string, string] | undefined>();
const query = reactive({
  page: 1,
  pageSize: 10,
  truckId: undefined as string | undefined,
  type: undefined as number | undefined,
});

const truckLoading = ref(false);
const truckOptions = ref<TruckRecord[]>([]);

const formVisible = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<Partial<TruckMaintenanceRecord>>({});

const rules: FormRules = {
  truckId: [{ required: true, message: "请选择车辆", trigger: "change" }],
  type: [{ required: true, message: "请选择类型", trigger: "change" }],
  item: [{ required: true, message: "请输入项目", trigger: "blur" }],
  recordDate: [{ required: true, message: "请选择记录日期", trigger: "change" }],
};

function typeTagType(type: number): "primary" | "success" | "warning" {
  if (type === MaintenanceType.INSURANCE) return "success";
  if (type === MaintenanceType.VIOLATION) return "warning";
  return "primary";
}

async function searchTrucks(keyword: string) {
  if (!keyword) {
    truckOptions.value = [];
    return;
  }
  truckLoading.value = true;
  try {
    const res = await TruckAPI.page({ page: 1, pageSize: 20, licensePlate: keyword });
    truckOptions.value = res?.items ?? [];
  } catch {
    truckOptions.value = [];
  } finally {
    truckLoading.value = false;
  }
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
    const res = await TruckMaintenanceAPI.page({
      ...query,
      startDate: dateRange.value?.[0],
      endDate: dateRange.value?.[1],
    });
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
  query.truckId = undefined;
  query.type = undefined;
  dateRange.value = undefined;
  handleSearch();
}

function openForm(row?: TruckMaintenanceRecord) {
  Object.assign(form, row ?? { type: MaintenanceType.REPAIR });
  if (row?.truckId) {
    truckOptions.value = [{ id: row.truckId, licensePlate: row.truckPlate } as TruckRecord];
  }
  formVisible.value = true;
}

async function handleSave() {
  try {
    await formRef.value?.validate();
  } catch {
    // 校验未通过：错误已在字段下方展示，直接返回
    return;
  }
  saving.value = true;
  try {
    // CMP-03④：列表返回的保险单号是脱敏值（含 •），编辑不改动时剔除该字段，
    // 后端 updateById 只更新非 null 字段，避免掩码覆盖库内明文
    const payload: Partial<TruckMaintenanceRecord> = { ...form };
    if (payload.policyNo?.includes("•")) {
      delete payload.policyNo;
    }
    if (payload.type !== MaintenanceType.INSURANCE) {
      delete payload.policyNo;
    }
    if (form.id) {
      await TruckMaintenanceAPI.update(form.id, payload);
    } else {
      await TruckMaintenanceAPI.save(payload);
    }
    ElMessage.success("保存成功");
    formVisible.value = false;
    loadList();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

async function handleRemove(row: TruckMaintenanceRecord) {
  try {
    await ElMessageBox.confirm(`确认删除「${row.item}」这条登记记录？`, "删除确认", { type: "warning" });
  } catch {
    return; // 用户取消
  }
  try {
    await TruckMaintenanceAPI.remove(row.id);
  } catch {
    return; // 失败提示由请求拦截器统一弹出
  }
  ElMessage.success("删除成功");
  loadList();
}

onMounted(loadList);
</script>
