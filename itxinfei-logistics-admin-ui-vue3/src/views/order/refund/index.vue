<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部" clearable class="field-w120">
                <el-option
                  v-for="(label, value) in REFUND_STATUS_LABELS"
                  :key="value"
                  :value="value"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="订单ID" prop="orderId">
              <el-input
                v-model="query.orderId"
                placeholder="精确匹配"
                clearable
                class="field-w140"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="申请单号" prop="keyword">
              <el-input
                v-model="query.keyword"
                placeholder="单号模糊"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="发起时间">
              <el-date-picker
                v-model="dateRange"
                type="daterange"
                range-separator="至"
                start-placeholder="开始日期"
                end-placeholder="结束日期"
                value-format="YYYY-MM-DD"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
              <el-button type="success" @click="goOrderList">去订单列表发起</el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="refund-hint"
        title="退款两级审批登记台（真实支付通道挂起期的登记态）"
        description="发起后需初审、终审两级通过，再登记线下退款凭证；「已完成」只表示线下退款已登记，不代表资金已原路退回。账单已对账/已核销的订单必须填写冲正金额与原因。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无退款申请" />
          </template>
          <el-table-column prop="applyNo" label="申请单号" min-width="160" show-overflow-tooltip />
          <el-table-column label="订单ID" width="110" align="center">
            <template #default="scope">{{ scope.row.orderId || "-" }}</template>
          </el-table-column>
          <el-table-column label="支付渠道" width="104" align="center">
            <template #default="scope">
              {{ PAY_CHANNEL_LABELS[scope.row.payChannel ?? ""] ?? scope.row.payChannel ?? "-" }}
            </template>
          </el-table-column>
          <el-table-column label="申请金额(元)" width="116" align="center">
            <template #default="scope">
              <span class="refund-amount">{{ money(scope.row.refundAmount) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="104" align="center">
            <template #default="scope">
              <el-tag :type="REFUND_STATUS_TAG_TYPES[scope.row.status] ?? 'info'" effect="plain">
                {{ REFUND_STATUS_LABELS[scope.row.status] ?? scope.row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="初审" min-width="150" align="center">
            <template #default="scope">
              <div>{{ scope.row.firstReviewer || "待初审" }}</div>
              <div v-if="scope.row.firstReviewTime" class="page-text-sub">
                {{ scope.row.firstReviewTime }}
              </div>
              <el-tooltip
                v-if="scope.row.firstReviewRemark"
                :content="scope.row.firstReviewRemark"
                placement="top"
              >
                <div class="page-text-sub">意见：{{ scope.row.firstReviewRemark }}</div>
              </el-tooltip>
            </template>
          </el-table-column>
          <el-table-column label="终审" min-width="150" align="center">
            <template #default="scope">
              <div>{{ scope.row.finalReviewer || "待终审" }}</div>
              <div v-if="scope.row.finalReviewTime" class="page-text-sub">
                {{ scope.row.finalReviewTime }}
              </div>
              <el-tooltip
                v-if="scope.row.finalReviewRemark"
                :content="scope.row.finalReviewRemark"
                placement="top"
              >
                <div class="page-text-sub">意见：{{ scope.row.finalReviewRemark }}</div>
              </el-tooltip>
            </template>
          </el-table-column>
          <el-table-column label="发起人/时间" min-width="160" align="center">
            <template #default="scope">
              <div>{{ scope.row.createBy || "-" }}</div>
              <div class="page-text-sub">{{ scope.row.createTime || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="230" align="center" fixed="right">
            <template #default="scope">
              <el-button link type="primary" @click="openDetail(scope.row as RefundApplyRecord)">
                详情
              </el-button>
              <template v-if="scope.row.status === RefundApplyStatus.PENDING_FIRST">
                <el-button
                  v-hasPerm="'order:refund:first'"
                  link
                  type="success"
                  :loading="actingId === scope.row.id"
                  @click="openReview(scope.row as RefundApplyRecord, 'first')"
                >
                  初审
                </el-button>
                <el-button
                  v-hasPerm="'order:refund'"
                  link
                  type="info"
                  :disabled="actingId === scope.row.id"
                  @click="openCancel(scope.row as RefundApplyRecord)"
                >
                  作废
                </el-button>
              </template>
              <template v-else-if="scope.row.status === RefundApplyStatus.PENDING_FINAL">
                <el-button
                  v-hasPerm="'order:refund:final'"
                  link
                  type="success"
                  :loading="actingId === scope.row.id"
                  @click="openReview(scope.row as RefundApplyRecord, 'final')"
                >
                  终审
                </el-button>
                <el-button
                  v-hasPerm="'order:refund'"
                  link
                  type="info"
                  :disabled="actingId === scope.row.id"
                  @click="openCancel(scope.row as RefundApplyRecord)"
                >
                  作废
                </el-button>
              </template>
              <el-button
                v-else-if="scope.row.status === RefundApplyStatus.APPROVED"
                v-hasPerm="'order:refund:record'"
                link
                type="warning"
                :loading="actingId === scope.row.id"
                @click="openRecord(scope.row as RefundApplyRecord)"
              >
                登记线下退款
              </el-button>
              <span v-else class="page-text-sub">{{ terminalText(scope.row.status) }}</span>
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

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" title="退款申请详情" size="480px">
      <div v-if="detailLoading" class="detail-loading">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>加载中…</span>
      </div>
      <template v-else-if="detail">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="申请单号">{{ detail.applyNo }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="REFUND_STATUS_TAG_TYPES[detail.status] ?? 'info'" effect="plain">
              {{ REFUND_STATUS_LABELS[detail.status] ?? detail.status }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="订单ID">{{ detail.orderId }}</el-descriptions-item>
          <el-descriptions-item label="支付单">{{ detail.paymentOrderId }}</el-descriptions-item>
          <el-descriptions-item label="支付流水号">{{ detail.payNo || "-" }}</el-descriptions-item>
          <el-descriptions-item label="支付渠道">
            {{ PAY_CHANNEL_LABELS[detail.payChannel ?? ""] ?? detail.payChannel ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="申请金额(元)">{{ money(detail.refundAmount) }}</el-descriptions-item>
          <el-descriptions-item label="退款原因">{{ detail.refundReason || "-" }}</el-descriptions-item>
          <el-descriptions-item label="初审人">{{ detail.firstReviewer || "-" }}</el-descriptions-item>
          <el-descriptions-item label="初审时间">{{ detail.firstReviewTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="初审意见">{{ detail.firstReviewRemark || "-" }}</el-descriptions-item>
          <el-descriptions-item label="终审人">{{ detail.finalReviewer || "-" }}</el-descriptions-item>
          <el-descriptions-item label="终审时间">{{ detail.finalReviewTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="终审意见">{{ detail.finalReviewRemark || "-" }}</el-descriptions-item>
          <el-descriptions-item label="驳回/作废原因">{{ detail.rejectReason || "-" }}</el-descriptions-item>
          <el-descriptions-item label="实际退款(元)">
            {{ detail.actualRefundAmount == null ? "-" : money(detail.actualRefundAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="凭证号">{{ detail.voucherNo || "-" }}</el-descriptions-item>
          <el-descriptions-item label="凭证URL">
            <a v-if="detail.voucherUrl" :href="detail.voucherUrl" target="_blank" rel="noopener">
              {{ detail.voucherUrl }}
            </a>
            <span v-else>-</span>
          </el-descriptions-item>
          <el-descriptions-item label="冲正金额(元)">
            {{ detail.reverseAmount == null ? "-" : money(detail.reverseAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="冲正原因">{{ detail.reverseReason || "-" }}</el-descriptions-item>
          <el-descriptions-item label="完成时间">{{ detail.refundFinishTime || "-" }}</el-descriptions-item>
          <el-descriptions-item label="发起人">{{ detail.createBy || "-" }}</el-descriptions-item>
          <el-descriptions-item label="发起时间">{{ detail.createTime || "-" }}</el-descriptions-item>
        </el-descriptions>
        <el-alert
          v-if="detail.status === RefundApplyStatus.REFUND_RECORDED"
          type="success"
          :closable="false"
          show-icon
          class="detail-note"
          title="线下退款已登记"
          description="该记录代表线下退款已登记入账，不代表资金已原路退回；如后续接入真实支付通道，以通道回执为准。"
        />
      </template>
    </el-drawer>

    <!-- 初审 / 终审弹窗 -->
    <el-dialog v-model="reviewVisible" :title="reviewTitle" width="500px">
      <el-form label-width="92px">
        <el-form-item label="申请单号">
          <span>{{ reviewForm.applyNo }}</span>
        </el-form-item>
        <el-form-item label="退款金额">
          <span>{{ money(reviewForm.refundAmount) }} 元</span>
        </el-form-item>
        <el-form-item label="审批结果" required>
          <el-radio-group v-model="reviewForm.pass">
            <el-radio :value="true">通过</el-radio>
            <el-radio :value="false">驳回</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="reviewForm.pass ? '审批意见' : '驳回原因'" required>
          <el-input
            v-model="reviewForm.remark"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            :placeholder="reviewForm.pass ? '选填' : '必填，将回写到申请单'"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="reviewVisible = false">取消</el-button>
          <el-button
            :type="reviewForm.pass ? 'success' : 'danger'"
            :loading="acting"
            @click="handleReview"
          >
            确认{{ reviewForm.pass ? "通过" : "驳回" }}
          </el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 登记线下退款弹窗 -->
    <el-dialog v-model="recordVisible" title="登记线下退款" width="520px">
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="refund-hint"
        title="仅登记，不发起资金动作"
        description="提交后系统只把支付单与订单标记为已退款并留存凭证；真实退款请在财务侧线下完成并保留回单。"
      />
      <el-form :model="recordForm" label-width="118px">
        <el-form-item label="申请单号">
          <span>{{ recordForm.applyNo }}</span>
        </el-form-item>
        <el-form-item label="凭证号" required>
          <el-input
            v-model="recordForm.voucherNo"
            maxlength="64"
            placeholder="银行回单号 / 收据编号"
          />
        </el-form-item>
        <el-form-item label="凭证URL">
          <el-input v-model="recordForm.voucherUrl" maxlength="500" placeholder="回单照片地址（选填）" />
        </el-form-item>
        <el-form-item label="实际退款(元)" required>
          <el-input-number
            v-model="recordForm.actualRefundAmount"
            :min="0.01"
            :precision="2"
            :step="100"
            controls-position="right"
            placeholder="实际线下退款金额"
            class="amount-input"
          />
        </el-form-item>
        <el-form-item label="冲正金额(元)">
          <el-input-number
            v-model="recordForm.reverseAmount"
            :min="0.01"
            :precision="2"
            :step="100"
            controls-position="right"
            placeholder="账单已对账/已核销时必填"
            class="amount-input"
          />
        </el-form-item>
        <el-form-item label="冲正原因">
          <el-input
            v-model="recordForm.reverseReason"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            placeholder="账单已对账/已核销时必填"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="recordVisible = false">取消</el-button>
          <el-button type="primary" :loading="acting" @click="handleRecord">确认登记</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 作废弹窗 -->
    <el-dialog v-model="cancelVisible" title="作废退款申请" width="460px">
      <el-form label-width="92px">
        <el-form-item label="申请单号">
          <span>{{ cancelForm.applyNo }}</span>
        </el-form-item>
        <el-form-item label="作废原因" required>
          <el-input
            v-model="cancelForm.reason"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="必填，例如：客户撤回、重复发起、信息填错"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="cancelVisible = false">取消</el-button>
          <el-button type="danger" :loading="acting" @click="handleCancel">确认作废</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { Loading } from "@element-plus/icons-vue";
import PayRefundAPI, {
  RefundApplyStatus,
  REFUND_STATUS_LABELS,
  REFUND_STATUS_TAG_TYPES,
  PAY_CHANNEL_LABELS,
  type RefundApplyRecord,
  type RefundApplyQuery,
  type RefundReviewPayload,
  type RefundRecordPayload,
} from "@/api/orderRefund";

const router = useRouter();

const loading = ref(false);
const loadError = ref(false);
const list = ref<RefundApplyRecord[]>([]);
const total = ref(0);

/** 正在提交动作的行 id：按钮 loading 与防重复 */
const actingId = ref<string>();
const acting = ref(false);

const query = ref<RefundApplyQuery>({ page: 1, pageSize: 10, status: "" });
const dateRange = ref<string[] | null>(null);

// ===== 详情抽屉 =====
const detailVisible = ref(false);
const detailLoading = ref(false);
const detail = ref<RefundApplyRecord | null>(null);

// ===== 初审 / 终审 =====
const reviewVisible = ref(false);
const reviewMode = ref<"first" | "final">("first");
const reviewForm = reactive<{ id: string; applyNo: string; refundAmount?: number | string; pass: boolean; remark: string }>({
  id: "",
  applyNo: "",
  refundAmount: undefined,
  pass: true,
  remark: "",
});

// ===== 登记线下退款 =====
const recordVisible = ref(false);
const recordForm = reactive<{
  id: string;
  applyNo: string;
  voucherNo: string;
  voucherUrl: string;
  actualRefundAmount?: number;
  reverseAmount?: number;
  reverseReason: string;
}>({
  id: "",
  applyNo: "",
  voucherNo: "",
  voucherUrl: "",
  actualRefundAmount: undefined,
  reverseAmount: undefined,
  reverseReason: "",
});

// ===== 作废 =====
const cancelVisible = ref(false);
const cancelForm = reactive<{ id: string; applyNo: string; reason: string }>({
  id: "",
  applyNo: "",
  reason: "",
});

function money(value?: number | string | null): string {
  const num = Number(value ?? 0);
  return Number.isFinite(num) ? num.toFixed(2) : "0.00";
}

function terminalText(status?: number): string {
  if (status === RefundApplyStatus.REJECTED) return "已驳回";
  if (status === RefundApplyStatus.CANCELLED) return "已作废";
  if (status === RefundApplyStatus.REFUND_RECORDED) return "已完成";
  return "已处理";
}

function buildParams(): RefundApplyQuery {
  const params: RefundApplyQuery = { ...query.value };
  if (dateRange.value && dateRange.value.length === 2) {
    params.beginTime = dateRange.value[0];
    params.endTime = dateRange.value[1];
  } else {
    params.beginTime = undefined;
    params.endTime = undefined;
  }
  return params;
}

async function loadList() {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await PayRefundAPI.page(buildParams());
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
  } catch {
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
  query.value = { page: 1, pageSize: 10, status: "" };
  dateRange.value = null;
  loadList();
}

function handleSizeChange() {
  query.value.page = 1;
  loadList();
}

/** 发起入口在订单上（退款必然针对某张订单），这里给出跳转而不是无订单表单 */
function goOrderList() {
  router.push("/order");
}

async function openDetail(row: RefundApplyRecord) {
  detailVisible.value = true;
  detailLoading.value = true;
  detail.value = null;
  try {
    detail.value = await PayRefundAPI.detail(row.id);
  } catch {
    // 失败提示由拦截器统一弹出
  } finally {
    detailLoading.value = false;
  }
}

function openReview(row: RefundApplyRecord, mode: "first" | "final") {
  reviewMode.value = mode;
  reviewForm.id = row.id;
  reviewForm.applyNo = row.applyNo;
  reviewForm.refundAmount = row.refundAmount;
  reviewForm.pass = true;
  reviewForm.remark = "";
  reviewVisible.value = true;
}

async function handleReview() {
  if (!reviewForm.pass && !reviewForm.remark.trim()) {
    ElMessage.warning("请填写驳回原因");
    return;
  }
  const payload: RefundReviewPayload = {
    pass: reviewForm.pass,
    remark: reviewForm.remark.trim() || undefined,
  };
  acting.value = true;
  actingId.value = reviewForm.id;
  try {
    if (reviewMode.value === "first") {
      await PayRefundAPI.firstReview(reviewForm.id, payload);
      ElMessage.success(reviewForm.pass ? "初审已通过，转终审" : "已驳回");
    } else {
      await PayRefundAPI.finalReview(reviewForm.id, payload);
      ElMessage.success(reviewForm.pass ? "终审已通过，待登记线下退款" : "已驳回");
    }
    reviewVisible.value = false;
    await loadList();
    refreshDetail();
  } catch {
    // 失败提示由拦截器统一弹出，弹窗保持打开便于改判重试
  } finally {
    acting.value = false;
    actingId.value = undefined;
  }
}

function openRecord(row: RefundApplyRecord) {
  recordForm.id = row.id;
  recordForm.applyNo = row.applyNo;
  recordForm.voucherNo = "";
  recordForm.voucherUrl = "";
  recordForm.actualRefundAmount = Number(row.refundAmount) || undefined;
  recordForm.reverseAmount =
    row.reverseAmount == null ? undefined : Number(row.reverseAmount) || undefined;
  recordForm.reverseReason = row.reverseReason ?? "";
  recordVisible.value = true;
}

async function handleRecord() {
  const voucherNo = recordForm.voucherNo.trim();
  if (!voucherNo) {
    ElMessage.warning("请填写线下退款凭证号");
    return;
  }
  const amount = recordForm.actualRefundAmount;
  if (typeof amount !== "number" || !(amount > 0)) {
    ElMessage.warning("请填写正确的实际退款金额");
    return;
  }
  const payload: RefundRecordPayload = {
    voucherNo,
    voucherUrl: recordForm.voucherUrl.trim() || undefined,
    actualRefundAmount: amount,
    reverseAmount: recordForm.reverseAmount ?? undefined,
    reverseReason: recordForm.reverseReason.trim() || undefined,
  };
  acting.value = true;
  actingId.value = recordForm.id;
  try {
    await PayRefundAPI.recordOffline(recordForm.id, payload);
    ElMessage.success("线下退款已登记");
    recordVisible.value = false;
    await loadList();
    refreshDetail();
  } catch {
    // 弹窗保持打开便于改单重试
  } finally {
    acting.value = false;
    actingId.value = undefined;
  }
}

function openCancel(row: RefundApplyRecord) {
  cancelForm.id = row.id;
  cancelForm.applyNo = row.applyNo;
  cancelForm.reason = "";
  cancelVisible.value = true;
}

async function handleCancel() {
  const reason = cancelForm.reason.trim();
  if (!reason) {
    ElMessage.warning("请填写作废原因");
    return;
  }
  try {
    await ElMessageBox.confirm(`确化作废申请 ${cancelForm.applyNo}？作废后不可恢复。`, "作废申请", {
      type: "warning",
      confirmButtonText: "确认作废",
      cancelButtonText: "取消",
    });
  } catch {
    return;
  }
  acting.value = true;
  try {
    await PayRefundAPI.cancel(cancelForm.id, reason);
    ElMessage.success("已作废");
    cancelVisible.value = false;
    await loadList();
    refreshDetail();
  } catch {
    // 仅申请人本人可作废；非本人的拒绝提示由拦截器弹出
  } finally {
    acting.value = false;
  }
}

/** 动作成功后若详情抽屉开着同一单，同步刷新详情 */
function refreshDetail() {
  if (detailVisible.value && detail.value && detail.value.id === actingId.value) {
    openDetail(detail.value);
  }
}
</script>

<style scoped>
/* 登记态提示条与详情抽屉的块间距：统一走 tokens.css，禁止裸值 */
.refund-hint {
  margin-bottom: var(--space-4);
}

.detail-note {
  margin-top: var(--space-4);
}

.refund-amount {
  font-weight: var(--font-weight-semibold);
}

/* 金额输入框在弹窗内撑满，避免与标签列错位 */
.amount-input {
  width: 100%;
}

.detail-loading {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: center;
  padding: var(--space-6) 0;
  color: var(--el-text-color-secondary);
}
</style>
