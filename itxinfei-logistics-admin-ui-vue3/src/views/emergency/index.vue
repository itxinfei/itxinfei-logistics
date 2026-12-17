<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent>
            <el-form-item label="车牌号">
              <el-input
                v-model="query.truckPlate"
                placeholder="模糊匹配"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="异常类型">
              <el-select v-model="query.emergencyType" placeholder="全部类型" clearable class="field-w140">
                <el-option v-for="item in EMERGENCY_TYPES" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w120">
                <el-option label="待处置" :value="EMERGENCY_STATUS.PENDING" />
                <el-option label="处置中" :value="EMERGENCY_STATUS.HANDLING" />
                <el-option label="已闭环" :value="EMERGENCY_STATUS.CLOSED" />
                <el-option label="已取消" :value="EMERGENCY_STATUS.CANCELLED" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'emergency:disposal:create'" type="primary" @click="openCreate">登记处置</el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <el-table v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败" :image-size="56">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无应急处置记录" :image-size="56" />
          </template>
          <el-table-column prop="disposalNo" label="处置单号" width="160" show-overflow-tooltip align="center"/>
          <el-table-column label="车辆 / 司机" min-width="130" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.truckPlate || scope.row.truckId || "-" }}</div>
              <div class="page-text-sub page-cell-nowrap">{{ scope.row.driverName || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column label="异常类型" width="110" align="center">
            <template #default="scope">
              <el-tag :type="typeTag(scope.row.emergencyType)" size="small">
                {{ emergencyTypeText(scope.row.emergencyType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="description" label="情况描述" min-width="180" show-overflow-tooltip align="center"/>
          <el-table-column label="位置" min-width="150" show-overflow-tooltip align="center">
            <template #default="scope">{{ locationText(scope.row as EmergencyDisposal) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="statusTag(scope.row.status)" size="small">
                {{ emergencyStatusText(scope.row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="登记时间" width="168" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ formatTime(scope.row.createTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="120" align="center">
            <template #default="scope">
              <el-button type="primary" link size="small" @click="openDetail(scope.row as EmergencyDisposal)"
                >详情</el-button
              >
              <el-button
                v-if="scope.row.status === EMERGENCY_STATUS.PENDING || scope.row.status === EMERGENCY_STATUS.HANDLING"
                v-hasPerm="'emergency:disposal:close'"
                type="success"
                link
                size="small"
                @click="openClose(scope.row as EmergencyDisposal)"
                >闭环</el-button
              >
            </template>
          </el-table-column>
        </el-table>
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

    <!-- 登记弹窗：货物清单由服务端按运单现取快照，这里只让调度填运单ID -->
    <el-dialog v-model="createVisible" title="登记应急处置" width="640px" append-to-body destroy-on-close>
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="96px">
        <el-form-item label="车辆ID" prop="truckId">
          <el-input v-model="createForm.truckId" placeholder="base_truck.id，如 9001" clearable />
        </el-form-item>
        <el-form-item label="车牌号" prop="truckPlate">
          <el-input v-model="createForm.truckPlate" placeholder="如 鄂A12345" clearable />
        </el-form-item>
        <el-form-item label="运输任务ID">
          <el-input v-model="createForm.transportTaskId" placeholder="可选，work_task_transport.id" clearable />
        </el-form-item>
        <el-form-item label="运单ID">
          <el-input
            v-model="createForm.orderIdsText"
            placeholder="多张用英文逗号分隔；用于冻结装载货物清单"
            clearable
          />
        </el-form-item>
        <el-form-item label="异常类型" prop="emergencyType">
          <el-select v-model="createForm.emergencyType" placeholder="请选择" class="field-w200">
            <el-option v-for="item in EMERGENCY_TYPES" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="定位经纬度">
          <div class="emergency-page__coord">
            <el-input v-model="createForm.longitude" placeholder="经度 BD09，可空" />
            <el-input v-model="createForm.latitude" placeholder="纬度 BD09，可空" />
          </div>
        </el-form-item>
        <el-form-item label="位置描述">
          <el-input v-model="createForm.locationDesc" placeholder="如 G4 京港澳高速 K1234 附近" clearable />
        </el-form-item>
        <el-form-item label="情况描述" prop="description">
          <el-input
            v-model="createForm.description"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="现场情况：怎么坏的、货有没有事、司机是否安全"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCreate">提交登记</el-button>
      </template>
    </el-dialog>

    <!-- 闭环弹窗：必须写处置结论 -->
    <el-dialog v-model="closeVisible" title="应急处置闭环" width="560px" append-to-body destroy-on-close>
      <div class="emergency-page__tip">
        处置单 {{ closing?.disposalNo }}：请写清怎么处理的（转运方式、货损金额、责任方），该说明将作为追责依据。
      </div>
      <el-input
        v-model="closeRemark"
        type="textarea"
        :rows="4"
        maxlength="500"
        show-word-limit
        placeholder="如：货物转运至武汉分拨，破损 3 件，已报保险，司机留场配合交警"
      />
      <template #footer>
        <el-button @click="closeVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="!closeRemark.trim()" @click="submitClose"
          >确认闭环</el-button
        >
      </template>
    </el-dialog>

    <!-- 详情弹窗：追溯用，货物清单快照完整展示 -->
    <el-dialog v-model="detailVisible" title="应急处置详情" width="680px" append-to-body destroy-on-close>
      <el-descriptions v-if="detail" :column="2" border>
        <el-descriptions-item label="处置单号">{{ detail.disposalNo || "-" }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ emergencyStatusText(detail.status) }}</el-descriptions-item>
        <el-descriptions-item label="车牌号">{{ detail.truckPlate || "-" }}</el-descriptions-item>
        <el-descriptions-item label="司机">{{ detail.driverName || "-" }}</el-descriptions-item>
        <el-descriptions-item label="运输任务">{{ detail.transportTaskId || "-" }}</el-descriptions-item>
        <el-descriptions-item label="运单">{{ detail.transportOrderIds || "-" }}</el-descriptions-item>
        <el-descriptions-item label="异常类型">{{ emergencyTypeText(detail.emergencyType) }}</el-descriptions-item>
        <el-descriptions-item label="位置">{{ locationText(detail) }}</el-descriptions-item>
        <el-descriptions-item label="情况描述" :span="2">{{ detail.description || "-" }}</el-descriptions-item>
        <el-descriptions-item label="货物清单快照" :span="2">
          {{ detail.cargoSummary || "-" }}
        </el-descriptions-item>
        <el-descriptions-item label="处置说明" :span="2">{{ detail.handleRemark || "-" }}</el-descriptions-item>
        <el-descriptions-item label="处置人">{{ detail.handlerName || "-" }}</el-descriptions-item>
        <el-descriptions-item label="闭环时间">{{ formatTime(detail.handleTime) }}</el-descriptions-item>
      </el-descriptions>
      <el-empty v-else description="加载中…" :image-size="48" />
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, type FormInstance, type FormRules } from "element-plus";
import EmergencyAPI, {
  EMERGENCY_STATUS,
  EMERGENCY_TYPES,
  emergencyStatusText,
  emergencyTypeText,
  type EmergencyDisposal,
  type EmergencyDisposalCreateParams,
  type EmergencyDisposalQuery,
} from "@/api/emergency";

defineOptions({ name: "EmergencyDisposal", inheritAttrs: false });

const loading = ref(false);
const loadError = ref(false);
const list = ref<EmergencyDisposal[]>([]);
const total = ref(0);

const query = reactive<EmergencyDisposalQuery>({
  page: 1,
  pageSize: 20,
  truckPlate: "",
  emergencyType: "",
  status: undefined,
});

function typeTag(type?: string): "danger" | "warning" | "info" {
  if (type === "ACCIDENT" || type === "CARGO_LOST") {
    return "danger";
  }
  return type === "BREAKDOWN" || type === "CARGO_DAMAGE" ? "warning" : "info";
}

function statusTag(status?: number): "danger" | "warning" | "success" | "info" {
  if (status === EMERGENCY_STATUS.CLOSED) {
    return "success";
  }
  if (status === EMERGENCY_STATUS.CANCELLED) {
    return "info";
  }
  return status === EMERGENCY_STATUS.HANDLING ? "warning" : "danger";
}

/** 位置展示：有经纬度显示坐标，否则回落人工填的位置描述 */
function locationText(row: EmergencyDisposal): string {
  const lng = Number(row.longitude);
  const lat = Number(row.latitude);
  if (Number.isFinite(lng) && Number.isFinite(lat) && (lng !== 0 || lat !== 0)) {
    return `${lng}, ${lat}`;
  }
  return row.locationDesc || "-";
}

function formatTime(value?: string | null): string {
  if (!value) {
    return "-";
  }
  return String(value).replace("T", " ").slice(0, 19);
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const data = await EmergencyAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      truckPlate: query.truckPlate || undefined,
      emergencyType: query.emergencyType || undefined,
      status: query.status,
    });
    list.value = data?.records || [];
    total.value = Number(data?.total || 0);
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
  query.truckPlate = "";
  query.emergencyType = "";
  query.status = undefined;
  loadList();
}

function handleSizeChange() {
  query.page = 1;
  loadList();
}

/* ---------------- 登记 ---------------- */
const createVisible = ref(false);
const submitting = ref(false);
const createFormRef = ref<FormInstance>();
const createForm = reactive({
  truckId: "",
  truckPlate: "",
  transportTaskId: "",
  orderIdsText: "",
  emergencyType: "BREAKDOWN",
  longitude: "",
  latitude: "",
  locationDesc: "",
  description: "",
});

const createRules: FormRules = {
  emergencyType: [{ required: true, message: "请选择异常类型", trigger: "change" }],
  description: [{ required: true, message: "情况描述必填（要能还原事件经过）", trigger: "blur" }],
};

function openCreate() {
  createForm.truckId = "";
  createForm.truckPlate = "";
  createForm.transportTaskId = "";
  createForm.orderIdsText = "";
  createForm.emergencyType = "BREAKDOWN";
  createForm.longitude = "";
  createForm.latitude = "";
  createForm.locationDesc = "";
  createForm.description = "";
  createVisible.value = true;
}

async function submitCreate() {
  const valid = await createFormRef.value?.validate().catch(() => false);
  if (!valid) {
    return;
  }
  if (!createForm.truckId.trim() && !createForm.truckPlate.trim()) {
    ElMessage.warning("车辆ID与车牌号至少填一个（要能定位到具体车辆）");
    return;
  }
  const orderIds = createForm.orderIdsText
    .split(",")
    .map((item) => item.trim())
    .filter((item) => item.length > 0);
  const payload: EmergencyDisposalCreateParams = {
    truckId: createForm.truckId.trim() || null,
    truckPlate: createForm.truckPlate.trim() || null,
    transportTaskId: createForm.transportTaskId.trim() || null,
    transportOrderIds: orderIds.length ? orderIds : undefined,
    emergencyType: createForm.emergencyType,
    description: createForm.description.trim(),
    longitude: createForm.longitude.trim() || null,
    latitude: createForm.latitude.trim() || null,
    locationDesc: createForm.locationDesc.trim() || null,
  };
  submitting.value = true;
  try {
    await EmergencyAPI.create(payload);
    ElMessage.success("处置单已登记");
    createVisible.value = false;
    loadList();
  } finally {
    submitting.value = false;
  }
}

/* ---------------- 闭环 ---------------- */
const closeVisible = ref(false);
const closeRemark = ref("");
const closing = ref<EmergencyDisposal | null>(null);

function openClose(row: EmergencyDisposal) {
  closing.value = row;
  closeRemark.value = "";
  closeVisible.value = true;
}

async function submitClose() {
  if (!closing.value) {
    return;
  }
  submitting.value = true;
  try {
    await EmergencyAPI.close(closing.value.id, closeRemark.value.trim());
    ElMessage.success("已闭环");
    closeVisible.value = false;
    loadList();
  } finally {
    submitting.value = false;
  }
}

/* ---------------- 详情 ---------------- */
const detailVisible = ref(false);
const detail = ref<EmergencyDisposal | null>(null);

async function openDetail(row: EmergencyDisposal) {
  detail.value = row;
  detailVisible.value = true;
  try {
    // 列表字段已够追溯，详情再拉一次拿最新处置说明
    detail.value = await EmergencyAPI.detail(row.id);
  } catch {
    // 拉取失败保留列表行数据，不让弹窗空掉
  }
}

onMounted(loadList);
</script>

<style scoped>
.emergency-page__coord {
  display: flex;
  gap: var(--space-2);
  width: 100%;
}

.emergency-page__tip {
  margin-bottom: var(--space-2);
  font-size: var(--font-body);
  color: var(--text-caption);
}
</style>
