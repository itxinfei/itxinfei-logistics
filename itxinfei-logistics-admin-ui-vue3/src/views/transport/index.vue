<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="运单号" prop="id">
          <el-input v-model="query.id" placeholder="请输入运单号" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="运单状态" prop="status">
          <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w160">
            <el-option
              v-for="item in ORDER_STATUS_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="寄件人" prop="senderName">
          <el-input v-model="query.senderName" placeholder="寄件人姓名" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="寄件电话" prop="senderPhone">
          <el-input v-model="query.senderPhone" placeholder="寄件人电话" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <!-- 批量操作条：与全站一致放在表格上方（原先在表格下方、分页上方，视觉上像被表格压住的一行） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-button
            v-hasPerm="['transport:merge']"
            :type="selectedRows.length >= 2 ? 'primary' : 'default'"
            :disabled="selectedRows.length < 2"
            @click="openMerge"
          >合单（已选 {{ selectedRows.length }}）</el-button>
          <el-button v-hasPerm="['transport:merge']" @click="openLog">拆合留痕</el-button>
          <span class="page-toolbar__tip">仅待调度运单可参与合拆；合单校验口径：同目的网点 + 同收件区县（后台可配）</span>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable
          v-loading="loading"
          :data="list"
          class="page-table"
          border
          @selection-change="handleSelectionChange"
        >
          <el-table-column v-if="!isMobile" type="selection" width="42" :selectable="rowSelectable" />
          <el-table-column prop="id" label="运单号" :min-width="isMobile ? 132 : 155" show-overflow-tooltip align="center">
            <template #default="scope">
              <div class="page-cell-nowrap">{{ scope.row.id }}</div>
              <!-- 手机端精简列：收件人、调度状态、时间并入主列副标题；桌面端不渲染 -->
              <div v-if="isMobile" class="page-text-sub">
                {{ scope.row.order?.receiverName || "-" }}<template v-if="scope.row.order?.receiverPhone"> · {{ displayPhone(scope.row.order.receiverPhone) }}</template>
              </div>
              <div v-if="isMobile" class="page-text-sub">
                {{ schedulingStatusLabel(scope.row.schedulingStatus) }} · {{ formatShortTime(scope.row.createTime) }}
              </div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="寄件人" min-width="130" align="center">
            <template #default="scope">
              <div>{{ scope.row.order?.senderName || "-" }}</div>
              <div class="page-text-sub">{{ displayPhone(scope.row.order?.senderPhone) }}</div>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="收件人" min-width="130" align="center">
            <template #default="scope">
              <div>{{ scope.row.order?.receiverName || "-" }}</div>
              <div class="page-text-sub">{{ displayPhone(scope.row.order?.receiverPhone) }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="status" label="运单状态" :width="isMobile ? 84 : 100" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)">{{ statusLabel(scope.row.status) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="schedulingStatus" label="调度状态" width="116" align="center">
            <template #default="scope">
              <el-tag :type="schedulingTagType(scope.row.schedulingStatus)" effect="plain">
                {{ schedulingStatusLabel(scope.row.schedulingStatus) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" label="拆合状态" width="100" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.mergeStatus === 'merged'" type="success" effect="plain">主单</el-tag>
              <el-tag v-else-if="scope.row.mergeStatus === 'split_child'" type="warning" effect="plain">子单</el-tag>
              <el-tag
                v-else-if="scope.row.aggregateStatus"
                :type="aggregateTagType(scope.row.aggregateStatus)"
                effect="plain"
              >{{ aggregateStatusLabel(scope.row.aggregateStatus) }}</el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column v-if="!isMobile" prop="createTime" label="创建时间" width="165" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ scope.row.createTime || "-" }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" :width="isMobile ? 96 : 150" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row as TransportOrderRecord)">详情</el-button>
                <el-button
                  v-if="canSplitOrder(scope.row as TransportOrderRecord)"
                  v-hasPerm="['order:split']"
                  type="primary"
                  link
                  size="small"
                  @click="openSplitOrder(scope.row as TransportOrderRecord)"
                >拆件</el-button>
                <el-button
                  v-if="scope.row.mergeStatus === 'merged'"
                  v-hasPerm="['transport:split']"
                  type="warning"
                  link
                  size="small"
                  @click="openSplit(scope.row as TransportOrderRecord)"
                >拆单</el-button>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无运单" :image-size="60" />
          </template>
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

    <!-- 合单弹窗 -->
    <el-dialog v-model="mergeVisible" title="运单合单" width="560px" append-to-body destroy-on-close>
      <el-alert
        type="info" :closable="false" class="merge-alert"
        title="将选中的待调度运单归入一个主运单统一调度；校验口径：同目的网点 + 同收件区县" />
      <el-form label-width="90px" @submit.prevent>
        <el-form-item label="已选运单">
          <div class="merge-list">
            <div v-for="row in selectedRows" :key="row.id" class="merge-list__item">
              <el-radio v-model="mergeMainId" :value="row.id">{{ row.id }}</el-radio>
            </div>
          </div>
        </el-form-item>
        <el-form-item label="主运单">
          <span class="merge-main-id">{{ mergeMainId || "请选择主运单" }}</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="mergeVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="!mergeMainId" @click="submitMerge">确定合单</el-button>
      </template>
    </el-dialog>

    <!-- 拆件弹窗（一单多运单，ORD-05） -->
    <el-dialog v-model="splitVisible" title="运单拆件" width="620px" append-to-body destroy-on-close>
      <el-alert
        type="info" :closable="false" class="merge-alert"
        title="将父运单拆为多张子运单（一单多运单）；子单件数/重量合计须与订单申报值一致（后台可配严格/告警）" />
      <el-form label-width="90px" @submit.prevent>
        <el-form-item label="父运单">
          <span class="merge-main-id">{{ splitParent?.id }}</span>
        </el-form-item>
        <el-form-item label="子单明细">
          <div class="split-children">
            <div v-for="(child, idx) in splitChildren" :key="idx" class="split-children__row">
              <span class="split-children__idx">子单 {{ idx + 1 }}</span>
              <el-input-number
                v-model="child.quantity"
                :min="1"
                :step="1"
                :precision="0"
                controls-position="right"
                class="split-input"
              />
              <el-input-number
                v-model="child.weight"
                :min="0.001"
                :step="0.1"
                :precision="3"
                controls-position="right"
                class="split-input"
              />
              <el-button type="danger" link :disabled="splitChildren.length <= 2" @click="removeSplitChild(idx)">移除</el-button>
            </div>
            <el-button
              link
              type="primary"
              :disabled="splitChildren.length >= MAX_SPLIT_CHILDREN"
              @click="addSplitChild"
            >+ 增加子单</el-button>
            <span class="split-children__tip">件数 / 重量(kg)；至少 2 张子单，最多 {{ MAX_SPLIT_CHILDREN }} 张</span>
          </div>
        </el-form-item>
        <el-form-item label="拆件原因">
          <el-input
            v-model="splitReason"
            type="textarea"
            :rows="2"
            maxlength="255"
            show-word-limit
            placeholder="拆件原因（默认必填，落留痕）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="splitVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitSplitOrder">确定拆件</el-button>
      </template>
    </el-dialog>

    <!-- 拆合留痕弹窗（ORD-05） -->
    <el-dialog v-model="logVisible" title="拆合留痕" width="760px" append-to-body destroy-on-close>
      <div v-loading="logLoading" class="log-wrapper">
        <AppTable :data="logList" border size="small">
          <el-table-column label="时间" prop="createTime" width="160" align="center" />
          <el-table-column label="类型" width="90" align="center">
            <template #default="scope">{{ scope.row.opType === 1 ? "合单" : "拆单/拆件" }}</template>
          </el-table-column>
          <el-table-column label="主运单" prop="mainOrderId" min-width="130" align="center" show-overflow-tooltip />
          <el-table-column label="成员运单" prop="memberOrderId" min-width="130" align="center" show-overflow-tooltip />
          <el-table-column label="操作人" prop="operatorName" width="100" align="center" />
          <el-table-column label="原因/备注" prop="remark" min-width="180" show-overflow-tooltip />
          <template #empty>
            <el-empty description="暂无拆合留痕" :image-size="60" />
          </template>
        </AppTable>
        <div class="log-pagination">
          <el-pagination
            v-model:current-page="logQuery.page"
            v-model:page-size="logQuery.pageSize"
            :page-sizes="[10, 20, 50]"
            :total="logTotal"
            background
            layout="total, sizes, prev, pager, next"
            @size-change="handleLogSizeChange"
            @current-change="loadLog"
          />
        </div>
      </div>
    </el-dialog>

    <!-- 运单详情 -->
    <el-drawer v-model="detailVisible" title="运单详情" size="660px">
      <div v-loading="detailLoading" class="transport-detail">
        <el-result v-if="detailError" icon="error" title="详情加载失败" sub-title="请检查网络后重试">
          <template #extra>
            <el-button type="primary" @click="reloadDetail">重新加载</el-button>
          </template>
        </el-result>
        <template v-else-if="detail">
          <el-descriptions title="基本信息" :column="2" border>
            <el-descriptions-item label="运单号" :span="2">{{ detail.id }}</el-descriptions-item>
            <el-descriptions-item label="运单状态">
              <el-tag :type="statusTagType(detail.status)">{{ statusLabel(detail.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="调度状态">
              <el-tag :type="schedulingTagType(detail.schedulingStatus)" effect="plain">
                {{ schedulingStatusLabel(detail.schedulingStatus) }}
              </el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="创建时间" :span="2">{{ detail.createTime || "-" }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="寄件信息" :column="2" border class="transport-detail__block">
            <el-descriptions-item label="寄件人">{{ detail.order?.senderName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="电话">{{ displayPhone(detail.order?.senderPhone) }}</el-descriptions-item>
            <el-descriptions-item label="所在地区" :span="2">{{ senderArea }}</el-descriptions-item>
            <el-descriptions-item label="详细地址" :span="2">{{ (detail.order?.senderAddress || "-") }}</el-descriptions-item>
          </el-descriptions>

          <el-descriptions title="收件信息" :column="2" border class="transport-detail__block">
            <el-descriptions-item label="收件人">{{ detail.order?.receiverName || "-" }}</el-descriptions-item>
            <el-descriptions-item label="电话">{{ displayPhone(detail.order?.receiverPhone) }}</el-descriptions-item>
            <el-descriptions-item label="所在地区" :span="2">{{ receiverArea }}</el-descriptions-item>
            <el-descriptions-item label="详细地址" :span="2">{{ (detail.order?.receiverAddress || "-") }}</el-descriptions-item>
          </el-descriptions>

          <div
            v-for="item in pickupDispatchBlocks"
            :key="item.title"
            class="transport-detail__block"
          >
            <div class="transport-detail__title">{{ item.title }}</div>
            <el-descriptions :column="2" border>
              <el-descriptions-item label="任务编号">{{ item.task.id }}</el-descriptions-item>
              <el-descriptions-item label="任务状态">{{ pickupTaskStatusLabel(item.task.status) }}</el-descriptions-item>
              <el-descriptions-item label="所属网点">{{ item.task.agency?.name || "-" }}</el-descriptions-item>
              <el-descriptions-item label="分配状态">{{ assignedStatusLabel(item.task.assignedStatus) }}</el-descriptions-item>
              <el-descriptions-item label="快递员">{{ item.task.courier?.name || "-" }}</el-descriptions-item>
              <el-descriptions-item label="快递员电话">{{ displayPhone(item.task.courier?.mobile) }}</el-descriptions-item>
              <el-descriptions-item label="预计开始">{{ item.task.estimatedStartTime || "-" }}</el-descriptions-item>
              <el-descriptions-item label="实际开始">{{ item.task.actualStartTime || "-" }}</el-descriptions-item>
              <el-descriptions-item label="备注" :span="2">{{ item.task.mark || "-" }}</el-descriptions-item>
            </el-descriptions>
          </div>

          <div v-if="detail.taskTransports?.length" class="transport-detail__block">
            <div class="transport-detail__title">运输信息（{{ detail.taskTransports.length }}）</div>
            <AppTable :data="detail.taskTransports" border size="small">
              <el-table-column label="任务号" prop="id" min-width="150" show-overflow-tooltip align="center"/>
              <el-table-column label="车次" min-width="120" show-overflow-tooltip align="center">
                <template #default="scope">{{ scope.row.transportTrips?.name || "-" }}</template>
              </el-table-column>
              <el-table-column label="车牌" min-width="100" align="center">
                <template #default="scope">{{ scope.row.truck?.licensePlate || "-" }}</template>
              </el-table-column>
              <el-table-column label="状态" width="90" align="center">
                <template #default="scope">
                  <el-tag :type="taskStatusTagType(scope.row.status)" size="small">
                    {{ taskStatusLabel(scope.row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="计划发车" prop="planDepartureTime" width="160" align="center"/>
            </AppTable>
          </div>
        </template>
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import { useIsMobile } from "@/layouts/composables/useLayoutDevice";
import { formatShortTime } from "@/utils/format";
import { overlayDict } from "@/utils/dict-overlay";
import { displayPhone } from "@/utils/phone-display";
import { ElMessage, ElMessageBox } from "element-plus";
import TransportOrderAPI from "@/api/transport-order";
import {
  TransportOrderStatus,
  SchedulingStatus,
  type TransportOrderRecord,
  type TransportOrderDetail,
  type TransportOrderPageQuery,
  type TaskPickupDispatch,
  type SplitMergeLogRecord,
} from "@/api/transport-order";
import { AssignedStatus, TransportTaskStatus } from "@/api/transport-task";

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 运单状态选项（搜索下拉 + 标签）；中文名可被后台字典 transport_order_status 覆盖 */
const ORDER_STATUS_OPTIONS_BASE: { value: TransportOrderStatus; label: string; type: TagType }[] = [
  { value: TransportOrderStatus.CREATED, label: "新建", type: "warning" },
  { value: TransportOrderStatus.LOADED, label: "已装车", type: "primary" },
  { value: TransportOrderStatus.ARRIVED, label: "到达", type: "primary" },
  { value: TransportOrderStatus.AT_TERMINAL, label: "到达终端网点", type: "primary" },
  { value: TransportOrderStatus.RECEIVED, label: "已签收", type: "success" },
  { value: TransportOrderStatus.REJECTED, label: "拒收", type: "danger" },
];

const ORDER_STATUS_OPTIONS = computed(() => overlayDict("transport_order_status", ORDER_STATUS_OPTIONS_BASE));

const statusLabel = (status?: number) =>
  ORDER_STATUS_OPTIONS.value.find((item) => item.value === status)?.label ?? "未知";
const statusTagType = (status?: number): TagType =>
  ORDER_STATUS_OPTIONS.value.find((item) => item.value === status)?.type ?? "info";

/** 调度状态仅展示，不作为查询条件（后端 TransportOrderQueryDTO 不支持） */
const schedulingStatusLabel = (status?: number) =>
  ({ [SchedulingStatus.PENDING]: "待调度", [SchedulingStatus.NO_LINE]: "未匹配到线路", [SchedulingStatus.SCHEDULED]: "已调度" } as Record<number, string>)[
    status ?? -1
  ] ?? "-";
const schedulingTagType = (status?: number): TagType =>
  status === SchedulingStatus.SCHEDULED ? "success" : status === SchedulingStatus.NO_LINE ? "danger" : "warning";

/** 取派件任务相关文案 */
const pickupTaskStatusLabel = (status?: number) =>
  ({
    [TransportTaskStatus.PENDING]: "待执行",
    [TransportTaskStatus.PROCESSING]: "进行中",
    [TransportTaskStatus.TO_CONFIRM]: "待确认",
    [TransportTaskStatus.FINISHED]: "已完成",
    [TransportTaskStatus.CANCELLED]: "已取消",
  } as Record<number, string>)[status ?? -1] ?? "-";
const assignedStatusLabel = (status?: number) =>
  ({
    [AssignedStatus.UNASSIGNED]: "待分配",
    [AssignedStatus.ASSIGNED]: "已分配",
    [AssignedStatus.MANUAL]: "待人工分配",
  } as Record<number, string>)[status ?? -1] ?? "-";

/** 运输任务状态文案/标签（运输信息表）：取值一律来自 api/transport-task 枚举，不再硬编码数字 */
const TASK_STATUS_META: Record<number, { label: string; type: TagType }> = {
  [TransportTaskStatus.PENDING]: { label: "待执行", type: "warning" },
  [TransportTaskStatus.PROCESSING]: { label: "进行中", type: "primary" },
  [TransportTaskStatus.TO_CONFIRM]: { label: "待确认", type: "warning" },
  [TransportTaskStatus.FINISHED]: { label: "已完成", type: "success" },
  [TransportTaskStatus.CANCELLED]: { label: "已取消", type: "info" },
};
const taskStatusLabel = (status?: number) => TASK_STATUS_META[status ?? -1]?.label ?? "-";
const taskStatusTagType = (status?: number): TagType => TASK_STATUS_META[status ?? -1]?.type ?? "info";

/** 表单查询条件（扁平，提交时寄件字段组装进 order 子对象） */
const query = ref<{
  page: number;
  pageSize: number;
  id?: string;
  status?: number;
  senderName?: string;
  senderPhone?: string;
}>({ page: 1, pageSize: 10 });

/** 组装请求体：寄件人/电话放进 order，空值剔除 */
function buildPayload(): TransportOrderPageQuery {
  const payload: TransportOrderPageQuery = {
    page: query.value.page,
    pageSize: query.value.pageSize,
  };
  if (query.value.id) payload.id = query.value.id;
  if (query.value.status != null) payload.status = query.value.status;
  if (query.value.senderName || query.value.senderPhone) {
    payload.order = {
      senderName: query.value.senderName || undefined,
      senderPhone: query.value.senderPhone || undefined,
    };
  }
  return payload;
}

/** 查询与列表状态 */
const isMobile = useIsMobile();
const loading = ref(false);
const loadError = ref(false);
const list = ref<TransportOrderRecord[]>([]);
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
    const res = await TransportOrderAPI.page(buildPayload());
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

/** 多选：仅待调度且未参与合并的运单可选 */
const selectedRows = ref<TransportOrderRecord[]>([]);

function rowSelectable(row: TransportOrderRecord): boolean {
  return row.schedulingStatus === SchedulingStatus.PENDING && (row.mergeStatus ?? "normal") === "normal";
}

function handleSelectionChange(rows: TransportOrderRecord[]) {
  selectedRows.value = rows;
  // 选择集变化时清掉可能已失效的主单选择
  if (mergeMainId.value && !rows.some((r) => r.id === mergeMainId.value)) {
    mergeMainId.value = "";
  }
}

/** 合单 */
const mergeVisible = ref(false);
const submitting = ref(false);
const mergeMainId = ref("");

function openMerge() {
  mergeMainId.value = "";
  mergeVisible.value = true;
}

async function submitMerge() {
  if (!mergeMainId.value) return;
  const childIds = selectedRows.value.map((r) => r.id).filter((id) => id !== mergeMainId.value);
  if (childIds.length === 0) {
    ElMessage.warning("请至少再选择一个子运单");
    return;
  }
  submitting.value = true;
  try {
    await TransportOrderAPI.merge(mergeMainId.value, childIds);
    ElMessage.success("合单成功");
    mergeVisible.value = false;
    selectedRows.value = [];
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/** 拆单（解除合并组） */
async function openSplit(row: TransportOrderRecord) {
  try {
    await ElMessageBox.confirm(
      `将解除运单 ${row.id} 的合并组，组内全部运单还原为普通运单。是否继续？`,
      "运单拆单",
      { type: "warning", confirmButtonText: "确定拆单", cancelButtonText: "取消" },
    );
  } catch {
    return;
  }
  submitting.value = true;
  try {
    await TransportOrderAPI.split(row.id);
    ElMessage.success("拆单成功");
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示，保留列表供刷新重试
  } finally {
    submitting.value = false;
  }
}

/** 父单聚合展示态（ORD-05 aggregate_status）：1 进行中 / 5 已签收 / 6 拒收 / 7 部分拒收 */
const AGGREGATE_STATUS_META: Record<number, { label: string; type: TagType }> = {
  1: { label: "进行中", type: "info" },
  5: { label: "已签收", type: "success" },
  6: { label: "拒收", type: "danger" },
  7: { label: "部分拒收", type: "warning" },
};
const aggregateStatusLabel = (status?: number) => AGGREGATE_STATUS_META[status ?? -1]?.label ?? "-";
const aggregateTagType = (status?: number): TagType => AGGREGATE_STATUS_META[status ?? -1]?.type ?? "info";

/** 拆件（一单多运单，ORD-05）：仅待调度、未参与合单、且本身不是子单的运单可拆 */
const MAX_SPLIT_CHILDREN = 10;
const splitVisible = ref(false);
const splitParent = ref<TransportOrderRecord>();
const splitChildren = ref<{ quantity: number; weight: number }[]>([]);
const splitReason = ref("");

function canSplitOrder(row: TransportOrderRecord): boolean {
  return (
    row.schedulingStatus === SchedulingStatus.PENDING &&
    (row.mergeStatus ?? "normal") === "normal" &&
    !row.parentId
  );
}

function openSplitOrder(row: TransportOrderRecord) {
  splitParent.value = row;
  splitChildren.value = [
    { quantity: 1, weight: 1 },
    { quantity: 1, weight: 1 },
  ];
  splitReason.value = "";
  splitVisible.value = true;
}

function addSplitChild() {
  if (splitChildren.value.length < MAX_SPLIT_CHILDREN) {
    splitChildren.value.push({ quantity: 1, weight: 1 });
  }
}

function removeSplitChild(idx: number) {
  if (splitChildren.value.length <= 2) return;
  splitChildren.value.splice(idx, 1);
}

async function submitSplitOrder() {
  if (!splitParent.value) return;
  const invalid = splitChildren.value.some(
    (child) => !child.quantity || child.quantity <= 0 || !child.weight || child.weight <= 0,
  );
  if (invalid) {
    ElMessage.warning("子单件数与重量必须大于 0");
    return;
  }
  submitting.value = true;
  try {
    await TransportOrderAPI.splitOrder(splitParent.value.id, {
      reason: splitReason.value.trim() || undefined,
      children: splitChildren.value.map((child) => ({ quantity: child.quantity, weight: child.weight })),
    });
    ElMessage.success("拆件成功");
    splitVisible.value = false;
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示（含数量合计不符等 400），保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/** 拆合留痕（ORD-05）：分页查询操作人与原因 */
const logVisible = ref(false);
const logLoading = ref(false);
const logList = ref<SplitMergeLogRecord[]>([]);
const logTotal = ref(0);
const logQuery = ref({ page: 1, pageSize: 10 });

async function loadLog() {
  logLoading.value = true;
  try {
    const res = await TransportOrderAPI.splitMergeLog({
      page: logQuery.value.page,
      pageSize: logQuery.value.pageSize,
    });
    logList.value = res?.items ?? [];
    logTotal.value = res?.counts ?? 0;
  } catch {
    logList.value = [];
    logTotal.value = 0;
  } finally {
    logLoading.value = false;
  }
}

function handleLogSizeChange() {
  logQuery.value.page = 1;
  loadLog();
}

function openLog() {
  logQuery.value = { page: 1, pageSize: 10 };
  logVisible.value = true;
  loadLog();
}

/** 详情 */
const detailVisible = ref(false);
const detailLoading = ref(false);
const detailError = ref(false);
const detail = ref<TransportOrderDetail>();
/** 当前查看的行：详情失败时供"重新加载"复用 */
const detailRow = ref<TransportOrderRecord>();

async function openDetail(row: TransportOrderRecord) {
  detailRow.value = row;
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = undefined;
  detailError.value = false;
  try {
    detail.value = await TransportOrderAPI.getDetail(row.id);
  } catch {
    // 抽屉内展示错误态与重试入口，错误 toast 由拦截器统一处理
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

const joinArea = (...areas: ({ name?: string } | undefined)[]) =>
  areas.map((area) => area?.name).filter(Boolean).join(" / ") || "-";
const senderArea = computed(() =>
  joinArea(detail.value?.order?.senderProvince, detail.value?.order?.senderCity, detail.value?.order?.senderCounty)
);
const receiverArea = computed(() =>
  joinArea(detail.value?.order?.receiverProvince, detail.value?.order?.receiverCity, detail.value?.order?.receiverCounty)
);

/** 详情中的取件/派件任务块 */
const pickupDispatchBlocks = computed(() => {
  const blocks: { title: string; task: TaskPickupDispatch }[] = [];
  if (detail.value?.taskPickup) {
    blocks.push({ title: "取件任务", task: detail.value.taskPickup });
  }
  if (detail.value?.taskDispatch) {
    blocks.push({ title: "派件任务", task: detail.value.taskDispatch });
  }
  return blocks;
});

onMounted(loadList);
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 运单详情抽屉：容器作为 loading 遮罩的定位上下文；各描述区块之间留白；自定义区块标题与 el-descriptions 默认标题视觉对齐 */
.transport-detail {
  position: relative;
  min-height: 100%;
}

.transport-detail__block {
  margin-top: var(--space-4);
}

.transport-detail__title {
  margin: var(--space-4) 0 var(--space-3);
  font-size: var(--font-body);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

/* 底部合拆操作栏：与表格间距统一走 --page-gap（与标准页 toolbar→表格 10px 一致，勿硬编码） */
.page-toolbar {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  margin-top: var(--page-gap);
}

.page-toolbar__tip {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.merge-alert {
  margin-bottom: var(--space-4);
}

.merge-list {
  width: 100%;
  max-height: 200px;
  overflow-y: auto;
}

.merge-main-id {
  font-weight: var(--font-weight-semibold);
  color: var(--el-color-primary);
}

/* 拆件弹窗：子单明细行（件数/重量） */
.split-children {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  width: 100%;
}

.split-children__row {
  display: flex;
  gap: var(--space-2);
  align-items: center;
}

.split-children__idx {
  width: 56px;
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.split-children__tip {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.split-input {
  width: 120px;
}

/* 拆合留痕弹窗 */
.log-wrapper {
  position: relative;
  min-height: 200px;
}

.log-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: var(--space-3);
}
</style>
