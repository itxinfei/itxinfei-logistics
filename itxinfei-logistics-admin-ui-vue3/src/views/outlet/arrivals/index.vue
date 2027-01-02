<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar outlet-arrivals__toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="自提点" prop="orgId">
              <OutletOrgSelect v-model="query.orgId" />
            </el-form-item>
            <el-form-item label="订单状态" prop="statusList">
              <el-select
                v-model="query.statusList"
                multiple
                collapse-tags
                collapse-tags-tooltip
                placeholder="全部状态"
                clearable
                class="field-w200"
              >
                <el-option
                  v-for="item in statusOptions"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="loadList">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading && list.length === 0" :data="list" class="page-table" border>
          <el-table-column prop="orderNo" label="订单号" min-width="170" align="center">
            <template #default="scope">{{ scope.row.orderNo || "-" }}</template>
          </el-table-column>
          <el-table-column prop="receiverName" label="收件人" width="100" align="center">
            <template #default="scope">{{ scope.row.receiverName || "-" }}</template>
          </el-table-column>
          <el-table-column prop="receiverPhone" label="手机号" width="130" align="center">
            <template #default="scope">{{ scope.row.receiverPhone || "-" }}</template>
          </el-table-column>
          <el-table-column prop="pickupCode" label="取件码" width="100" align="center">
            <template #default="scope">{{ scope.row.pickupCode || "-" }}</template>
          </el-table-column>
          <el-table-column label="订单状态" width="100" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="plain">
                {{ statusLabel(scope.row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="到件 / 核销" width="200" align="center">
            <template #default="scope">
              <div class="outlet-arrivals__stack">
                <span>到件 {{ formatShortDateTime(scope.row.pickupArriveTime) }}</span>
                <span class="outlet-arrivals__stack-sub">
                  核销 {{ formatShortDateTime(scope.row.pickupVerifyTime) }}
                  <template v-if="scope.row.pickupVerifyMethod"> · {{ verifyMethodLabel(scope.row.pickupVerifyMethod) }}</template>
                </span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="通知 / 异常" width="150" align="center">
            <template #default="scope">
              <div class="outlet-arrivals__stack">
                <el-tag :type="noticeTagType(scope.row.pickupNoticeStatus)" effect="plain">
                  {{ noticeLabel(scope.row.pickupNoticeStatus) }}
                </el-tag>
                <el-tag
                  v-if="scope.row.outletException != null && scope.row.outletException !== 0"
                  :type="exceptionTagType(scope.row.outletException)"
                  effect="plain"
                >
                  {{ exceptionLabel(scope.row.outletException) }}
                </el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.status === OrderStatus.DELIVERING"
                link
                type="primary"
                :loading="unlockingId === scope.row.orderId"
                @click="handleUnlock(scope.row)"
              >
                解除锁定
              </el-button>
              <span v-else class="outlet-arrivals__op-none">-</span>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else-if="!query.orgId" description="请先选择自提点" />
            <el-empty v-else description="暂无到件记录" />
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
  </div>
</template>

<script setup lang="ts">
/**
 * 自提到货明细（A-6 /《108》§3.4，管理端）。
 *
 * 数据经 web-manager `GET /api/manager/outlet/{orgId}/arrivals` 转 oms 内部端点，
 * 归属字段 oms_order.pickup_org_id（sys_org.id，org_type=5），与员工端/客户端同源。
 *
 * 只读 + 一个解封动作：四类异常登记（拒收/退回/改址/破损）要求登录用户绑定本网点
 * （oms 侧强制校验 operatorOrgId == pickup_org_id），写端点只挂 web-courier；
 * 唯一例外是「解除取件锁定」（Q-V25，2026-12-31 拍板）——只清 Redis 失败计数、
 * 不动订单业务字段，客服/县镇管理员替客户解锁是常态，故在管理端开放（权限码 sys:outlet:unlock-pickup）。
 */
import { computed, onMounted, reactive, ref, watch } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import AppTable from "@/components/AppTable/index.vue";
import OutletAPI, { type OutletArrivalRow, type PickupLockState } from "@/api/outlet";
import { OrderStatus } from "@/api/order";
import { overlayDict } from "@/utils/dict-overlay";
import OutletOrgSelect from "@/views/outlet/components/OutletOrgSelect.vue";

defineOptions({ name: "OutletArrivals" });

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 订单状态选项（搜索下拉 + 标签）；中文名可被后台字典 order_status 覆盖 */
const STATUS_OPTIONS_BASE: { value: OrderStatus; label: string; type: TagType }[] = [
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

const statusOptions = computed(() => overlayDict("order_status", STATUS_OPTIONS_BASE));

const statusLabel = (status?: number): string =>
  statusOptions.value.find((item) => item.value === status)?.label ?? "未知";

const statusTagType = (status?: number): TagType =>
  statusOptions.value.find((item) => item.value === status)?.type ?? "info";

/** 到件通知状态（PickupNoticeStatus 0..4，口径见枚举） */
const NOTICE_LABELS: Record<number, string> = {
  0: "已通知",
  1: "7天提醒",
  2: "14天提醒",
  3: "退回触发",
  4: "已核销",
};

const NOTICE_TAG_TYPES: Record<number, TagType> = {
  0: "info",
  1: "warning",
  2: "warning",
  3: "danger",
  4: "success",
};

/** 网点异常（OutletExceptionType 0..4；不新增订单状态，只在该字段表达） */
const EXCEPTION_LABELS: Record<number, string> = {
  0: "无",
  1: "拒收",
  2: "退回",
  3: "改址",
  4: "破损",
};

const EXCEPTION_TAG_TYPES: Record<number, TagType> = {
  0: "info",
  1: "danger",
  2: "warning",
  3: "primary",
  4: "danger",
};

/** 核销方式（PickupVerifyMethod code） */
const VERIFY_METHOD_LABELS: Record<string, string> = {
  PICKUP_CODE: "仅取件码",
  PICKUP_CODE_PHONE: "取件码+手机尾号",
  PROXY: "网点代取",
};

function noticeLabel(status?: number): string {
  return status == null ? "-" : (NOTICE_LABELS[status] ?? String(status));
}

function noticeTagType(status?: number): TagType {
  return (status != null && NOTICE_TAG_TYPES[status]) || "info";
}

function exceptionLabel(type?: number): string {
  return type == null ? "-" : (EXCEPTION_LABELS[type] ?? String(type));
}

function exceptionTagType(type?: number): TagType {
  return (type != null && EXCEPTION_TAG_TYPES[type]) || "info";
}

function verifyMethodLabel(method?: string): string {
  return method ? (VERIFY_METHOD_LABELS[method] ?? method) : "-";
}

/** 后端 LocalDateTime 两种序列化形态统一成 `yyyy-MM-dd HH:mm` */
function formatDateTime(value?: string): string {
  if (!value) return "-";
  const text = String(value);
  const matched = text.match(/^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}/);
  return matched ? matched[0].replace("T", " ") : text;
}

/** 紧凑形态 `MM-dd HH:mm`：列宽预算内一屏放下到件与核销两个时间点，年份由筛选周期表达 */
function formatShortDateTime(value?: string): string {
  const full = formatDateTime(value);
  if (full === "-") return full;
  const matched = full.match(/^\d{4}-(\d{2}-\d{2} \d{2}:\d{2})/);
  return matched ? matched[1] : full;
}

const query = reactive<{ orgId?: string | number; statusList: number[]; page: number; pageSize: number }>({
  orgId: undefined,
  statusList: [],
  page: 1,
  pageSize: 20,
});

const list = ref<OutletArrivalRow[]>([]);
const total = ref(0);
const loading = ref(false);
const loadError = ref(false);
/** 正在解除锁定的订单ID（行内按钮 loading，防重复点） */
const unlockingId = ref<string>();

function handleSizeChange(): void {
  query.page = 1;
  loadList();
}

async function loadList(): Promise<void> {
  if (query.orgId == null || query.orgId === "") {
    list.value = [];
    total.value = 0;
    return;
  }
  loading.value = true;
  loadError.value = false;
  try {
    const res = await OutletAPI.arrivals(query.orgId, {
      statusList: query.statusList.length ? query.statusList : undefined,
      page: query.page,
      pageSize: query.pageSize,
    });
    list.value = res?.items ?? [];
    total.value = res?.counts ?? 0;
  } catch {
    // 失败由请求拦截器统一提示；清空旧数据并置错误态
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

function handleSearch(): void {
  query.page = 1;
  loadList();
}

function handleReset(): void {
  query.statusList = [];
  query.page = 1;
  loadList();
}

/**
 * 解除取件锁定（Q-V25 人工解封入口）。
 *
 * 先查锁定状态再确认：未锁定不给无意义操作，锁定中把「输错次数 / 剩余分钟」讲清楚，
 * 并说明会员维度一并清零（否则客户拿同一会员的其它自提件也取不出）。
 */
async function handleUnlock(row: OutletArrivalRow): Promise<void> {
  const orgId = query.orgId;
  if (orgId == null || orgId === "") return;
  let state: PickupLockState | undefined;
  try {
    state = await OutletAPI.pickupLock(orgId, row.orderId);
  } catch {
    return; // 失败提示由请求拦截器统一给出
  }
  if (state?.degraded) {
    ElMessage.warning("锁定计数服务暂不可用，当前状态不可信，请现场核对客户身份后再放行");
    return;
  }
  if (state?.protectionEnabled === false) {
    ElMessage.info("取件锁定保护未启用，无需解除");
    return;
  }
  if (!state?.locked) {
    ElMessage.info(`该订单当前未锁定（已输错 ${state?.failCount ?? 0} 次，剩余 ${state?.remainingAttempts ?? 0} 次机会）`);
    return;
  }
  try {
    await ElMessageBox.confirm(
      `该订单取件码已连续输错 ${state.failCount} 次，锁定中（约 ${state.remainMinutes} 分钟后自动解锁）。`
        + "解除后客户可重新尝试取件，同一会员名下的其他自提件也一并放开。",
      "解除取件锁定",
      { type: "warning", confirmButtonText: "解除锁定", cancelButtonText: "取消" },
    );
  } catch {
    return; // 用户取消
  }
  unlockingId.value = row.orderId;
  try {
    const res = await OutletAPI.unlockPickup(orgId, row.orderId);
    ElMessage.success(res?.lockedBefore === false ? "该订单本来未锁定，失败计数已清零" : "已解除锁定，客户可重新取件");
    loadList();
  } catch {
    // 失败提示由请求拦截器统一给出
  } finally {
    unlockingId.value = undefined;
  }
}

// 自提点选择器首次加载会异步回填默认值，切换自提点也要立刻刷新，别让用户多点一次「查询」
watch(
  () => query.orgId,
  () => {
    query.page = 1;
    loadList();
  },
);

onMounted(loadList);
</script>

<style scoped lang="scss">
.outlet-arrivals__toolbar {
  flex-wrap: wrap;
  row-gap: var(--space-3);
}

.outlet-arrivals__op-none {
  color: var(--el-text-color-secondary);
}

/* 双行单元格：主行到件/通知在上，次行核销/异常在下，避免为时间分开两列把操作列挤出去 */
.outlet-arrivals__stack {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  align-items: center;
  line-height: 1.4;
}

.outlet-arrivals__stack-sub {
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-secondary);
}
</style>
