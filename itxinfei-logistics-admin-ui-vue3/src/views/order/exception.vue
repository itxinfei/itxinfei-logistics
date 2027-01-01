<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 查询条件 -->
      <el-form class="page-search" :model="query" inline @submit.prevent>
        <el-form-item label="订单号" prop="orderId">
          <el-input
            ref="queryOrderInputRef"
            v-model="query.orderId"
            placeholder="扫码或输入订单号"
            clearable
            @keyup.enter="handleSearch"
          />
          <el-button @click="focusScan('query')">扫码</el-button>
        </el-form-item>
        <el-form-item label="异常类型" prop="exceptionType">
          <el-select v-model="query.exceptionType" placeholder="全部类型" clearable class="field-w160">
            <el-option
              v-for="item in EXCEPTION_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="处理状态" prop="handleStatus">
          <el-select v-model="query.handleStatus" placeholder="全部状态" clearable class="field-w140">
            <el-option label="待处理" :value="HandleStatus.PENDING" />
            <el-option label="已处理" :value="HandleStatus.HANDLED" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">查询</el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>

      <!-- 本页没有批量操作，工具栏左侧原本全空，主操作孤零零吊在右侧；
           移到左侧与查询区、表格列头同一条左对齐线，扫视落点更稳 -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-button v-hasPerm="['order:exception']" type="primary" @click="openRegister()">登记异常</el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <el-table-column prop="orderId" label="订单号" min-width="170" show-overflow-tooltip align="center"/>
          <el-table-column label="异常类型" width="90" align="center">
            <template #default="scope">
              <el-tag :type="typeTagType(scope.row.exceptionType)" effect="plain">
                {{ typeLabel(scope.row.exceptionType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="description" label="异常描述" min-width="180" show-overflow-tooltip align="center"/>
          <el-table-column label="处理状态" width="90" align="center">
            <template #default="scope">
              <el-tag :type="scope.row.handleStatus === HandleStatus.HANDLED ? 'success' : 'warning'">
                {{ scope.row.handleStatus === HandleStatus.HANDLED ? "已处理" : "待处理" }}
              </el-tag>
            </template>
          </el-table-column>
          <!-- 处理人/处理结果/处理时间原来各占一列，合计 460px 把操作列挤出可视区；
               合并成一列三行，信息不丢、列宽省 240px -->
          <el-table-column label="处理情况" min-width="200" align="center">
            <template #default="scope">
              <div class="handle-cell">
                <span class="handle-cell__who">
                  {{ scope.row.handlerUser || "未处理" }}
                  <template v-if="scope.row.handleTime"><span class="handle-cell__time">{{ scope.row.handleTime }}</span></template>
                </span>
                <span v-if="scope.row.fromStatus && scope.row.toStatus" class="handle-cell__flow">
                  状态流转：{{ statusName(scope.row.fromStatus) }} → {{ statusName(scope.row.toStatus) }}
                </span>
                <span class="handle-cell__result" :title="scope.row.interveneReason || scope.row.handleResult || ''">
                  {{ scope.row.interveneReason || scope.row.handleResult || "-" }}
                </span>
              </div>
            </template>
          </el-table-column>
          <el-table-column prop="createTime" label="登记时间" width="140" align="center"/>
          <el-table-column label="操作" width="130" align="center">
            <template #default="scope">
              <el-button
                v-if="scope.row.handleStatus === HandleStatus.PENDING"
                v-hasPerm="['order:exception']"
                type="primary"
                link
                size="small"
                @click="openHandle(scope.row as OrderExceptionRecord)"
              >处理</el-button>
              <el-button v-hasPerm="['order:exception']" type="primary" link size="small" @click="openRegister(scope.row.orderId)">再登记</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无异常记录" :image-size="60" />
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

    <!-- 登记异常弹窗 -->
    <el-dialog v-model="registerVisible" title="登记订单异常" width="520px" append-to-body destroy-on-close>
      <el-form :model="registerForm" label-width="90px" @submit.prevent>
        <el-form-item label="订单号" required>
          <el-input ref="registerOrderInputRef" v-model="registerForm.orderId" placeholder="扫码或输入订单号" />
          <el-button @click="focusScan('register')">扫码</el-button>
        </el-form-item>
        <el-form-item label="异常类型" required>
          <el-select v-model="registerForm.exceptionType" class="w-full">
            <el-option
              v-for="item in EXCEPTION_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="异常描述" required>
          <el-input
            v-model="registerForm.description"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="请描述异常情况（滞留原因/破损情况/退回原因等）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="registerVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitRegister">保存</el-button>
      </template>
    </el-dialog>

    <!-- 处理异常弹窗 -->
    <el-dialog v-model="handleVisible" title="处理订单异常" width="520px" append-to-body destroy-on-close>
      <el-descriptions :column="1" border class="handle-desc">
        <el-descriptions-item label="订单号">{{ current?.orderId }}</el-descriptions-item>
        <el-descriptions-item label="异常类型">{{ typeLabel(current?.exceptionType) }}</el-descriptions-item>
        <el-descriptions-item label="异常描述">{{ current?.description }}</el-descriptions-item>
        <el-descriptions-item label="当前订单状态">
          <template v-if="transitionLoading">加载中...</template>
          <template v-else-if="transitionError">加载失败，仅可记录处理</template>
          <template v-else>{{ currentOrderStatusName || "-" }}</template>
        </el-descriptions-item>
      </el-descriptions>
      <el-form label-width="90px" class="handle-form" @submit.prevent>
        <el-form-item label="流转到">
          <el-select
            v-model="targetStatus"
            class="w-full"
            clearable
            :disabled="transitionLoading || transitionError || allowedTargets.length === 0"
            placeholder="不流转，仅记录处理"
          >
            <el-option
              v-for="item in allowedTargets"
              :key="item.code"
              :value="item.code"
              :label="item.name"
            />
          </el-select>
          <div v-if="!transitionLoading && !transitionError && allowedTargets.length === 0" class="transition-tip">
            当前状态无可流转目标，仅可记录处理结果
          </div>
          <div v-else-if="allowedTargets.length > 0" class="transition-tip">
            仅可流转到状态机允许的下一状态，流转将同步修改订单状态并留痕
          </div>
        </el-form-item>
        <el-form-item :label="targetStatus ? '干预原因' : '处理结果'" required>
          <el-input
            v-model="handleResult"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            :placeholder="targetStatus ? '请填写流转原因（必填，可审计）' : '请填写处理结果（处理措施、责任归属、后续跟进等）'"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handleVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitHandle">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { registerScanHandler } from "@/utils/scan-bus";
import OrderExceptionAPI, {
  OrderExceptionType,
  HandleStatus,
  type OrderExceptionRecord,
  type OrderTransitionOption,
} from "@/api/order-exception";
import { OrderStatus } from "@/api/order";

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/** 异常类型选项 */
const EXCEPTION_TYPE_OPTIONS: { value: OrderExceptionType; label: string; type: TagType }[] = [
  { value: OrderExceptionType.STALLED, label: "滞留", type: "warning" },
  { value: OrderExceptionType.DAMAGED, label: "破损", type: "danger" },
  { value: OrderExceptionType.RETURNED, label: "退回", type: "info" },
  { value: OrderExceptionType.OTHER, label: "其他", type: "primary" },
];

const typeLabel = (type?: number) =>
  EXCEPTION_TYPE_OPTIONS.find((item) => item.value === type)?.label ?? "其他";
const typeTagType = (type?: number): TagType =>
  EXCEPTION_TYPE_OPTIONS.find((item) => item.value === type)?.type ?? "info";

/** 订单状态中文名（仅用于展示历史干预记录；可流转目标由后端下发） */
const ORDER_STATUS_LABELS: { value: OrderStatus; label: string }[] = [
  { value: OrderStatus.PENDING_PICKUP, label: "待取件" },
  { value: OrderStatus.PICKED_UP, label: "已取件" },
  { value: OrderStatus.SELF_SHIPPED, label: "网点自寄" },
  { value: OrderStatus.INBOUND, label: "网点入库" },
  { value: OrderStatus.PENDING_LOADING, label: "待装车" },
  { value: OrderStatus.TRANSPORTING, label: "运输中" },
  { value: OrderStatus.OUTBOUND, label: "网点出库" },
  { value: OrderStatus.PENDING_DELIVERY, label: "待派送" },
  { value: OrderStatus.DELIVERING, label: "派送中" },
  { value: OrderStatus.SIGNED, label: "已签收" },
  { value: OrderStatus.REJECTED, label: "拒收" },
  { value: OrderStatus.CANCELLED, label: "已取消" },
];
const statusName = (code?: number): string =>
  ORDER_STATUS_LABELS.find((item) => item.value === code)?.label ?? (code ? String(code) : "-");

/** 查询与列表状态 */
const query = ref<{
  page: number;
  pageSize: number;
  orderId?: string;
  exceptionType?: OrderExceptionType;
  handleStatus?: HandleStatus;
}>({ page: 1, pageSize: 10 });

const loading = ref(false);
const loadError = ref(false);
const list = ref<OrderExceptionRecord[]>([]);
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
    const res = await OrderExceptionAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      orderId: query.value.orderId || undefined,
      exceptionType: query.value.exceptionType,
      handleStatus: query.value.handleStatus,
    });
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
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

/** 登记弹窗 */
const registerVisible = ref(false);
const submitting = ref(false);
const registerForm = ref<{ orderId: string; exceptionType: OrderExceptionType; description: string }>({
  orderId: "",
  exceptionType: OrderExceptionType.STALLED,
  description: "",
});

function openRegister(orderId?: string) {
  registerForm.value = {
    orderId: orderId ?? "",
    exceptionType: OrderExceptionType.STALLED,
    description: "",
  };
  registerVisible.value = true;
}

async function submitRegister() {
  if (!registerForm.value.orderId.trim()) {
    ElMessage.warning("请输入订单号");
    return;
  }
  if (!registerForm.value.description.trim()) {
    ElMessage.warning("请填写异常描述");
    return;
  }
  submitting.value = true;
  try {
    await OrderExceptionAPI.register(
      registerForm.value.orderId.trim(),
      registerForm.value.exceptionType,
      registerForm.value.description.trim(),
    );
    ElMessage.success("异常登记成功");
    registerVisible.value = false;
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/** 处理弹窗 */
const handleVisible = ref(false);
const current = ref<OrderExceptionRecord>();
const handleResult = ref("");
const targetStatus = ref<number | undefined>(undefined);
const allowedTargets = ref<OrderTransitionOption[]>([]);
const currentOrderStatusName = ref("");
const transitionLoading = ref(false);
const transitionError = ref(false);

/** 查询订单当前状态与状态机允许流转的目标状态 */
async function loadTransitions(orderId: string) {
  transitionLoading.value = true;
  transitionError.value = false;
  allowedTargets.value = [];
  currentOrderStatusName.value = "";
  try {
    const res = await OrderExceptionAPI.allowedTransitions(orderId);
    allowedTargets.value = res?.allowed ?? [];
    currentOrderStatusName.value = res?.currentStatusName ?? "";
  } catch {
    transitionError.value = true;
  } finally {
    transitionLoading.value = false;
  }
}

function openHandle(row: OrderExceptionRecord) {
  current.value = row;
  handleResult.value = "";
  targetStatus.value = undefined;
  handleVisible.value = true;
  void loadTransitions(row.orderId);
}

async function submitHandle() {
  if (!handleResult.value.trim()) {
    ElMessage.warning(targetStatus.value ? "请填写干预原因" : "请填写处理结果");
    return;
  }
  if (!current.value) return;
  submitting.value = true;
  try {
    if (targetStatus.value) {
      await OrderExceptionAPI.intervene(
        current.value.id,
        targetStatus.value,
        handleResult.value.trim(),
      );
      ElMessage.success("流转成功");
    } else {
      await OrderExceptionAPI.handle(current.value.id, handleResult.value.trim());
      ElMessage.success("处理完成");
    }
    handleVisible.value = false;
    loadList();
  } catch {
    // 失败已由请求拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

// 扫码带出：登记弹窗优先，其次查询框（《131》S9）
const queryOrderInputRef = ref<{ focus?: () => void } | null>(null);
const registerOrderInputRef = ref<{ focus?: () => void } | null>(null);
let scanTarget: "query" | "register" = "query";

function focusScan(target: "query" | "register"): void {
  scanTarget = target;
  (target === "register" ? registerOrderInputRef : queryOrderInputRef).value?.focus?.();
  ElMessage.info("请扫订单条码，内容将自动填入");
}

const unregisterScanHandler = registerScanHandler((code) => {
  if (!/^\d{6,24}$/.test(code)) {
    ElMessage.warning("请扫纯数字订单ID");
    return true;
  }
  const target = registerVisible.value ? "register" : scanTarget;
  if (target === "register") {
    const apply = () => {
      registerForm.value.orderId = code;
      ElMessage.success("已填入订单号，请选择异常类型");
    };
    if (registerForm.value.orderId && registerForm.value.orderId !== code) {
      void ElMessageBox.confirm("当前已填写订单号，是否用扫码结果覆盖？", "确认覆盖", { type: "warning" })
        .then(apply)
        .catch(() => {});
    } else {
      apply();
    }
  } else {
    query.value.orderId = code;
    handleSearch();
  }
  return true;
});

onMounted(loadList);
onBeforeUnmount(() => unregisterScanHandler());
</script>

<style lang="scss" scoped>
/* 查询与表单控件固定宽度（原模板内联 style 收口为类） */

/* 底部批量操作栏：与表格间距统一走 --page-gap（与标准页 toolbar→表格 10px 一致，勿硬编码） */
.page-toolbar {
  display: flex;
  justify-content: flex-start;
  margin-top: var(--page-gap);
}

.handle-desc {
  margin-bottom: var(--space-4);
}

/* 处理情况合并列：处理人在上，结果在下，两行都单行省略（完整内容看 title） */
.handle-cell {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  line-height: 1.4;
  text-align: left;

  &__who,
  &__flow,
  &__result {
    overflow: hidden;
    text-overflow: ellipsis;
    font-size: var(--el-font-size-small);
    white-space: nowrap;
  }

  &__who {
    color: var(--el-text-color-regular);
  }

  &__flow {
    color: var(--el-color-primary);
  }

  &__time {
    margin-left: var(--space-2);
    color: var(--el-text-color-secondary);
  }

  &__result {
    color: var(--el-text-color-secondary);
  }
}

.transition-tip {
  margin-top: var(--space-1);
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-secondary);
  line-height: 1.4;
}
</style>
