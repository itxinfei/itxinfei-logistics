<template>
  <div class="page-container">
    <el-tabs v-model="activeTab">
      <el-tab-pane label="取派件任务" name="task">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="任务类型" prop="taskType">
          <el-select v-model="query.taskType" placeholder="全部类型" clearable class="field-w130">
            <el-option label="取件任务" :value="PickupDispatchTaskType.PICKUP" />
            <el-option label="派件任务" :value="PickupDispatchTaskType.DISPATCH" />
          </el-select>
        </el-form-item>
        <el-form-item label="任务状态" prop="status">
          <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w140">
            <el-option
              v-for="item in STATUS_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="快递员" prop="courierName">
          <el-input v-model="query.courierName" placeholder="快递员姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="寄件人" prop="senderName">
          <el-input v-model="query.senderName" placeholder="寄件人姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="收件人" prop="receiverName">
          <el-input v-model="query.receiverName" placeholder="收件人姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
          <el-button type="warning" plain :loading="autoAssigning" @click="handleAutoAssign">
            立即兜底
          </el-button>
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
          <el-table-column prop="id" label="任务号" min-width="145" show-overflow-tooltip align="center"/>
          <el-table-column prop="taskType" label="类型" width="80" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.taskType === PickupDispatchTaskType.PICKUP ? 'primary' : 'warning'" size="small">
                {{ taskTypeLabel(scope.row.taskType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="寄件人 → 收件人" min-width="190" show-overflow-tooltip align="center">
            <template #default="scope">
              {{ scope.row.order?.senderName || "-" }} → {{ scope.row.order?.receiverName || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="快递员" min-width="100" align="center">
            <template #default="scope">{{ scope.row.courier?.name || "-" }}</template>
          </el-table-column>
          <el-table-column label="所属网点" min-width="120" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.agency?.name || "-" }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" size="small">{{ statusLabel(scope.row.status) }}</el-tag>
            </template>
          </el-table-column>
          <!-- 预计时间改为起止双行，避免超长区间串撑宽列 -->
          <el-table-column label="预计时间" width="170" align="center">
            <template #default="scope">
              <template v-if="scope.row.estimatedStartTime || scope.row.estimatedEndTime">
                <div class="page-cell-nowrap">
                  {{ (scope.row.estimatedStartTime || "-").slice(0, 16) }}
                </div>
                <div class="page-text-sub page-cell-nowrap">
                  至 {{ (scope.row.estimatedEndTime || "-").slice(0, 16) }}
                </div>
              </template>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="105" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row as PickupDispatchRecord)">详情</el-button>
                <el-button
                  v-if="canAssign(scope.row as PickupDispatchRecord)"
                  v-hasPerm="'pickup:update'"
                  type="primary"
                  link
                  size="small"
                  @click="openAssign(scope.row as PickupDispatchRecord)"
                >
                  指派
                </el-button>
              </div>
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
      </el-tab-pane>

      <el-tab-pane label="按村批量派单" name="village">
        <el-card class="page-content" shadow="never">
          <!-- 查询条件 -->
          <el-form class="page-search" :model="villageQuery" inline @submit.prevent>
            <el-form-item label="村庄" prop="villageId">
              <el-cascader
                v-model="villageAreaPath"
                :props="areaCascaderProps"
                :show-all-levels="false"
                placeholder="省 / 市 / 区县 / 乡镇 / 村"
                clearable
                class="village-area"
              />
            </el-form-item>
            <el-form-item label="订单状态" prop="statusList">
              <el-select
                v-model="villageQuery.statusList"
                multiple
                collapse-tags
                placeholder="默认待派送 + 派送中"
                class="village-select"
              >
                <el-option label="待派送" :value="OrderStatus.PENDING_DELIVERY" />
                <el-option label="派送中" :value="OrderStatus.DELIVERING" />
              </el-select>
            </el-form-item>
            <el-form-item label="指派快递员" prop="courierId">
              <el-select
                v-model="batchCourierId"
                filterable
                remote
                :remote-method="searchCouriers"
                :loading="courierLoading"
                placeholder="输入姓名搜索快递员"
                class="village-select"
              >
                <el-option
                  v-for="c in courierOptions"
                  :key="c.userId"
                  :value="c.userId"
                  :label="`${c.name || c.username || c.userId}${c.mobile ? '（' + c.mobile + '）' : ''}`"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleVillageQuery">查询</el-button>
              <el-button
                v-hasPerm="'pickup:update'"
                type="danger"
                plain
                :disabled="!batchCourierId"
                :loading="assigningBatch"
                @click="handleBatchAssign"
              >
                批量生成派件任务
              </el-button>
            </el-form-item>
          </el-form>

          <el-alert
            class="village-tip"
            type="info"
            :closable="false"
            show-icon
            title="勾选该村的待派订单并指定快递员，一键为每个订单生成派件任务；已有派件任务的订单不可勾选。"
          />

          <div class="page-table-wrapper">
            <CrudTable ref="villageTableRef" :content-config="villageCrudConfig">
              <template #receiver="{ row }">
                <div>{{ row.receiverName || "-" }}</div>
                <div v-if="row.receiverPhone" class="page-text-sub">{{ displayPhone(row.receiverPhone) }}</div>
              </template>
              <template #receiverAddress="{ row }">
                {{ (row.receiverAddress || "-") }}
              </template>
              <template #deliveryMode="{ row }">
                <el-tag
                  v-if="deliveryModeLabel(row.deliveryMode)"
                  :type="row.deliveryMode === OrderDeliveryMode.PICKUP_POINT_SELF_PICK ? 'warning' : 'primary'"
                  size="small"
                >
                  {{ deliveryModeLabel(row.deliveryMode) }}
                </el-tag>
                <span v-else>-</span>
              </template>
              <template #status="{ row }">
                <el-tag :type="orderStatusTagType(row.status)" size="small">
                  {{ orderStatusLabel(row.status) }}
                </el-tag>
              </template>
              <template #dispatchFlag="{ row }">
                <el-tag v-if="row.hasDispatchTask" type="success" size="small">已有</el-tag>
                <el-tag v-else type="info" size="small">未派</el-tag>
              </template>
            </CrudTable>
          </div>
        </el-card>
      </el-tab-pane>
    </el-tabs>

    <!-- 取派件任务详情（直接展示该行，无详情接口） -->
    <el-drawer v-model="detailVisible" title="取派件任务详情" size="640px">
      <template v-if="detail">
        <!-- 任务进度：状态时间轴（T-046 同系列） -->
        <div class="pickup-dispatch-detail__block">
          <div class="pickup-dispatch-detail__title">任务进度</div>
          <el-alert
            v-if="detail.status === PickupDispatchStatus.CANCELLED"
            class="pickup-dispatch-detail__cancel-alert"
            type="error"
            :closable="false"
            show-icon
            title="该任务已取消，流程终止"
          />
          <el-steps class="pickup-dispatch-detail__steps" :active="taskStepActive" align-center finish-status="success">
            <el-step
              v-for="step in taskSteps"
              :key="step.label"
              :title="step.label"
              :description="step.time"
              :status="step.status"
            />
          </el-steps>
        </div>

        <el-descriptions title="基本信息" :column="2" border>
          <el-descriptions-item label="任务号" :span="2">{{ detail.id }}</el-descriptions-item>
          <el-descriptions-item label="任务类型">
            <el-tag :type="detail.taskType === PickupDispatchTaskType.PICKUP ? 'primary' : 'warning'" size="small">
              {{ taskTypeLabel(detail.taskType) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="任务状态">
            <el-tag :type="statusTagType(detail.status)" size="small">{{ statusLabel(detail.status) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="签收情况">{{ signStatusLabel(detail.signStatus) }}</el-descriptions-item>
          <el-descriptions-item label="分配状态">{{ assignedStatusLabel(detail.assignedStatus) }}</el-descriptions-item>
          <el-descriptions-item label="关联运单号">{{ detail.transportOrder?.id || "-" }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ detail.createTime || "-" }}</el-descriptions-item>
        </el-descriptions>

        <el-descriptions title="寄件信息" :column="2" border class="pickup-dispatch-detail__block">
          <el-descriptions-item label="寄件人">{{ detail.order?.senderName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="电话">{{ displayPhone(detail.order?.senderPhone) }}</el-descriptions-item>
          <el-descriptions-item label="所在地区" :span="2">{{ senderArea }}</el-descriptions-item>
          <el-descriptions-item label="详细地址" :span="2">{{ (detail.order?.senderAddress || "-") }}</el-descriptions-item>
        </el-descriptions>

        <el-descriptions title="收件信息" :column="2" border class="pickup-dispatch-detail__block">
          <el-descriptions-item label="收件人">{{ detail.order?.receiverName || "-" }}</el-descriptions-item>
          <el-descriptions-item label="电话">{{ displayPhone(detail.order?.receiverPhone) }}</el-descriptions-item>
          <el-descriptions-item label="所在地区" :span="2">{{ receiverArea }}</el-descriptions-item>
          <el-descriptions-item label="详细地址" :span="2">{{ (detail.order?.receiverAddress || "-") }}</el-descriptions-item>
        </el-descriptions>

        <el-descriptions title="快递员与网点" :column="2" border class="pickup-dispatch-detail__block">
          <el-descriptions-item label="快递员">{{ detail.courier?.name || "-" }}</el-descriptions-item>
          <el-descriptions-item label="手机号">{{ detail.courier?.mobile }}</el-descriptions-item>
          <el-descriptions-item label="所属网点" :span="2">{{ detail.agency?.name || "-" }}</el-descriptions-item>
        </el-descriptions>

        <el-descriptions title="时间节点" :column="2" border class="pickup-dispatch-detail__block">
          <el-descriptions-item label="预计开始">{{ detail.estimatedStartTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="实际开始">{{ detail.actualStartTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="预计完成">{{ detail.estimatedEndTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="实际完成">{{ detail.actualEndTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="确认时间">{{ detail.confirmTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="取消时间">{{ detail.cancelTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="备注" :span="2">{{ detail.mark || "-" }}</el-descriptions-item>
        </el-descriptions>

        <!-- 签收回单（B2，派件任务且已签收/拒收/入自提点/部分签收后展示） -->
        <el-descriptions
          v-if="detail.taskType === PickupDispatchTaskType.DISPATCH && (detail.signStatus === 1 || detail.signStatus === 2 || detail.signStatus === 3 || detail.signStatus === 4)"
          title="签收回单"
          :column="2"
          border
          class="pickup-dispatch-detail__block"
        >
          <el-descriptions-item v-if="detail.signStatus === 4" label="实收/计划件数">
            {{ detail.receivedCount ?? "-" }} / {{ detail.planQuantity ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detail.partialReason" label="部分签收原因" :span="2">{{ detail.partialReason }}</el-descriptions-item>
          <el-descriptions-item label="签收备注" :span="2">{{ detail.signRemark || "-" }}</el-descriptions-item>
          <el-descriptions-item label="现场照片" :span="2">
            <template v-if="detail.signPictures?.length">
              <el-image
                v-for="(url, i) in detail.signPictures"
                :key="i"
                :src="url"
                fit="cover"
                :preview-src-list="detail.signPictures"
                :initial-index="i"
                preview-teleported
                class="pod-thumb"
              />
            </template>
            <span v-else>-</span>
          </el-descriptions-item>
          <el-descriptions-item label="客户签名" :span="2">
            <el-image
              v-if="detail.signSignature"
              :src="detail.signSignature"
              fit="contain"
              :preview-src-list="[detail.signSignature]"
              preview-teleported
              class="pod-sign"
            />
            <span v-else>-</span>
          </el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>

    <!-- 指派/改派快递员（D-43 手动派为主路径） -->
    <el-dialog v-model="assignVisible" title="指派快递员" width="480px" :close-on-click-modal="false">
      <div v-if="assignRow" class="assign-task-brief">
        <div>任务号：{{ assignRow.id }}（{{ taskTypeLabel(assignRow.taskType) }}）</div>
        <div>当前快递员：{{ assignRow.courier?.name || "未指派" }}</div>
      </div>
      <el-select
        v-model="assignCourierId"
        filterable
        remote
        :remote-method="searchCouriers"
        :loading="courierLoading"
        placeholder="输入姓名搜索快递员"
        class="w-full"
      >
        <el-option
          v-for="c in courierOptions"
          :key="c.userId"
          :value="c.userId"
          :label="`${c.name || c.username || c.userId}${c.mobile ? '（' + c.mobile + '）' : ''}`"
        />
      </el-select>
      <template #footer>
        <el-button @click="assignVisible = false">取消</el-button>
        <el-button type="primary" :loading="assigning" :disabled="!assignCourierId" @click="handleAssign">
          确认指派
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { overlayDict } from "@/utils/dict-overlay";
import { displayPhone } from "@/utils/phone-display";
import { ElMessage, ElMessageBox } from "element-plus";
import type { CascaderProps } from "element-plus";
import PickupDispatchAPI from "@/api/pickup-dispatch";
import {
  PickupDispatchTaskType,
  PickupDispatchStatus,
  SignStatus,
  type PickupDispatchRecord,
  type PickupDispatchPageQuery,
  type VillagePendingOrder,
} from "@/api/pickup-dispatch";
import { AssignedStatus, type SysUser } from "@/api/transport-task";
import AreaAPI, { type Area } from "@/api/area";
import { OrderStatus } from "@/api/order";
import { OrderDeliveryMode, ORDER_DELIVERY_MODE_LABELS } from "@/enums/order";
import CrudTable from "@/components/Crud/CrudTable.vue";
import type { ICrudTableConfig } from "@/components/Crud/types";

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 任务状态选项（搜索下拉 + 标签；状态 2 为保留态，不列出）；中文名可被后台字典 pickup_dispatch_status 覆盖 */
const STATUS_OPTIONS_BASE: { value: PickupDispatchStatus; label: string; type: TagType }[] = [
  { value: PickupDispatchStatus.PENDING, label: "待执行", type: "warning" },
  { value: PickupDispatchStatus.TO_CONFIRM, label: "待确认", type: "warning" },
  { value: PickupDispatchStatus.FINISHED, label: "已完成", type: "success" },
  { value: PickupDispatchStatus.CANCELLED, label: "已取消", type: "info" },
];

const STATUS_OPTIONS = computed(() => overlayDict("pickup_dispatch_status", STATUS_OPTIONS_BASE));

const taskTypeLabel = (type?: number) =>
  type === PickupDispatchTaskType.PICKUP ? "取件" : type === PickupDispatchTaskType.DISPATCH ? "派件" : "-";
const statusLabel = (status?: number) =>
  STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const statusTagType = (status?: number): TagType =>
  STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";

const signStatusLabel = (status?: number) =>
  ({
    [SignStatus.SIGNED]: "已签收",
    [SignStatus.REJECTED]: "拒收",
    [SignStatus.PICKUP_ARRIVED]: "已入自提点",
    [SignStatus.PARTIAL]: "部分签收",
  } as Record<number, string>)[status ?? -1] ?? "-";
const assignedStatusLabel = (status?: number) =>
  ({
    [AssignedStatus.UNASSIGNED]: "待分配",
    [AssignedStatus.ASSIGNED]: "已分配",
    [AssignedStatus.MANUAL]: "待人工分配",
  } as Record<number, string>)[status ?? -1] ?? "-";

/** 表单查询条件（扁平，提交时组装进后端子对象） */
const query = ref<{
  page: number;
  pageSize: number;
  taskType?: number;
  status?: number;
  courierName?: string;
  senderName?: string;
  receiverName?: string;
}>({ page: 1, pageSize: 10 });

/** 组装请求体：快递员/寄收件人放进对应子对象，空值剔除 */
function buildPayload(): PickupDispatchPageQuery {
  const payload: PickupDispatchPageQuery = {
    page: query.value.page,
    pageSize: query.value.pageSize,
  };
  if (query.value.taskType != null) payload.taskType = query.value.taskType;
  if (query.value.status != null) payload.status = query.value.status;
  if (query.value.courierName) payload.courier = { name: query.value.courierName };
  if (query.value.senderName || query.value.receiverName) {
    payload.order = {
      senderName: query.value.senderName || undefined,
      receiverName: query.value.receiverName || undefined,
    };
  }
  return payload;
}

/** 查询与列表状态 */
const loading = ref(false);
const loadError = ref(false);
const list = ref<PickupDispatchRecord[]>([]);
const total = ref(0);

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await PickupDispatchAPI.page(buildPayload());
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

/** 详情（直接取该行数据，无独立详情接口） */
const detailVisible = ref(false);
const detail = ref<PickupDispatchRecord>();

function openDetail(row: PickupDispatchRecord) {
  detail.value = row;
  detailVisible.value = true;
}

// ===== 指派/改派快递员（D-43 手动派为主路径） =====
const assignVisible = ref(false);
const assigning = ref(false);
const assignRow = ref<PickupDispatchRecord>();
const assignCourierId = ref("");
const courierOptions = ref<SysUser[]>([]);
const courierLoading = ref(false);

/** 仅 1待执行/3待确认 可指派/改派；4已完成/5已取消不可改 */
function canAssign(row: PickupDispatchRecord) {
  return row.status === PickupDispatchStatus.PENDING || row.status === PickupDispatchStatus.TO_CONFIRM;
}

async function searchCouriers(name?: string) {
  courierLoading.value = true;
  try {
    const res = await PickupDispatchAPI.courierPage({ page: 1, pageSize: 50, name: name || undefined });
    courierOptions.value = res?.items ?? [];
  } catch {
    // 静默失败时保留下拉可再试，不打断弹窗
    courierOptions.value = [];
  } finally {
    courierLoading.value = false;
  }
}

function openAssign(row: PickupDispatchRecord) {
  assignRow.value = row;
  assignCourierId.value = row.courier?.userId || "";
  assignVisible.value = true;
  if (courierOptions.value.length === 0) {
    searchCouriers();
  }
}

async function handleAssign() {
  if (!assignRow.value || !assignCourierId.value) return;
  assigning.value = true;
  try {
    const updated = await PickupDispatchAPI.assignCourier(assignRow.value.id, assignCourierId.value);
    if (!updated) {
      ElMessage.error("指派失败：任务可能已完结或已取消，请刷新列表后重试");
      return;
    }
    const picked = courierOptions.value.find((c) => c.userId === assignCourierId.value);
    ElMessage.success(`已指派给 ${picked?.name || picked?.username || assignCourierId.value}`);
    assignVisible.value = false;
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示，不重复弹错
  } finally {
    assigning.value = false;
  }
}
// ===== 指派 end =====

/** 任务进度步骤条（T-046 同系列）：4 个主节点按既有时间字段推进；已取消时流程终止（顶部 alert 提示，步骤停驻） */
type PickupTaskStep = { label: string; time: string; status: "success" | "process" | "wait" };

const taskSteps = computed<PickupTaskStep[]>(() => {
  const d = detail.value;
  const cancelled = d?.status === PickupDispatchStatus.CANCELLED;
  const steps: { label: string; time: string }[] = [
    { label: "待执行", time: d?.createTime ?? "" },
    { label: "开始执行", time: d?.actualStartTime ?? "" },
    { label: "完成待确认", time: d?.actualEndTime ?? "" },
    { label: "确认完成", time: d?.confirmTime ?? "" },
  ];
  return steps.map(({ label, time }) => ({
    label,
    time,
    status: cancelled ? "wait" : time ? "success" : "wait",
  }));
});

/** 当前推进到的步骤下标：待执行 0 / 待确认 2（1 为保留态）；已完成 4；已取消停在 0（由 alert 承载语义） */
const taskStepActive = computed(() => {
  const s = detail.value?.status;
  if (s === PickupDispatchStatus.TO_CONFIRM) return 2;
  if (s === PickupDispatchStatus.FINISHED) return 4;
  return 0;
});

const joinArea = (...areas: ({ name?: string } | undefined)[]) =>
  areas.map((area) => area?.name).filter(Boolean).join(" / ") || "-";
const senderArea = computed(() =>
  joinArea(detail.value?.order?.senderProvince, detail.value?.order?.senderCity, detail.value?.order?.senderCounty)
);
const receiverArea = computed(() =>
  joinArea(detail.value?.order?.receiverProvince, detail.value?.order?.receiverCity, detail.value?.order?.receiverCounty)
);

// ===== VLG-04：按村批量派单 =====
const activeTab = ref("task");

/** 订单状态选项（紧凑码 1~12 全量；中文名可被后台字典 order_status 覆盖） */
const ORDER_STATUS_OPTIONS_BASE: { value: number; label: string; type: TagType }[] = [
  { value: OrderStatus.PENDING_PICKUP, label: "待取件", type: "warning" },
  { value: OrderStatus.PICKED_UP, label: "已取件", type: "primary" },
  { value: OrderStatus.SELF_SHIPPED, label: "网点自寄", type: "primary" },
  { value: OrderStatus.INBOUND, label: "网点入库", type: "primary" },
  { value: OrderStatus.PENDING_LOADING, label: "待装车", type: "warning" },
  { value: OrderStatus.TRANSPORTING, label: "运输中", type: "primary" },
  { value: OrderStatus.OUTBOUND, label: "网点出库", type: "primary" },
  { value: OrderStatus.PENDING_DELIVERY, label: "待派送", type: "warning" },
  { value: OrderStatus.DELIVERING, label: "派送中", type: "primary" },
  { value: OrderStatus.SIGNED, label: "已签收", type: "success" },
  { value: OrderStatus.REJECTED, label: "拒收", type: "danger" },
  { value: OrderStatus.CANCELLED, label: "已取消", type: "info" },
];
const ORDER_STATUS_OPTIONS = computed(() => overlayDict("order_status", ORDER_STATUS_OPTIONS_BASE));
const orderStatusLabel = (status?: number) =>
  ORDER_STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const orderStatusTagType = (status?: number): TagType =>
  ORDER_STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";
/** 投递方式文案：枚举全量映射（送上门/自提点自取），未知值返回空串由调用方降级 */
const deliveryModeLabel = (mode?: number) =>
  (mode != null && ORDER_DELIVERY_MODE_LABELS[mode as OrderDeliveryMode]) || "";

/** 村庄选择（省/市/区县/乡镇/村 五级懒加载，复用订单页模式） */
const villageAreaPath = ref<number[]>([]);
const areaCascaderProps: CascaderProps = {
  lazy: true,
  lazyLoad: async (node, resolve) => {
    try {
      const children: Area[] = await AreaAPI.children(node.level === 0 ? undefined : Number(node.value));
      resolve(children.map((a) => ({ value: a.id, label: a.name, leaf: node.level >= 4 })));
    } catch {
      resolve([]);
    }
  },
};

/** 当前选中村 id（cascader 第 5 级） */
const villageId = computed<string | undefined>(() => {
  const v = villageAreaPath.value[4];
  return v == null ? undefined : String(v);
});

const villageQuery = ref<{ statusList: number[] }>({
  statusList: [OrderStatus.PENDING_DELIVERY, OrderStatus.DELIVERING],
});
const batchCourierId = ref("");
const assigningBatch = ref(false);
const villageTableRef = ref<InstanceType<typeof CrudTable>>();

/** 已有派件任务的订单不可勾选（CrudTable selection 列 selectable） */
function canSelectVillageRow(row: VillagePendingOrder) {
  return !row.hasDispatchTask;
}

/** 待派订单表格配置：请求适配 PageResult{list,total}，查询条件读共享状态 */
const villageCrudConfig: ICrudTableConfig = {
  pk: "id",
  table: { border: true },
  pagination: { pageSizes: [10, 20, 50, 100], pageSize: 20 },
  request: { pageName: "page", limitName: "pageSize" },
  indexAction: async (params) => {
    if (!villageId.value) return { list: [], total: 0 };
    const query = params as Record<string, unknown>;
    try {
      const res = await PickupDispatchAPI.villagePendingOrders({
        receiverVillageId: villageId.value,
        statusList: villageQuery.value.statusList,
        page: Number(query.page ?? 1),
        pageSize: Number(query.pageSize ?? 20),
      });
      return { list: res?.items ?? [], total: res?.counts ?? 0 };
    } catch {
      // 失败由请求拦截器统一提示；此处返回空页避免表格残留旧数据
      return { list: [], total: 0 };
    }
  },
  cols: [
    { type: "selection", width: 46, align: "center", selectable: canSelectVillageRow },
    { prop: "id", label: "订单号", minWidth: 150, showOverflowTooltip: true },
    { prop: "receiver", label: "收件人", minWidth: 130, templet: "custom", slotName: "receiver" },
    { prop: "receiverAddress", label: "收件地址", minWidth: 200, showOverflowTooltip: true },
    {
      prop: "deliveryMode",
      label: "投递方式",
      width: 120,
      align: "center",
      templet: "custom",
      slotName: "deliveryMode",
    },
    { prop: "status", label: "状态", width: 90, align: "center", templet: "custom", slotName: "status" },
    { prop: "createTime", label: "下单时间", width: 170 },
    {
      prop: "dispatchFlag",
      label: "派件任务",
      width: 100,
      align: "center",
      templet: "custom",
      slotName: "dispatchFlag",
    },
  ],
};

function handleVillageQuery() {
  if (!villageId.value) {
    ElMessage.warning("请先选择村庄");
    return;
  }
  villageTableRef.value?.fetchPageData({}, true);
}

async function handleBatchAssign() {
  if (!batchCourierId.value) return;
  const selectedRows = (villageTableRef.value?.getSelectionData() ?? []) as VillagePendingOrder[];
  if (selectedRows.length === 0) {
    ElMessage.warning("请先勾选订单");
    return;
  }
  const picked = courierOptions.value.find((c) => c.userId === batchCourierId.value);
  const courierName = picked?.name || picked?.username || batchCourierId.value;
  try {
    await ElMessageBox.confirm(
      `将为 ${selectedRows.length} 个订单生成派件任务并指派给「${courierName}」，确认继续？`,
      "批量派单",
      { type: "warning", confirmButtonText: "确认派单", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  assigningBatch.value = true;
  try {
    const res = await PickupDispatchAPI.villageBatchAssign({
      courierId: batchCourierId.value,
      orderIds: selectedRows.map((r) => r.id),
    });
    const ok = res?.successCount ?? 0;
    const failures = res?.failures ?? [];
    if (failures.length > 0) {
      ElMessage.warning(
        `成功 ${ok} 单，失败 ${failures.length} 单：${failures.slice(0, 3).join("；")}${failures.length > 3 ? "…" : ""}`,
      );
    } else {
      ElMessage.success(`已生成 ${ok} 个派件任务`);
    }
    villageTableRef.value?.clearSelection();
    villageTableRef.value?.handleRefresh();
  } catch {
    // 失败已由请求拦截器统一提示，保留勾选态供重试
  } finally {
    assigningBatch.value = false;
  }
}

/** 自动派兜底（DIS-01 / D-43）：扫描超时未分配任务，同网点按负载选人指派；无候选人转待人工 */
const autoAssigning = ref(false);

async function handleAutoAssign() {
  try {
    await ElMessageBox.confirm(
      "将扫描创建超过 15 分钟仍未分配的取派任务，按同网点快递员负载自动指派；无可用候选人将转为「待人工分配」。确认执行？",
      "自动派兜底",
      { type: "warning", confirmButtonText: "立即兜底", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  autoAssigning.value = true;
  try {
    const res = await PickupDispatchAPI.autoAssign();
    const scanned = res?.scanned ?? 0;
    const assigned = res?.assigned ?? 0;
    const manual = res?.manualRequired ?? 0;
    const conflict = res?.conflict ?? 0;
    const failed = res?.failed ?? 0;
    if (scanned === 0) {
      ElMessage.info("当前没有超时未分配的任务");
    } else if (failed > 0) {
      ElMessage.warning(
        `已处理 ${scanned} 条：指派 ${assigned}，转待人工 ${manual}，冲突 ${conflict}，异常 ${failed}`,
      );
    } else {
      ElMessage.success(
        `已处理 ${scanned} 条：指派 ${assigned}，转待人工 ${manual}，冲突 ${conflict}`,
      );
    }
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示
  } finally {
    autoAssigning.value = false;
  }
}

onMounted(loadList);
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 取派件任务详情抽屉：各描述区块之间留白 */
.pickup-dispatch-detail__block {
  margin-top: var(--space-4);
}

/* 自定义区块标题：与 el-descriptions 默认标题视觉对齐（首个区块顶格） */
.pickup-dispatch-detail__title {
  margin: 0 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.pickup-dispatch-detail__block .pickup-dispatch-detail__title:first-child {
  margin-top: 0;
}

/* 任务进度步骤条：与描述区块视觉密度一致；已取消提示条与步骤条留白 */
.pickup-dispatch-detail__steps {
  margin: var(--space-2) 0 var(--space-1);
}

.pickup-dispatch-detail__cancel-alert {
  margin-bottom: var(--space-2);
}

/* 指派弹窗：任务概要两行小字 */
.assign-task-brief {
  margin-bottom: var(--space-3);
  font-size: var(--font-aux);
  line-height: 1.8;
  color: var(--el-text-color-secondary);
}

/* 按村批量派单：表单控件宽度（Element Plus 默认撑满，这里收齐一屏） */
.village-area {
  width: 260px;
}

.village-select {
  width: 220px;
}

/* 签收回单缩略图 */
.pod-thumb {
  width: 56px;
  height: 56px;
  margin: 0 var(--space-2) var(--space-2) 0;
  cursor: pointer;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-xs);
}
.pod-sign {
  width: 160px;
  height: 80px;
  cursor: pointer;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-xs);
}
</style>
