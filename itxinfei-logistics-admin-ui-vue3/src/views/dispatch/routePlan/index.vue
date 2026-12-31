<template>
  <div class="page-container">
    <el-alert
      class="route-hint"
      type="info"
      :closable="false"
      show-icon
      title="排线是把同一方向的多张待调度订单定成一条执行顺序：按「时效紧的在前、大件在前」排序，并带上线路预计里程。生成后是草稿，可取消；确认派车时点「指派」，会把整批明细按该顺序灌进配载确认并生成波次；已指派的排线可「撤回」，订单与司机作业单一并清干净。"
    />

    <el-alert
      v-if="pendingRecalcCount > 0"
      class="route-hint"
      type="warning"
      :closable="false"
      show-icon
      :title="`当前页有 ${pendingRecalcCount} 条排线出现更优路线建议，请在操作列点「确认」或「驳回」；超过确认窗口未处理会自动生效。`"
    />

    <el-card class="page-search" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form inline @submit.prevent>
            <el-form-item label="状态">
              <el-select v-model="query.status" class="route-status-select" clearable placeholder="全部状态">
                <el-option
                  v-for="item in statusOptions"
                  :key="item.value"
                  :label="item.label"
                  :value="item.value"
                />
              </el-select>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button :icon="Refresh" :loading="loading" @click="loadPlans">刷新</el-button>
          <el-button
            v-hasPerm="'dispatch:route:generate'"
            type="primary"
            :icon="Plus"
            @click="openGenerate"
          >
            生成排线
          </el-button>
        </div>
      </div>
    </el-card>

    <el-card class="page-content" shadow="never">
      <template #header>
        <span class="route-title">排线列表</span>
        <span class="route-sub">共 {{ total }} 条 · 点「详情」看执行顺序</span>
      </template>
      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="plans" class="page-table" border>
          <template #empty>
            <el-empty v-if="error" description="加载失败">
              <el-button type="primary" @click="loadPlans">重试</el-button>
            </el-empty>
            <el-empty v-else description="还没有排线，点右上角「生成排线」选一批待调度订单" />
          </template>
          <el-table-column label="排线编号" min-width="150" show-overflow-tooltip align="center">
            <template #default="scope">{{ (scope.row as RoutePlanRow).planNo || "-" }}</template>
          </el-table-column>
          <el-table-column label="起点 → 终点" min-width="150" align="center">
            <template #default="scope">
              {{ (scope.row as RoutePlanRow).startOrgId || "-" }}
              <span class="route-arrow">→</span>
              {{ (scope.row as RoutePlanRow).endOrgId || "-" }}
            </template>
          </el-table-column>
          <el-table-column label="订单数" width="70" align="center">
            <template #default="scope">{{ (scope.row as RoutePlanRow).orderCount ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="预计里程(km)" width="124" align="center">
            <template #default="scope">
              {{ (scope.row as RoutePlanRow).totalDistance != null ? (scope.row as RoutePlanRow).totalDistance : "-" }}
            </template>
          </el-table-column>
          <el-table-column label="路线版本" width="90" align="center">
            <template #default="scope">{{ (scope.row as RoutePlanRow).routeVersion ?? 1 }}</template>
          </el-table-column>
          <el-table-column label="状态" width="80" align="center">
            <template #default="scope">
              <el-tag :type="statusTag((scope.row as RoutePlanRow).status)" effect="plain">
                {{ statusLabel((scope.row as RoutePlanRow).status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="重算状态" width="100" align="center">
            <template #default="scope">
              <el-tag
                v-if="hasRecalcStatus((scope.row as RoutePlanRow).recalcStatus)"
                :type="recalcStatusTag((scope.row as RoutePlanRow).recalcStatus)"
                effect="plain"
              >
                {{ recalcStatusLabel((scope.row as RoutePlanRow).recalcStatus) }}
              </el-tag>
              <span v-else>-</span>
            </template>
          </el-table-column>
          <el-table-column label="指派车辆" width="100" align="center">
            <template #default="scope">{{ (scope.row as RoutePlanRow).assignTruckId || "-" }}</template>
          </el-table-column>
          <el-table-column label="创建时间" width="190" align="center">
            <template #default="scope">
              <span class="page-cell-nowrap">{{ formatTime((scope.row as RoutePlanRow).createTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="250" align="center">
            <template #default="scope">
              <el-button link type="primary" @click="openDetail((scope.row as RoutePlanRow).id)">详情</el-button>
              <el-button
                v-if="(scope.row as RoutePlanRow).status === 2"
                v-hasPerm="'dispatch:ops:rerun'"
                link
                type="primary"
                :disabled="recalcBusy[(scope.row as RoutePlanRow).id]"
                @click="handleRecalculate(scope.row as RoutePlanRow)"
              >
                重算
              </el-button>
              <el-button
                v-if="(scope.row as RoutePlanRow).recalcStatus === 1"
                v-hasPerm="'dispatch:ops:rerun'"
                link
                type="success"
                :disabled="recalcBusy[(scope.row as RoutePlanRow).id]"
                @click="handleConfirmRecalc(scope.row as RoutePlanRow)"
              >
                确认
              </el-button>
              <el-button
                v-if="(scope.row as RoutePlanRow).recalcStatus === 1"
                v-hasPerm="'dispatch:ops:rerun'"
                link
                type="danger"
                :disabled="recalcBusy[(scope.row as RoutePlanRow).id]"
                @click="handleRejectRecalc(scope.row as RoutePlanRow)"
              >
                驳回
              </el-button>
              <el-button
                v-if="(scope.row as RoutePlanRow).status === 1"
                v-hasPerm="'dispatch:route:assign'"
                link
                type="primary"
                @click="openAssign(scope.row as RoutePlanRow)"
              >
                指派
              </el-button>
              <el-button
                v-if="(scope.row as RoutePlanRow).status === 2"
                v-hasPerm="'dispatch:route:withdraw'"
                link
                type="warning"
                @click="handleWithdraw(scope.row as RoutePlanRow)"
              >
                撤回
              </el-button>
              <el-button
                v-if="(scope.row as RoutePlanRow).status === 1"
                v-hasPerm="'dispatch:route:cancel'"
                link
                type="danger"
                @click="handleCancel(scope.row as RoutePlanRow)"
              >
                取消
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
          @current-change="loadPlans"
        />
      </div>
    </el-card>

    <!-- 生成排线：从待调度订单里多选 -->
    <el-dialog
      v-model="generateVisible"
      title="生成排线"
      width="860px"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-alert
        class="route-hint"
        type="info"
        :closable="false"
        show-icon
        title="勾选同一方向的待调度订单，提交后自动匹配线路并按「时效紧在前、大件在前」排出顺序；线路取该线路档案上的预计里程。"
      />
      <div class="route-generate">
        <div class="route-generate__bar">
          <span class="route-sub">待调度订单 {{ boardOrders.length }} 条 · 已选 {{ selectedOrders.length }} 条</span>
          <el-button :icon="Refresh" :loading="boardLoading" size="small" @click="loadBoard">刷新</el-button>
        </div>
        <div class="page-table-wrapper">
          <AppTable
            v-loading="boardLoading"
            :data="boardOrders"
            class="page-table"
            border
            @selection-change="handleSelectionChange"
          >
            <template #empty>
              <el-empty v-if="boardError" description="加载失败">
                <el-button type="primary" @click="loadBoard">重试</el-button>
              </el-empty>
              <el-empty v-else description="当前没有待调度订单（需先处于网点入库状态）" />
            </template>
            <el-table-column type="selection" width="50" />
            <el-table-column label="订单号" min-width="170" show-overflow-tooltip align="center">
              <template #default="scope">{{ (scope.row as DispatchOrderPoint).orderNo || (scope.row as DispatchOrderPoint).id }}</template>
            </el-table-column>
            <el-table-column label="收件人" width="110" align="center">
              <template #default="scope">{{ (scope.row as DispatchOrderPoint).receiverName || "-" }}</template>
            </el-table-column>
            <el-table-column label="当前网点" min-width="150" show-overflow-tooltip align="center">
              <template #default="scope">{{ (scope.row as DispatchOrderPoint).currentOrgName || (scope.row as DispatchOrderPoint).currentOrgId || "-" }}</template>
            </el-table-column>
            <el-table-column label="件数" width="90" align="center">
              <template #default="scope">{{ (scope.row as DispatchOrderPoint).quantity ?? "-" }}</template>
            </el-table-column>
            <el-table-column label="总重(kg)" width="110" align="center">
              <template #default="scope">{{ (scope.row as DispatchOrderPoint).totalWeight ?? "-" }}</template>
            </el-table-column>
            <el-table-column label="总体积(m³)" width="110" align="center">
              <template #default="scope">{{ (scope.row as DispatchOrderPoint).totalVolume ?? "-" }}</template>
            </el-table-column>
          </AppTable>
        </div>
        <el-form class="route-remark" inline @submit.prevent>
          <el-form-item label="备注">
            <el-input v-model="remark" maxlength="200" show-word-limit placeholder="选填，会写进排线备注" />
          </el-form-item>
        </el-form>
      </div>
      <template #footer>
        <el-button @click="generateVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" :disabled="!selectedOrders.length" @click="submitGenerate">
          生成排线
        </el-button>
      </template>
    </el-dialog>

    <!-- 整批指派：选一辆已绑定司机的车，把整条排线按顺序灌进配载确认 -->
    <el-dialog
      v-model="assignVisible"
      title="整批指派"
      width="560px"
      append-to-body
      :close-on-click-modal="false"
    >
      <el-alert
        class="route-hint"
        type="info"
        :closable="false"
        show-icon
        :title="`排线 ${assignRow?.planNo ?? '-'} · 共 ${assignRow?.orderCount ?? 0} 单。指派后按排线顺序生成配载方案与波次，司机端按该顺序执行；已封签/发车的方案不能撤回。`"
      />
      <el-form class="route-assign" label-width="92px" @submit.prevent>
        <el-form-item label="承运车辆">
          <el-select
            v-model="selectedTruckId"
            class="route-truck-select"
            filterable
            remote
            reserve-keyword
            :remote-method="searchTrucks"
            :loading="assignLoading"
            placeholder="输入车牌搜索"
          >
            <el-option
              v-for="truck in truckOptions"
              :key="truck.id"
              :label="`${truck.licensePlate || truck.id}（准载 ${formatLoad(truck.allowableLoad)}）`"
              :value="truck.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="取车提示">
          <span class="route-sub">必须先在「车次管理」给该车辆绑定司机，否则指派会被拒绝。</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="assignVisible = false">取消</el-button>
        <el-button type="primary" :loading="assignSubmitting" :disabled="!selectedTruckId" @click="submitAssign">
          确定指派
        </el-button>
      </template>
    </el-dialog>

    <!-- 排线详情：顺序即执行顺序 -->
    <el-drawer v-model="detailVisible" title="排线详情" size="640px">
      <div v-loading="detailLoading" class="route-detail">
        <template v-if="detail">
          <el-descriptions :column="2" border>
            <el-descriptions-item label="排线编号">{{ detail.plan?.planNo || "-" }}</el-descriptions-item>
            <el-descriptions-item label="状态">
              <el-tag :type="statusTag(detail.plan?.status)" effect="plain">{{ statusLabel(detail.plan?.status) }}</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="起点机构">{{ detail.plan?.startOrgId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="终点机构">{{ detail.plan?.endOrgId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="订单数">{{ detail.plan?.orderCount ?? "-" }}</el-descriptions-item>
            <el-descriptions-item label="预计里程(km)">
              {{ detail.plan?.totalDistance != null ? detail.plan.totalDistance : "-" }}
            </el-descriptions-item>
            <el-descriptions-item label="指派车辆">{{ detail.plan?.assignTruckId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="指派时间">{{ formatTime(detail.plan?.assignTime) }}</el-descriptions-item>
            <el-descriptions-item label="配载方案">{{ detail.plan?.workPlanId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="运输任务">{{ detail.plan?.workTaskId || "-" }}</el-descriptions-item>
            <el-descriptions-item label="创建时间">{{ formatTime(detail.plan?.createTime) }}</el-descriptions-item>
            <el-descriptions-item label="路线版本">{{ detail.plan?.routeVersion ?? 1 }}</el-descriptions-item>
            <el-descriptions-item label="重算状态">
              <el-tag
                v-if="hasRecalcStatus(detail.plan?.recalcStatus)"
                :type="recalcStatusTag(detail.plan?.recalcStatus)"
                effect="plain"
              >
                {{ recalcStatusLabel(detail.plan?.recalcStatus) }}
              </el-tag>
              <span v-else>无建议</span>
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.plan?.recalcStatus === 1" label="建议线路">
              {{ detail.plan?.pendingLineId || "-" }}（{{ detail.plan?.pendingDistance ?? "-" }} km）
            </el-descriptions-item>
            <el-descriptions-item label="备注">{{ detail.plan?.remark || "-" }}</el-descriptions-item>
          </el-descriptions>

          <!-- 路线变更历史：调度追溯「这条排线换过几次线、每次为什么换」 -->
          <div class="route-versions">
            <div class="route-versions__title">路线变更历史</div>
            <div class="page-table-wrapper">
              <AppTable v-loading="versionsLoading" :data="versions" class="page-table" border>
                <template #empty>
                  <el-empty v-if="versionsError" description="历史加载失败">
                    <el-button type="primary" size="small" @click="retryVersions">重试</el-button>
                  </el-empty>
                  <el-empty v-else description="暂无路线变更记录" />
                </template>
                <el-table-column label="版本" width="80" align="center">
                  <template #default="scope">{{ (scope.row as RouteVersionRow).routeVersion ?? "-" }}</template>
                </el-table-column>
                <el-table-column label="线路变更" min-width="180" show-overflow-tooltip align="center">
                  <template #default="scope">
                    {{ (scope.row as RouteVersionRow).oldLineId || "-" }}
                    <span class="route-arrow">→</span>
                    {{ (scope.row as RouteVersionRow).newLineId || "-" }}
                  </template>
                </el-table-column>
                <el-table-column label="里程(km)" width="120" align="center">
                  <template #default="scope">
                    {{ (scope.row as RouteVersionRow).oldDistance ?? "-" }}
                    <span class="route-arrow">→</span>
                    {{ (scope.row as RouteVersionRow).newDistance ?? "-" }}
                  </template>
                </el-table-column>
                <el-table-column label="耗时(min)" width="130" align="center">
                  <template #default="scope">
                    {{ (scope.row as RouteVersionRow).oldEstimatedTime ?? "-" }}
                    <span class="route-arrow">→</span>
                    {{ (scope.row as RouteVersionRow).newEstimatedTime ?? "-" }}
                  </template>
                </el-table-column>
                <el-table-column label="触发原因" width="110" align="center">
                  <template #default="scope">{{ recalcReasonLabel((scope.row as RouteVersionRow).reason) }}</template>
                </el-table-column>
                <el-table-column label="触发方" width="90" align="center">
                  <template #default="scope">
                    {{ (scope.row as RouteVersionRow).triggeredBy === "DISPATCHER" ? "调度" : "系统" }}
                  </template>
                </el-table-column>
                <el-table-column label="时间" width="160" align="center">
                  <template #default="scope">
                    <span class="page-cell-nowrap">{{ formatTime((scope.row as RouteVersionRow).createTime) }}</span>
                  </template>
                </el-table-column>
              </AppTable>
            </div>
          </div>

          <div class="page-table-wrapper route-detail__table">
            <AppTable :data="detail.orders ?? []" class="page-table" border>
              <template #empty>
                <el-empty description="这条排线没有明细订单" />
              </template>
              <el-table-column label="顺序" width="80" align="center">
                <template #default="scope">{{ (scope.row as RoutePlanOrderRow).seq ?? "-" }}</template>
              </el-table-column>
              <el-table-column label="订单号" min-width="170" show-overflow-tooltip align="center">
                <template #default="scope">{{ (scope.row as RoutePlanOrderRow).orderNo || (scope.row as RoutePlanOrderRow).orderId || "-" }}</template>
              </el-table-column>
              <el-table-column label="收件人" width="110" align="center">
                <template #default="scope">{{ (scope.row as RoutePlanOrderRow).receiverName || "-" }}</template>
              </el-table-column>
              <el-table-column label="收件地址" min-width="220" show-overflow-tooltip align="center">
                <template #default="scope">{{ (scope.row as RoutePlanOrderRow).receiverAddress || "-" }}</template>
              </el-table-column>
            </AppTable>
          </div>
        </template>
        <el-empty v-else-if="!detailLoading" description="排线不存在或已被删除" />
      </div>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { Plus, Refresh } from "@element-plus/icons-vue";
import DispatchAPI, { type DispatchOrderPoint } from "@/api/dispatch";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import RoutePlanAPI, {
  type RoutePlanDetail,
  type RoutePlanOrderRow,
  type RoutePlanRow,
  type RoutePlanStatus,
} from "@/api/route-plan";
import DispatchOpsAPI, {
  type RouteRecalcResult,
  type RouteVersionRow,
} from "@/api/dispatch-ops";
import { onRouteUpdated } from "@/stores/vehicleLocation";

defineOptions({ name: "DispatchRoutePlan" });

const statusOptions: { value: RoutePlanStatus; label: string }[] = [
  { value: 1, label: "草稿" },
  { value: 2, label: "已指派" },
  { value: 3, label: "已取消" },
];

/** 重算状态展示（null/0=无建议不显示）；口径同后端 disp_route_plan.recalc_status */
const recalcStatusOptions: { value: number; label: string; tag: "warning" | "success" | "info" }[] = [
  { value: 1, label: "待确认", tag: "warning" },
  { value: 2, label: "已生效", tag: "success" },
  { value: 3, label: "已驳回", tag: "info" },
];

/** 当前页等待调度确认的排线数：驱动顶部提示条，避免「建议生成了但没人知道」 */
const pendingRecalcCount = computed(
  () => plans.value.filter((item) => item.recalcStatus === 1).length,
);

const query = reactive({ status: undefined as number | undefined, page: 1, pageSize: 10 });
const loading = ref(false);
const error = ref(false);
const plans = ref<RoutePlanRow[]>([]);
const total = ref(0);

const generateVisible = ref(false);
const boardLoading = ref(false);
const boardError = ref(false);
const boardOrders = ref<DispatchOrderPoint[]>([]);
const selectedOrders = ref<DispatchOrderPoint[]>([]);
const remark = ref("");
const submitting = ref(false);

const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<RoutePlanDetail | null>(null);

/** 路线变更历史（详情抽屉内；单独 loading，失败不影响排线明细展示） */
const versions = ref<RouteVersionRow[]>([]);
const versionsLoading = ref(false);
const versionsError = ref(false);

/** 行内动作进行中：key=排线id，避免「重算/确认」被重复点击 */
const recalcBusy = ref<Record<string, boolean>>({});

const assignVisible = ref(false);
const assignRow = ref<RoutePlanRow | null>(null);
const assignLoading = ref(false);
const assignSubmitting = ref(false);
const selectedTruckId = ref("");
const truckOptions = ref<TruckRecord[]>([]);

function statusLabel(status?: RoutePlanStatus): string {
  return statusOptions.find((item) => item.value === status)?.label ?? "未知";
}

function statusTag(status?: RoutePlanStatus): "success" | "warning" | "danger" | "info" {
  if (status === 2) return "success";
  if (status === 3) return "danger";
  if (status === 1) return "warning";
  return "info";
}

/** 重算状态文案：无建议（null/0）返回空串，列表不渲染标签 */
function recalcStatusLabel(recalcStatus?: number): string {
  return recalcStatusOptions.find((item) => item.value === recalcStatus)?.label ?? "";
}

function recalcStatusTag(recalcStatus?: number): "warning" | "success" | "info" | null {
  return recalcStatusOptions.find((item) => item.value === recalcStatus)?.tag ?? null;
}

/** 是否有可展示的重算状态（模板用它替代对 tag 的非空判断，避免给 el-tag 传 null） */
function hasRecalcStatus(recalcStatus?: number): boolean {
  return recalcStatusOptions.some((item) => item.value === recalcStatus);
}

/** 触发原因展示：DEVIATE_ROUTE/ETA_DEVIATION/MANUAL → 人话；未知原样返回 */
function recalcReasonLabel(reason?: string): string {
  if (!reason) return "-";
  if (reason === "DEVIATE_ROUTE") return "偏航偏离";
  if (reason === "ETA_DEVIATION") return "预计延误";
  if (reason === "MANUAL") return "手动触发";
  return reason;
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

function handleSizeChange(): void {
  query.page = 1;
  loadPlans();
}

async function loadPlans() {
  loading.value = true;
  error.value = false;
  try {
    const res = await RoutePlanAPI.page({
      page: query.page,
      pageSize: query.pageSize,
      status: query.status,
    });
    plans.value = res?.records ?? [];
    total.value = Number(res?.total ?? 0);
  } catch {
    error.value = true;
    plans.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function openGenerate() {
  generateVisible.value = true;
  remark.value = "";
  selectedOrders.value = [];
  if (!boardOrders.value.length) loadBoard();
}

async function loadBoard() {
  boardLoading.value = true;
  boardError.value = false;
  try {
    const res = await DispatchAPI.board();
    boardOrders.value = res?.orders ?? [];
  } catch {
    boardError.value = true;
    boardOrders.value = [];
  } finally {
    boardLoading.value = false;
  }
}

function handleSelectionChange(rows: DispatchOrderPoint[]) {
  selectedOrders.value = rows;
}

async function submitGenerate() {
  if (!selectedOrders.value.length) return;
  submitting.value = true;
  try {
    const result = await RoutePlanAPI.generate({
      orderIds: selectedOrders.value.map((item) => item.id),
      remark: remark.value.trim() || undefined,
    });
    ElMessage({
      type: "success",
      message: `已生成排线 ${result?.plan?.planNo ?? ""}，共 ${result?.orders?.length ?? 0} 单`,
    });
    generateVisible.value = false;
    query.page = 1;
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出，保留弹窗便于改选
  } finally {
    submitting.value = false;
  }
}

async function openDetail(id: string) {
  detail.value = null;
  detailLoading.value = true;
  versions.value = [];
  versionsError.value = false;
  versionsLoading.value = true;
  detailVisible.value = true;
  try {
    // 明细与路线历史独立请求：历史接口异常不能拖垮整个抽屉
    const [detailRes, versionRes] = await Promise.allSettled([
      RoutePlanAPI.detail(id),
      DispatchOpsAPI.routePlanVersions(id),
    ]);
    detail.value = detailRes.status === "fulfilled" ? detailRes.value : null;
    versions.value = versionRes.status === "fulfilled" ? (versionRes.value ?? []) : [];
    versionsError.value = versionRes.status === "rejected";
  } finally {
    detailLoading.value = false;
    versionsLoading.value = false;
  }
}

/** 历史加载失败后的重试：复用打开抽屉逻辑，重新拉明细与历史 */
function retryVersions() {
  const id = detail.value?.plan?.id;
  if (id) void openDetail(id);
}

/** 手动重算：结论由后端统一给出一句人话，前端只弹结果与刷新列表 */
async function handleRecalculate(row: RoutePlanRow) {
  const confirmed = await ElMessageBox.confirm(
    `按「${row.startOrgId || "-"} → ${row.endOrgId || "-"}」重新选路；只有新线路明显更优才会生成待确认建议，否则保持原线路。`,
    "手动重算",
    { confirmButtonText: "开始重算", cancelButtonText: "取消", type: "info" },
  )
    .then(() => true)
    .catch(() => false);
  if (!confirmed) return;

  recalcBusy.value[row.id] = true;
  try {
    const result = (await DispatchOpsAPI.routePlanRecalculate(row.id)) as RouteRecalcResult | undefined;
    ElMessage({
      type: result?.status === "PENDING" ? "success" : "info",
      message: result?.message || "已触发重算",
    });
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    recalcBusy.value[row.id] = false;
  }
}

async function handleConfirmRecalc(row: RoutePlanRow) {
  const confirmed = await ElMessageBox.confirm(
    `采用建议线路（${row.pendingLineId || "-"}，${row.pendingDistance ?? "-"} km）？确认后立即生效，路线版本 +1 并推送给调度大屏。`,
    "确认路线建议",
    { confirmButtonText: "确认生效", cancelButtonText: "再想想", type: "warning" },
  )
    .then(() => true)
    .catch(() => false);
  if (!confirmed) return;

  recalcBusy.value[row.id] = true;
  try {
    await DispatchOpsAPI.routePlanRecalcConfirm(row.id);
    ElMessage.success("路线建议已生效");
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    recalcBusy.value[row.id] = false;
  }
}

async function handleRejectRecalc(row: RoutePlanRow) {
  const reason = await ElMessageBox.prompt("驳回原因（写进排线备注，便于事后追溯）", "驳回路线建议", {
    confirmButtonText: "确定驳回",
    cancelButtonText: "关闭",
    inputPlaceholder: "如：原线路司机更熟、建议线路限行",
    inputValue: "",
  })
    .then((value) => value.value)
    .catch(() => null);
  if (reason === null) return;

  recalcBusy.value[row.id] = true;
  try {
    await DispatchOpsAPI.routePlanRecalcReject(row.id, reason.trim());
    ElMessage.success("已驳回该建议，保留原线路");
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  } finally {
    recalcBusy.value[row.id] = false;
  }
}

async function handleCancel(row: RoutePlanRow) {
  const reason = await ElMessageBox.prompt("取消原因（写进排线备注）", "取消排线", {
    confirmButtonText: "确定取消",
    cancelButtonText: "关闭",
    inputPlaceholder: "如：货主临时改期",
    inputValue: "",
  })
    .then((value) => value.value)
    .catch(() => null);
  if (reason === null) return;
  try {
    await RoutePlanAPI.cancel(row.id, reason.trim());
    ElMessage.success("排线已取消");
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  }
}

/** 准载重量展示：后端落库 kg，超过 1000 折吨，避免出现「8000」这种要心算的数字 */
function formatLoad(value?: number): string {
  if (value === undefined || value === null) return "-";
  return value >= 1000 ? `${(value / 1000).toFixed(1)}t` : `${value}kg`;
}

async function openAssign(row: RoutePlanRow) {
  assignRow.value = row;
  selectedTruckId.value = "";
  truckOptions.value = [];
  assignVisible.value = true;
  await searchTrucks("");
}

/** 车辆下拉远程搜索（车牌模糊），与调度工作台同口径 */
async function searchTrucks(keyword: string) {
  assignLoading.value = true;
  try {
    const res = await TruckAPI.page({
      page: 1,
      pageSize: 50,
      licensePlate: keyword?.trim() || undefined,
    });
    truckOptions.value = res?.items ?? [];
  } catch {
    // 搜索失败由拦截器统一提示，选项清空避免残留上次结果
    truckOptions.value = [];
  } finally {
    assignLoading.value = false;
  }
}

async function submitAssign() {
  if (!assignRow.value || !selectedTruckId.value) return;
  assignSubmitting.value = true;
  try {
    const result = await RoutePlanAPI.assign(assignRow.value.id, { truckId: selectedTruckId.value });
    ElMessage.success(`已整批指派：波次 ${result?.waveNo ?? "-"}，共 ${result?.orderCount ?? 0} 单`);
    assignVisible.value = false;
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出（含后端给出的重试/人工处理指引）
  } finally {
    assignSubmitting.value = false;
  }
}

async function handleWithdraw(row: RoutePlanRow) {
  const reason = await ElMessageBox.prompt("撤回原因（写进排线备注）", "整批撤回", {
    confirmButtonText: "确定撤回",
    cancelButtonText: "关闭",
    inputPlaceholder: "如：车辆临时故障",
    inputValue: "",
  })
    .then((value) => value.value)
    .catch(() => null);
  if (reason === null) return;
  try {
    await RoutePlanAPI.withdraw(row.id, reason.trim());
    ElMessage.success("已整批撤回：司机作业单已作废、订单回到网点入库、排线回到草稿");
    await loadPlans();
  } catch {
    // 失败提示由 request 拦截器统一弹出
  }
}

onMounted(loadPlans);

/** 取消 route_updated 订阅（页面卸载时；SSE 连接由全局实时推送单例持有，不随页面关闭） */
let offRouteUpdated: (() => void) | null = null;

// 路线改道帧（M3《113》§SPEC-3.2.1）：收到生效帧即刷新列表，省去手动「刷新」。
// 轻提示由主布局统一弹，这里只负责数据刷新。
onMounted(() => {
  offRouteUpdated = onRouteUpdated((frame) => {
    if (!frame || frame.routeVersion == null) return;
    void loadPlans();
  });
});

onUnmounted(() => {
  offRouteUpdated?.();
  offRouteUpdated = null;
});
</script>

<style scoped>
.route-hint {
  flex-shrink: 0;
}

.route-status-select {
  width: 180px;
}

.route-title {
  font-weight: var(--font-weight-semibold);
}

.route-sub {
  margin-left: var(--space-2);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.route-arrow {
  margin: 0 var(--space-1);
  color: var(--el-text-color-placeholder);
}

.route-generate__bar {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
}

.route-remark {
  margin-top: var(--space-3);
}

.route-truck-select {
  width: 260px;
}

.route-versions {
  margin-top: var(--space-4);
}

.route-versions__title {
  margin-bottom: var(--space-2);
  font-weight: var(--font-weight-semibold);
}

.route-detail__table {
  margin-top: var(--space-4);
}
</style>
