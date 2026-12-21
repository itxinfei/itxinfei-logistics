<template>
  <el-card class="page-content" shadow="never">
    <!-- 查询条件 + 新增 -->
    <div class="page-toolbar">
      <div class="page-toolbar__left">
        <el-form :model="query" inline @submit.prevent>
          <el-form-item label="所属线路" prop="transportLineId">
            <el-select v-model="query.transportLineId" placeholder="全部线路" clearable filterable class="w-56">
              <el-option v-for="item in lineOptions" :key="item.id" :value="item.id" :label="item.name" />
            </el-select>
          </el-form-item>
          <el-form-item label="车次名称" prop="name">
            <el-input v-model="query.name" placeholder="车次名称" clearable @keyup.enter="handleSearch" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="handleSearch">查询</el-button>
            <el-button @click="handleReset">重置</el-button>
          </el-form-item>
        </el-form>
      </div>
      <div class="page-toolbar__right">
        <el-button v-hasPerm="'transport-trips:create'" type="primary" :icon="Plus" @click="openCreate">新增车次</el-button>
      </div>
    </div>

    <div class="page-table-wrapper">
      <AppTable v-loading="loading" :data="pagedList" class="page-table" border>
        <el-table-column prop="name" label="车次名称" min-width="140" show-overflow-tooltip align="center"/>
        <el-table-column label="所属线路" min-width="140" show-overflow-tooltip align="center">
          <template #default="scope">{{ scope.row.transportLine?.name || "-" }}</template>
        </el-table-column>
        <el-table-column label="发车时间" width="90" align="center">
          <template #default="scope">{{ scope.row.departureTime || "-" }}</template>
        </el-table-column>
        <el-table-column label="周期" width="80" align="center">
          <template #default="scope">{{ scope.row.periodName || "-" }}</template>
        </el-table-column>
        <el-table-column label="车辆 / 司机" min-width="200" show-overflow-tooltip align="center">
          <template #default="scope">{{ driverSummary(scope.row) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="180" align="center">
          <template #default="scope">
            <div class="table-actions">
              <el-button
                v-hasPerm="'transport-trips:detail'"
                type="primary"
                link
                size="small"
                @click="openDetail(scope.row as TransportTripsRecord)"
              >
                详情
              </el-button>
              <el-button
                v-hasPerm="'transport-trips:update'"
                type="primary"
                link
                size="small"
                @click="openEdit(scope.row as TransportTripsRecord)"
              >
                编辑
              </el-button>
              <el-button
                v-hasPerm="'transport-trips:create'"
                type="primary"
                link
                size="small"
                @click="openBind(scope.row as TransportTripsRecord)"
              >
                安排车司
              </el-button>
              <el-button
                v-hasPerm="'transport-trips:delete'"
                type="danger"
                link
                size="small"
                @click="handleDelete(scope.row as TransportTripsRecord)"
              >
                删除
              </el-button>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty v-if="loadError" description="加载失败">
            <el-button type="primary" @click="loadList">重试</el-button>
          </el-empty>
          <el-empty v-else description="暂无数据" />
        </template>
      </AppTable>
    </div>

    <div class="page-pagination">
      <el-pagination
        v-model:current-page="query.page"
        v-model:page-size="query.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        :total="filteredList.length"
        background
        layout="total, sizes, prev, pager, next, jumper"
        @size-change="handleSizeChange"
        @current-change="handlePageChange"
      />
    </div>

    <!-- 新增/编辑弹窗 -->
    <el-dialog v-model="formVisible" :title="formTitle" width="520px" @closed="resetForm">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px" @submit.prevent>
        <el-form-item label="车次名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入车次名称" maxlength="64" />
        </el-form-item>
        <el-form-item label="所属线路" prop="transportLineId">
          <el-select v-model="form.transportLineId" placeholder="请选择所属线路" filterable class="w-full">
            <el-option v-for="item in lineOptions" :key="item.id" :value="item.id" :label="item.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="发车时间" prop="departureTime">
          <el-time-select
            v-model="form.departureTime"
            start="00:00"
            end="23:30"
            step="00:30"
            placeholder="选填，HH:mm"
            class="w-full"
          />
        </el-form-item>
        <el-form-item label="周期" prop="period">
          <el-select v-model="form.period" placeholder="请选择周期" class="w-full">
            <el-option v-for="item in PERIOD_OPTIONS" :key="item.value" :value="item.value" :label="item.label" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="formVisible = false">取消</el-button>
          <el-button type="primary" :loading="saving" @click="handleSubmit">保存</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 安排车辆/司机（整单覆盖） -->
    <el-dialog v-model="bindVisible" title="安排车辆 / 司机" width="720px" @closed="resetBind">
      <el-alert type="warning" :closable="false" show-icon title="保存后按当前表格内容整单覆盖该车次已有绑定" />
      <div class="page-toolbar">
        <el-button type="primary" plain :icon="Plus" @click="addBindRow">添加一行</el-button>
        <span class="page-text-sub">车辆与司机各自选填；空白行不提交</span>
      </div>
      <AppTable :data="bindRows" border>
        <el-table-column label="车辆" min-width="220" align="center">
          <template #default="scope">
            <el-select v-model="scope.row.truckId" placeholder="选择车辆" clearable filterable class="w-full">
              <el-option
                v-for="item in truckOptions"
                :key="item.id"
                :value="item.id"
                :label="truckLabel(item)"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="司机" min-width="200" align="center">
          <template #default="scope">
            <el-select v-model="scope.row.driverUserId" placeholder="选择司机" clearable filterable class="w-full">
              <el-option
                v-for="item in driverOptions"
                :key="item.userId"
                :value="item.userId"
                :label="driverLabel(item)"
              />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
            <el-button type="danger" link size="small" @click="removeBindRow(scope.$index)">移除</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <el-empty description="暂无绑定，点击「添加一行」" :image-size="50" />
        </template>
      </AppTable>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="bindVisible = false">取消</el-button>
          <el-button type="primary" :loading="bindSaving" @click="handleBindSubmit">保存</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 车次详情 -->
    <el-drawer v-model="detailVisible" title="车次详情" size="560px">
      <div v-loading="detailLoading" class="trips-detail">
        <el-result v-if="detailError" icon="error" title="详情加载失败" sub-title="请检查网络后重试">
          <template #extra>
            <el-button type="primary" @click="reloadDetail">重新加载</el-button>
          </template>
        </el-result>
        <template v-else-if="detail">
          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="车次名称">{{ detail.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="所属线路">{{ detail.transportLine?.name || "-" }}</el-descriptions-item>
            <el-descriptions-item label="发车时间">{{ detail.departureTime || "-" }}</el-descriptions-item>
            <el-descriptions-item label="周期">{{ detail.periodName || "-" }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="车辆 / 司机" :column="1" border class="trips-detail__block">
            <el-descriptions-item>
              <AppTable :data="detail.truckDrivers ?? []" border>
                <el-table-column label="车辆" min-width="160" align="center">
                  <template #default="scope">
                    {{ scope.row.truck?.licensePlate ? truckLabel(scope.row.truck) : "-" }}
                  </template>
                </el-table-column>
                <el-table-column label="司机" min-width="120" align="center">
                  <template #default="scope">{{ scope.row.driver?.name || "-" }}</template>
                </el-table-column>
                <el-table-column label="联系电话" min-width="140" align="center">
                  <template #default="scope">{{ scope.row.driver?.mobile || "-" }}</template>
                </el-table-column>
                <template #empty>
                  <el-empty description="未安排车辆 / 司机" :image-size="50" />
                </template>
              </AppTable>
            </el-descriptions-item>
          </el-descriptions>
        </template>
      </div>
    </el-drawer>
  </el-card>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from "vue";
import { Plus } from "@element-plus/icons-vue";
import type { FormInstance, FormRules } from "element-plus";
import TransportTripsAPI from "@/api/transport-trips";
import type {
  TransportTripsRecord,
  TransportTripsSavePayload,
  TripTruckDriver,
  TripTruckDriverPayload,
} from "@/api/transport-trips";
import TransportLineAPI from "@/api/transport-line";
import type { TransportLineRecord } from "@/api/transport-line";
import TruckAPI from "@/api/truck";
import type { TruckRecord } from "@/api/truck";
import DriverAPI from "@/api/driver";
import type { DriverRecord } from "@/api/driver";

/** 周期口径与后端 Constant.TransportTripsPeriod 一致：1 天 / 2 周 / 3 月 */
const PERIOD_OPTIONS = [
  { value: 1, label: "天" },
  { value: 2, label: "周" },
  { value: 3, label: "月" },
];

/** 线路下拉（后端无 simple 端点，取分页大页做本地过滤） */
const lineOptions = ref<TransportLineRecord[]>([]);
const truckOptions = ref<TruckRecord[]>([]);
const driverOptions = ref<DriverRecord[]>([]);

const truckLabel = (row: { licensePlate?: string; brand?: string }) =>
  [row.licensePlate, row.brand].filter(Boolean).join(" · ") || "-";
const driverLabel = (row: DriverRecord) => {
  const parts = [row.name, row.mobile].filter(Boolean);
  if (!parts.length) return "-";
  // 姓名与电话成对展示，括号必须闭合，避免出现「张三(138…」这类半截文案
  return parts.length === 1 ? parts[0] : `${parts[0]}（${parts.slice(1).join("、")}）`;
};

/** 车辆/司机摘要：一车一司机为一行，多组用分号连接 */
function driverSummary(row: TransportTripsRecord) {
  const list = row.truckDrivers ?? [];
  if (!list.length) return "-";
  return list
    .map((item) => `${item.truck?.licensePlate || "未选车"} / ${item.driver?.name || "未选司机"}`)
    .join("；");
}

/** 查询与列表状态：后端全量返回，筛选与分页在前端完成 */
const loading = ref(false);
const loadError = ref(false);
const allList = ref<TransportTripsRecord[]>([]);
const query = reactive({ transportLineId: "" as string, name: "", page: 1, pageSize: 10 });

const filteredList = computed(() =>
  allList.value.filter((row) => {
    if (query.transportLineId && row.transportLine?.id !== query.transportLineId) {
      return false;
    }
    if (query.name && !row.name.includes(query.name.trim())) {
      return false;
    }
    return true;
  }),
);
const pagedList = computed(() => {
  const start = (query.page - 1) * query.pageSize;
  return filteredList.value.slice(start, start + query.pageSize);
});

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    // 接口可能返回裸数组，也可能返回分页对象；两种都要收敛成数组，
    // 否则 allList 变成对象后 filteredList 里的 .filter 直接抛 TypeError、整页渲染中断
    const res = (await TransportTripsAPI.list()) as unknown;
    allList.value = Array.isArray(res)
      ? res
      : Array.isArray((res as { list?: unknown })?.list)
        ? ((res as { list: TransportTripsRecord[] }).list ?? [])
        : [];
  } catch {
    // 错误态在表格空位内呈现重试入口，toast 由拦截器统一处理
    allList.value = [];
    loadError.value = true;
  } finally {
    loading.value = false;
  }
}

function handleSearch() {
  query.page = 1;
}

function handleReset() {
  query.transportLineId = "";
  query.name = "";
  query.page = 1;
}

/** 切换每页条数后必须回第 1 页，否则高页码会停在空页 */
function handleSizeChange() {
  query.page = 1;
}

function handlePageChange() {
  /* 前端分页，仅翻页无需请求 */
}

/** 新增/编辑弹窗 */
interface TripsForm {
  name: string;
  transportLineId: string;
  departureTime?: string;
  period?: number;
}

const formVisible = ref(false);
const saving = ref(false);
const editingId = ref<string>();
const formRef = ref<FormInstance>();

const createDefaultForm = (): TripsForm => ({
  name: "",
  transportLineId: "",
  departureTime: undefined,
  period: undefined,
});
const form = reactive<TripsForm>(createDefaultForm());

const rules: FormRules<TripsForm> = {
  name: [{ required: true, message: "请输入车次名称", trigger: "blur" }],
  transportLineId: [{ required: true, message: "请选择所属线路", trigger: "change" }],
  // 后端 base_transport_trips.period 为 NOT NULL 且无默认值，缺失会被数据库拒绝，故前置必填
  period: [{ required: true, message: "请选择周期", trigger: "change" }],
};

const formTitle = computed(() => (editingId.value ? "编辑车次" : "新增车次"));

function openCreate() {
  editingId.value = undefined;
  Object.assign(form, createDefaultForm());
  formVisible.value = true;
}

async function openEdit(row: TransportTripsRecord) {
  // 编辑前拉详情：列表项的线路名可能滞后，外键 id 以详情为准
  try {
    const detail = await TransportTripsAPI.getDetail(row.id);
    editingId.value = row.id;
    Object.assign(form, createDefaultForm(), {
      name: detail.name ?? "",
      transportLineId: detail.transportLine?.id ?? "",
      departureTime: detail.departureTime ?? undefined,
      period: detail.period ?? undefined,
    });
    formVisible.value = true;
  } catch {
    // 失败已由请求拦截器统一提示；不开弹窗，保留列表
  }
}

async function handleSubmit() {
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) {
    return;
  }
  saving.value = true;
  try {
    // 所属线路以嵌套对象提交（BFF 从 transportLine.id 取值）；清空的时间/周期显式传 null
    const payload: TransportTripsSavePayload = {
      name: form.name.trim(),
      transportLine: { id: form.transportLineId },
      departureTime: form.departureTime || null,
      period: form.period ?? null,
    };
    if (editingId.value) {
      await TransportTripsAPI.update(editingId.value, payload);
      ElMessage.success("更新成功");
      formVisible.value = false;
      loadList();
    } else {
      await TransportTripsAPI.save(payload);
      // 后端按 id 升序返回，新记录（雪花 id 最大）总在末页；按名称过滤定位，避免用户以为没保存
      query.name = payload.name;
      query.page = 1;
      ElMessage.success("新增成功");
      formVisible.value = false;
      loadList();
    }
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

async function handleDelete(row: TransportTripsRecord) {
  try {
    await ElMessageBox.confirm(
      `确认删除车次「${row.name}」？删除后该车次将停用并从列表消失，当前无恢复入口；已安排车辆 / 司机时无法删除。`,
      "删除确认",
      { type: "warning", confirmButtonText: "删除", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  try {
    await TransportTripsAPI.remove(row.id);
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("删除成功");
  // 末页仅剩一条时回退一页，避免停在空页
  if (pagedList.value.length === 1 && query.page > 1) {
    query.page -= 1;
  }
  loadList();
}

/** 安排车辆 / 司机（整单覆盖） */
interface BindRow {
  key: number;
  truckId?: string;
  driverUserId?: string;
}

const bindVisible = ref(false);
const bindSaving = ref(false);
const bindRow = ref<TransportTripsRecord>();
const bindRows = ref<BindRow[]>([]);
let bindRowSeq = 0;

const newBindRow = (): BindRow => ({ key: ++bindRowSeq });

function addBindRow() {
  bindRows.value.push(newBindRow());
}

function removeBindRow(index: number) {
  bindRows.value.splice(index, 1);
}

async function openBind(row: TransportTripsRecord) {
  bindRow.value = row;
  bindRows.value = [];
  bindVisible.value = true;
  // 以详情为准回填既有绑定（列表项车辆/司机为弱关系拼装，可能缺失）
  let detail: Awaited<ReturnType<typeof TransportTripsAPI.getDetail>>;
  try {
    detail = await TransportTripsAPI.getDetail(row.id);
  } catch {
    bindVisible.value = false;
    return; // 失败由拦截器统一提示，不开窗避免展示空绑定
  }
  bindRows.value = (detail.truckDrivers ?? []).map((item: TripTruckDriver) => ({
    key: ++bindRowSeq,
    truckId: item.truck?.id,
    driverUserId: item.driver?.userId,
  }));
}

async function handleBindSubmit() {
  if (!bindRow.value) {
    return;
  }
  bindSaving.value = true;
  try {
    const list: TripTruckDriverPayload[] = bindRows.value
      .filter((row) => row.truckId || row.driverUserId)
      .map((row) => ({
        truck: row.truckId ? { id: row.truckId } : undefined,
        driver: row.driverUserId ? { userId: row.driverUserId } : undefined,
      }));
    await TransportTripsAPI.saveTruckDrivers(bindRow.value.id, list);
    ElMessage.success("保存成功，已覆盖原绑定");
    bindVisible.value = false;
    loadList();
  } catch {
    // 失败由拦截器统一提示；保持弹窗供修正重试
  } finally {
    bindSaving.value = false;
  }
}

function resetBind() {
  bindRows.value = [];
  bindRow.value = undefined;
}

/** 详情 */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detail = ref<TransportTripsRecord>();
const detailRow = ref<TransportTripsRecord>();

async function openDetail(row: TransportTripsRecord) {
  detailRow.value = row;
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = undefined;
  detailError.value = false;
  try {
    detail.value = await TransportTripsAPI.getDetail(row.id);
  } catch {
    detailError.value = true;
  } finally {
    detailLoading.value = false;
  }
}

function reloadDetail() {
  if (detailRow.value) {
    openDetail(detailRow.value);
  }
}

onMounted(() => {
  loadList();
  TransportLineAPI.page({ page: 1, pageSize: 500 })
    .then((res) => {
      lineOptions.value = res?.items ?? [];
    })
    .catch(() => {
      // 线路下拉失败由拦截器统一提示，静默降级为空选项
      lineOptions.value = [];
    });
  TruckAPI.page({ page: 1, pageSize: 200 })
    .then((res) => {
      truckOptions.value = res?.items ?? [];
    })
    .catch(() => {
      // 车辆下拉失败由拦截器统一提示，静默降级为空选项
      truckOptions.value = [];
    });
  DriverAPI.page({ page: 1, pageSize: 200 })
    .then((res) => {
      driverOptions.value = res?.items ?? [];
    })
    .catch(() => {
      // 司机下拉失败由拦截器统一提示，静默降级为空选项
      driverOptions.value = [];
    });
});
</script>

<style lang="scss" scoped>
/* 车次详情抽屉：容器作为 loading 遮罩定位上下文；区块留白 */
.trips-detail {
  position: relative;
  min-height: 100%;
}

.trips-detail__block {
  margin-top: var(--page-gap);
}
</style>
