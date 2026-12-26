<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 方案定位：场站三张单据都以配载方案为锚点 -->
      <el-form class="page-search ws-plan-search" inline @submit.prevent>
        <el-form-item label="配载方案ID" class="ws-plan-field">
          <div class="ws-plan-input-row">
            <el-input
              ref="planInputRef"
              v-model="planId"
              placeholder="扫码或输入方案ID后加载，签到/交接按方案作业"
              clearable
              class="ws-plan-input"
              @keyup.enter="loadPlan"
            />
            <el-button @click="focusScan('plan')">扫码</el-button>
          </div>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="planLoading" @click="loadPlan">加载方案</el-button>
        </el-form-item>
      </el-form>

      <el-descriptions v-if="plan" :column="4" border size="small" class="ws-plan">
        <el-descriptions-item label="方案号">{{ plan.planNo || "-" }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag :type="planStatusTagType(plan.status)" effect="plain">{{ planStatusLabel(plan.status) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="车辆">{{ plan.licensePlate || plan.truckId || "-" }}</el-descriptions-item>
        <el-descriptions-item label="司机">{{ plan.driverName || plan.driverId || "-" }}</el-descriptions-item>
        <el-descriptions-item label="起点">{{ plan.startOrgName || plan.startOrgId || "-" }}</el-descriptions-item>
        <el-descriptions-item label="终点">{{ plan.endOrgName || plan.endOrgId || "-" }}</el-descriptions-item>
        <el-descriptions-item label="计划发车">{{ formatTime(plan.planDepartureTime) }}</el-descriptions-item>
        <el-descriptions-item label="封签号">{{ plan.sealNo || "-" }}</el-descriptions-item>
      </el-descriptions>
      <el-alert
        v-else
        class="ws-hint"
        type="info"
        :closable="false"
        title="先输入配载方案ID并加载，再做签到 / 交接；「回单管理」「回单挂账」两个页签可脱离方案，按运输任务或订单直接查询。"
      />

      <el-tabs v-model="activeTab" class="ws-tabs">
        <!-- ==================== 到场签到 ==================== -->
        <el-tab-pane name="checkin">
          <template #label>到场签到</template>
          <div class="ws-block">
            <div class="ws-block__title">到场签到（一方案一条，重复签到返回既有记录）</div>
            <div class="ws-form-inline">
              <el-input v-model="checkinForm.dockCode" placeholder="装车口 / 月台编码" clearable />
              <el-input v-model="checkinForm.remark" placeholder="备注（选填）" clearable />
              <el-button
                v-hasPerm="['work:station:checkin']"
                type="primary"
                :disabled="!planId"
                :loading="checkinSubmitting"
                @click="handleCheckin"
              >到场签到</el-button>
              <el-button :disabled="!planId" @click="loadCheckin">刷新签到</el-button>
            </div>
          </div>

          <div class="ws-block">
            <div class="ws-block__title">本方案签到记录</div>
            <AppTable v-loading="checkinLoading" :data="checkinList" class="page-table" border>
              <el-table-column prop="dockCode" label="装车口/月台" min-width="140" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.dockCode || "-" }}</template>
              </el-table-column>
              <el-table-column prop="truckId" label="车辆ID" min-width="120" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.truckId || "-" }}</template>
              </el-table-column>
              <el-table-column prop="taskTransportId" label="运输任务ID" min-width="150" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.taskTransportId || "-" }}</template>
              </el-table-column>
              <el-table-column prop="checkinTime" label="签到时间" min-width="170" align="center">
                <template #default="{ row }">{{ formatTime(row.checkinTime) }}</template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.remark || "-" }}</template>
              </el-table-column>
              <template #empty>
                <el-empty v-if="checkinError" description="签到记录加载失败">
                  <el-button type="primary" @click="loadCheckin">重试</el-button>
                </el-empty>
                <el-empty v-else description="该方案尚未签到" :image-size="60" />
              </template>
            </AppTable>
          </div>
        </el-tab-pane>

        <!-- ==================== 交接确认 ==================== -->
        <el-tab-pane name="handover">
          <template #label>交接确认</template>
          <div class="ws-block">
            <div class="ws-form-inline">
              <el-button
                v-hasPerm="['work:station:handover']"
                type="primary"
                :disabled="!planId"
                :loading="handoverCreating"
                @click="handleCreateHandover"
              >创建交接单</el-button>
              <el-button :disabled="!planId" @click="loadHandover">刷新交接单</el-button>
            </div>
          </div>

          <div class="ws-block">
            <div class="ws-block__title">交接单</div>
            <el-descriptions v-if="handover" :column="3" border size="small">
              <el-descriptions-item label="交接单号">{{ handover.handoverNo || "-" }}</el-descriptions-item>
              <el-descriptions-item label="状态">
                <el-tag :type="handoverStatusTagType(handover.status)" effect="plain">
                  {{ handoverStatusLabel(handover.status) }}
                </el-tag>
              </el-descriptions-item>
              <el-descriptions-item label="破损">{{ damagedText }}</el-descriptions-item>
              <el-descriptions-item label="交方确认时间">{{ formatTime(handover.fromConfirmTime) }}</el-descriptions-item>
              <el-descriptions-item label="接方确认时间">{{ formatTime(handover.toConfirmTime) }}</el-descriptions-item>
              <el-descriptions-item label="取消原因">{{ handover.cancelReason || "-" }}</el-descriptions-item>
              <el-descriptions-item label="交方签字">
                <el-image
                  v-if="handover.fromSignImg"
                  class="ws-sign-img"
                  :src="handover.fromSignImg"
                  :preview-src-list="[handover.fromSignImg]"
                />
                <span v-else>-</span>
              </el-descriptions-item>
              <el-descriptions-item label="接方签字">
                <el-image
                  v-if="handover.toSignImg"
                  class="ws-sign-img"
                  :src="handover.toSignImg"
                  :preview-src-list="[handover.toSignImg]"
                />
                <span v-else>-</span>
              </el-descriptions-item>
            </el-descriptions>
            <el-empty v-else :image-size="60" :description="handoverError ? '交接单加载失败' : '该方案尚未创建交接单'">
              <el-button v-if="handoverError" type="primary" @click="loadHandover">重试</el-button>
            </el-empty>
          </div>

          <div v-if="canConfirmHandover" class="ws-block">
            <div class="ws-block__title">交接确认（交方 / 接方各自签字，双方到齐才可发车）</div>
            <el-form class="ws-confirm" :model="handoverForm" label-width="84px" @submit.prevent>
              <el-form-item label="确认方" required>
                <el-radio-group v-model="handoverForm.side">
                  <el-radio-button :value="HandoverSide.FROM">交方</el-radio-button>
                  <el-radio-button :value="HandoverSide.TO">接方</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item label="签字图">
                <SingleImageUpload v-model="handoverForm.signImg" :max-file-size="5" />
              </el-form-item>
              <el-form-item label="破损数量">
                <el-input-number v-model="handoverForm.damagedQuantity" :min="0" :precision="0" />
              </el-form-item>
              <el-form-item label="破损说明">
                <el-input v-model="handoverForm.damageRemark" type="textarea" :rows="2" placeholder="选填" />
              </el-form-item>
              <el-form-item>
                <el-button
                  v-hasPerm="['work:station:handover']"
                  type="primary"
                  :loading="handoverSubmitting"
                  @click="handleConfirmHandover"
                >提交确认</el-button>
              </el-form-item>
            </el-form>
          </div>
        </el-tab-pane>

        <!-- ==================== 回单管理 ==================== -->
        <el-tab-pane name="receipt">
          <template #label>回单管理</template>
          <div class="ws-block">
            <div class="ws-form-inline">
              <el-input v-model="receiptQuery.taskTransportId" placeholder="运输任务ID" clearable />
              <el-input ref="receiptOrderInputRef" v-model="receiptQuery.orderId" placeholder="扫码或输入订单ID" clearable />
              <el-button @click="focusScan('receipt')">扫码</el-button>
              <el-select v-model="receiptQuery.state" placeholder="状态" clearable>
                <el-option v-for="item in RECEIPT_STATE_OPTIONS" :key="item.value" :value="item.value" :label="item.label" />
              </el-select>
              <el-select v-model="receiptQuery.source" placeholder="来源" clearable>
                <el-option v-for="item in RECEIPT_SOURCE_OPTIONS" :key="item.value" :value="item.value" :label="item.label" />
              </el-select>
              <el-button type="primary" @click="handleReceiptSearch">查询</el-button>
              <el-button
                v-hasPerm="['work:station:receipt']"
                type="primary"
                plain
                @click="openReceiptDialog"
              >上传回单</el-button>
            </div>
          </div>

          <div class="ws-block">
            <AppTable v-loading="receiptLoading" :data="receiptList" class="page-table" border>
              <el-table-column prop="taskTransportId" label="运输任务ID" min-width="150" show-overflow-tooltip align="center" />
              <el-table-column prop="transportOrderId" label="运单ID" min-width="130" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.transportOrderId || "-" }}</template>
              </el-table-column>
              <el-table-column prop="orderId" label="订单ID" min-width="120" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.orderId || "-" }}</template>
              </el-table-column>
              <el-table-column prop="source" label="来源" width="120" align="center">
                <template #default="{ row }">{{ receiptSourceLabel(row.source) }}</template>
              </el-table-column>
              <el-table-column prop="state" label="状态" width="100" align="center">
                <template #default="{ row }">
                  <el-tag :type="receiptStateTagType(row.state)" effect="plain">{{ receiptStateLabel(row.state) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="回单文件" min-width="120" align="center">
                <template #default="{ row }">
                  <el-link v-if="row.fileUrl" :href="row.fileUrl" target="_blank" type="primary">查看</el-link>
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <el-table-column label="上传时间" min-width="160" align="center">
                <template #default="{ row }">{{ formatTime(row.uploadTime) }}</template>
              </el-table-column>
              <el-table-column label="归档时间" min-width="160" align="center">
                <template #default="{ row }">{{ formatTime(row.archiveTime) }}</template>
              </el-table-column>
              <el-table-column label="核销时间" min-width="160" align="center">
                <template #default="{ row }">{{ formatTime(row.verifyTime) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="150" align="center">
                <template #default="{ row }">
                  <div class="table-actions">
                    <el-button
                      v-if="row.state === ReceiptState.UPLOADED"
                      v-hasPerm="['work:station:archive']"
                      type="primary"
                      link
                      size="small"
                      @click="handleArchive(row as WorkReceipt)"
                    >归档</el-button>
                    <el-button
                      v-if="row.state === ReceiptState.ARCHIVED"
                      v-hasPerm="['work:station:archive']"
                      type="success"
                      link
                      size="small"
                      @click="handleVerify(row as WorkReceipt)"
                    >核销</el-button>
                    <span v-if="![ReceiptState.UPLOADED, ReceiptState.ARCHIVED].includes(row.state as number)">-</span>
                  </div>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty v-if="receiptError" description="回单列表加载失败">
                  <el-button type="primary" @click="loadReceipts">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无回单记录" :image-size="60" />
              </template>
            </AppTable>
            <div class="page-pagination">
              <el-pagination
                v-model:current-page="receiptQuery.page"
                v-model:page-size="receiptQuery.pageSize"
                :page-sizes="[10, 20, 50, 100]"
                :total="receiptTotal"
                background
                layout="total, sizes, prev, pager, next, jumper"
                @size-change="handleReceiptSizeChange"
                @current-change="loadReceipts"
              />
            </div>
          </div>
        </el-tab-pane>

        <!-- ==================== 回单挂账 ==================== -->
        <el-tab-pane name="suspense">
          <template #label>回单挂账</template>
          <div class="ws-block">
            <div class="ws-hint">
              签收时回单缺失会自动登记挂账并阻断应收结算；补传或核销后阻断解除，再次触发结算才落应收。
            </div>
            <div class="ws-form-inline">
              <el-select v-model="suspenseQuery.status" placeholder="处理状态" clearable>
                <el-option v-for="item in SUSPENSE_STATUS_OPTIONS" :key="item.value" :value="item.value" :label="item.label" />
              </el-select>
              <el-input v-model="suspenseQuery.orderId" placeholder="订单ID" clearable />
              <el-input v-model="suspenseQuery.reason" placeholder="挂账原因" clearable />
              <el-button type="primary" @click="handleSuspenseSearch">查询</el-button>
            </div>
          </div>

          <div class="ws-block">
            <AppTable v-loading="suspenseLoading" :data="suspenseList" class="page-table" border>
              <el-table-column prop="orderId" label="订单ID" min-width="130" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.orderId || "-" }}</template>
              </el-table-column>
              <el-table-column prop="transportTaskId" label="运输任务ID" min-width="150" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.transportTaskId || "-" }}</template>
              </el-table-column>
              <el-table-column prop="reason" label="挂账原因" width="130" align="center">
                <template #default="{ row }">{{ reasonLabel(row.reason) }}</template>
              </el-table-column>
              <el-table-column prop="status" label="处理状态" width="110" align="center">
                <template #default="{ row }">
                  <el-tag :type="suspenseStatusTagType(row.status)" effect="plain">{{ suspenseStatusLabel(row.status) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="settleBlocked" label="是否阻断结算" width="120" align="center">
                <template #default="{ row }">
                  <el-tag v-if="row.settleBlocked === 1" type="danger" effect="plain">阻断中</el-tag>
                  <el-tag v-else type="info" effect="plain">已解除</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="登记时间" min-width="160" align="center">
                <template #default="{ row }">{{ formatTime(row.registerTime) }}</template>
              </el-table-column>
              <el-table-column label="处理人/处理时间" min-width="170" align="center">
                <template #default="{ row }">{{ handleText(row) }}</template>
              </el-table-column>
              <el-table-column prop="remark" label="处理说明" min-width="160" show-overflow-tooltip align="center">
                <template #default="{ row }">{{ row.remark || "-" }}</template>
              </el-table-column>
              <el-table-column label="操作" width="110" align="center">
                <template #default="{ row }">
                  <el-button
                    v-if="row.status === SuspenseStatus.PENDING"
                    v-hasPerm="['work:station:suspense']"
                    type="primary"
                    link
                    size="small"
                    @click="openSuspenseDialog(row as ReceiptSuspense)"
                  >处理</el-button>
                  <span v-else>-</span>
                </template>
              </el-table-column>
              <template #empty>
                <el-empty v-if="suspenseError" description="挂账清单加载失败">
                  <el-button type="primary" @click="loadSuspense">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无回单挂账" :image-size="60" />
              </template>
            </AppTable>
            <div class="page-pagination">
              <el-pagination
                v-model:current-page="suspenseQuery.page"
                v-model:page-size="suspenseQuery.pageSize"
                :page-sizes="[10, 20, 50, 100]"
                :total="suspenseTotal"
                background
                layout="total, sizes, prev, pager, next, jumper"
                @size-change="handleSuspenseSizeChange"
                @current-change="loadSuspense"
              />
            </div>
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 回单上传对话框 -->
    <el-dialog v-model="receiptDialogVisible" title="上传回单（管理端补传）" width="520px">
      <el-form :model="receiptForm" label-width="96px" @submit.prevent>
        <el-form-item label="运输任务ID" required>
          <el-input v-model="receiptForm.taskTransportId" placeholder="必填" clearable />
        </el-form-item>
        <el-form-item label="运单ID">
          <el-input v-model="receiptForm.transportOrderId" placeholder="选填" clearable />
        </el-form-item>
        <el-form-item label="订单ID">
          <el-input ref="uploadOrderInputRef" v-model="receiptForm.orderId" placeholder="扫码或选填，便于结算侧定位" clearable />
          <el-button @click="focusScan('upload')">扫码</el-button>
        </el-form-item>
        <el-form-item label="来源">
          <el-select v-model="receiptForm.source">
            <el-option
              v-for="item in RECEIPT_SOURCE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="回单文件" required>
          <SingleImageUpload v-model="receiptForm.fileUrl" :max-file-size="10" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="receiptForm.remark" type="textarea" :rows="2" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="receiptDialogVisible = false">取消</el-button>
          <el-button
            v-hasPerm="['work:station:receipt']"
            type="primary"
            :loading="receiptSubmitting"
            @click="handleReceiptUpload"
          >保存</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 挂账处理对话框 -->
    <el-dialog v-model="suspenseDialogVisible" title="处理回单挂账" width="520px">
      <el-form :model="suspenseForm" label-width="96px" @submit.prevent>
        <el-form-item label="处理结果" required>
          <el-radio-group v-model="suspenseForm.status">
            <el-radio-button :value="SuspenseStatus.UPLOADED">已补传</el-radio-button>
            <el-radio-button :value="SuspenseStatus.VERIFIED">已核销</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="回单文件">
          <SingleImageUpload v-model="suspenseForm.fileUrl" :max-file-size="10" />
        </el-form-item>
        <el-form-item label="处理说明">
          <el-input v-model="suspenseForm.remark" type="textarea" :rows="2" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="suspenseDialogVisible = false">取消</el-button>
          <el-button
            v-hasPerm="['work:station:suspense']"
            type="primary"
            :loading="suspenseSubmitting"
            @click="handleSuspenseSubmit"
          >保存</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onBeforeUnmount, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import { registerScanHandler } from "@/utils/scan-bus";
import LoadPlanAPI, { LoadPlanStatus, type LoadPlan } from "@/api/load-plan";
import WorkStationAPI, {
  HandoverSide,
  HandoverStatus,
  ReceiptSource,
  ReceiptState,
  SuspenseStatus,
  type CheckinParams,
  type HandoverConfirmParams,
  type HandoverOrder,
  type ReceiptQuery,
  type ReceiptSuspense,
  type StationCheckin,
  type SuspenseQuery,
  type WorkReceipt,
} from "@/api/work-station";

type TagType = "primary" | "success" | "info" | "warning" | "danger";

const PLAN_STATUS_OPTIONS: { value: LoadPlanStatus; label: string; type: TagType }[] = [
  { value: LoadPlanStatus.PENDING_MANUAL, label: "待人工", type: "warning" },
  { value: LoadPlanStatus.CONFIRMED, label: "已确认", type: "primary" },
  { value: LoadPlanStatus.LOADING, label: "装车中", type: "primary" },
  { value: LoadPlanStatus.SEALED, label: "已封签", type: "success" },
  { value: LoadPlanStatus.DEPARTED, label: "已发车", type: "primary" },
  { value: LoadPlanStatus.UNLOADED, label: "已卸车", type: "success" },
  { value: LoadPlanStatus.CANCELLED, label: "已取消", type: "info" },
];

const RECEIPT_STATE_OPTIONS: { value: ReceiptState; label: string; type: TagType }[] = [
  { value: ReceiptState.PENDING, label: "待传", type: "warning" },
  { value: ReceiptState.UPLOADED, label: "已传", type: "primary" },
  { value: ReceiptState.ARCHIVED, label: "已归档", type: "success" },
  { value: ReceiptState.VERIFIED, label: "已核销", type: "info" },
];

const RECEIPT_SOURCE_OPTIONS: { value: ReceiptSource; label: string }[] = [
  { value: ReceiptSource.POD, label: "POD照片" },
  { value: ReceiptSource.DRIVER, label: "司机交付凭证" },
  { value: ReceiptSource.MANUAL, label: "管理端补传" },
];

const SUSPENSE_STATUS_OPTIONS: { value: SuspenseStatus; label: string; type: TagType }[] = [
  { value: SuspenseStatus.PENDING, label: "待补传", type: "warning" },
  { value: SuspenseStatus.UPLOADED, label: "已补传", type: "primary" },
  { value: SuspenseStatus.VERIFIED, label: "已核销", type: "success" },
];

const planStatusLabel = (status?: number) =>
  PLAN_STATUS_OPTIONS.find((item) => item.value === status)?.label ?? "未知";
const planStatusTagType = (status?: number): TagType =>
  PLAN_STATUS_OPTIONS.find((item) => item.value === status)?.type ?? "info";

const handoverStatusLabel = (status?: number) =>
  (
    {
      [HandoverStatus.PENDING]: "待交接",
      [HandoverStatus.CONFIRMED]: "双方已确认",
      [HandoverStatus.CANCELLED]: "已取消",
    } as Record<number, string>
  )[status ?? -1] ?? "-";
const handoverStatusTagType = (status?: number): TagType => {
  if (status === HandoverStatus.CONFIRMED) {
    return "success";
  }
  if (status === HandoverStatus.CANCELLED) {
    return "info";
  }
  return "warning";
};

const receiptStateLabel = (state?: number) =>
  RECEIPT_STATE_OPTIONS.find((item) => item.value === state)?.label ?? "-";
const receiptStateTagType = (state?: number): TagType =>
  RECEIPT_STATE_OPTIONS.find((item) => item.value === state)?.type ?? "info";

const receiptSourceLabel = (source?: number) =>
  RECEIPT_SOURCE_OPTIONS.find((item) => item.value === source)?.label ?? "-";

const suspenseStatusLabel = (status?: number) =>
  SUSPENSE_STATUS_OPTIONS.find((item) => item.value === status)?.label ?? "-";
const suspenseStatusTagType = (status?: number): TagType =>
  SUSPENSE_STATUS_OPTIONS.find((item) => item.value === status)?.type ?? "info";

const reasonLabel = (reason?: string) => (reason === "RECEIPT_MISSING" ? "回单缺失" : reason || "-");

/** LocalDateTime 序列化形如 2026-12-20T10:00:00，展示去掉 T */
const formatTime = (value?: string) => (value ? value.replace("T", " ").slice(0, 19) : "-");

// ==================== 方案定位 ====================

const planId = ref("");
const plan = ref<LoadPlan | null>(null);
const planLoading = ref(false);
const planInputRef = ref<{ focus?: () => void } | null>(null);
const receiptOrderInputRef = ref<{ focus?: () => void } | null>(null);
const uploadOrderInputRef = ref<{ focus?: () => void } | null>(null);

async function loadPlan() {
  const id = planId.value.trim();
  if (!id) {
    ElMessage.warning("请先输入配载方案ID");
    return;
  }
  planLoading.value = true;
  try {
    plan.value = await LoadPlanAPI.detail(id);
  } catch {
    plan.value = null;
    return; // 失败由拦截器统一提示
  } finally {
    planLoading.value = false;
  }
  await Promise.all([loadCheckin(), loadHandover()]);
}

// ==================== 到场签到 ====================

const activeTab = ref("checkin");

const checkinForm = reactive<{ dockCode: string; remark: string }>({ dockCode: "", remark: "" });
const checkinList = ref<StationCheckin[]>([]);
const checkinLoading = ref(false);
const checkinError = ref(false);
const checkinSubmitting = ref(false);

async function loadCheckin() {
  const id = planId.value.trim();
  if (!id) {
    checkinList.value = [];
    checkinError.value = false;
    return;
  }
  checkinLoading.value = true;
  checkinError.value = false;
  try {
    const record = await WorkStationAPI.findCheckin(id);
    checkinList.value = record ? [record] : [];
  } catch {
    checkinError.value = true;
    checkinList.value = [];
  } finally {
    checkinLoading.value = false;
  }
}

async function handleCheckin() {
  const id = planId.value.trim();
  if (!id) {
    ElMessage.warning("请先加载配载方案");
    return;
  }
  const payload: CheckinParams = {
    planId: id,
    taskTransportId: plan.value?.taskId,
    truckId: plan.value?.truckId,
    dockCode: checkinForm.dockCode.trim() || undefined,
    remark: checkinForm.remark.trim() || undefined,
  };
  checkinSubmitting.value = true;
  try {
    await WorkStationAPI.checkin(payload);
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    checkinSubmitting.value = false;
  }
  ElMessage.success("到场签到成功");
  await Promise.all([loadCheckin(), loadPlan()]);
}

// ==================== 交接单 ====================

const handover = ref<HandoverOrder | null>(null);
const handoverError = ref(false);
const handoverCreating = ref(false);
const handoverSubmitting = ref(false);

const handoverForm = reactive<{
  side: HandoverSide;
  signImg: string;
  damagedQuantity?: number;
  damageRemark: string;
}>({
  side: HandoverSide.FROM,
  signImg: "",
  damagedQuantity: undefined,
  damageRemark: "",
});

const canConfirmHandover = computed(() => handover.value?.status === HandoverStatus.PENDING);

const damagedText = computed(() => {
  const order = handover.value;
  if (!order) {
    return "-";
  }
  if (order.damagedQuantity == null) {
    return "无";
  }
  const remark = order.damageRemark ? `（${order.damageRemark}）` : "";
  return `${order.damagedQuantity} 件${remark}`;
});

async function loadHandover() {
  const id = planId.value.trim();
  if (!id) {
    handover.value = null;
    handoverError.value = false;
    return;
  }
  try {
    handover.value = await WorkStationAPI.findHandover(id);
    handoverError.value = false;
  } catch {
    handover.value = null;
    handoverError.value = true;
  }
}

async function handleCreateHandover() {
  const id = planId.value.trim();
  if (!id) {
    ElMessage.warning("请先加载配载方案");
    return;
  }
  handoverCreating.value = true;
  try {
    handover.value = await WorkStationAPI.createHandover(id);
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    handoverCreating.value = false;
  }
  ElMessage.success("交接单已创建");
}

async function handleConfirmHandover() {
  const order = handover.value;
  if (!order?.id) {
    ElMessage.warning("请先创建交接单");
    return;
  }
  const payload: HandoverConfirmParams = {
    handoverId: order.id,
    side: handoverForm.side,
    signImg: handoverForm.signImg || undefined,
    damagedQuantity: handoverForm.damagedQuantity,
    damageRemark: handoverForm.damageRemark.trim() || undefined,
  };
  handoverSubmitting.value = true;
  try {
    handover.value = await WorkStationAPI.confirmHandover(payload);
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    handoverSubmitting.value = false;
  }
  ElMessage.success(handover.value?.status === HandoverStatus.CONFIRMED ? "双方已确认，可发车" : "确认已提交");
  handoverForm.signImg = "";
  handoverForm.damageRemark = "";
  handoverForm.damagedQuantity = undefined;
}

// ==================== 回单管理 ====================

const receiptQuery = reactive<ReceiptQuery>({
  page: 1,
  pageSize: 10,
  taskTransportId: "",
  orderId: "",
});
const receiptList = ref<WorkReceipt[]>([]);
const receiptTotal = ref(0);
const receiptLoading = ref(false);
const receiptError = ref(false);

const receiptDialogVisible = ref(false);
const receiptSubmitting = ref(false);
const receiptForm = reactive<{
  taskTransportId: string;
  transportOrderId: string;
  orderId: string;
  source: ReceiptSource;
  fileUrl: string;
  remark: string;
}>({
  taskTransportId: "",
  transportOrderId: "",
  orderId: "",
  source: ReceiptSource.MANUAL,
  fileUrl: "",
  remark: "",
});

function handleReceiptSizeChange(): void {
  receiptQuery.page = 1;
  loadReceipts();
}

async function loadReceipts() {
  receiptLoading.value = true;
  receiptError.value = false;
  try {
    const result = await WorkStationAPI.pageReceipt(receiptQuery);
    receiptList.value = result.records ?? [];
    receiptTotal.value = result.total ?? 0;
  } catch {
    receiptError.value = true;
    receiptList.value = [];
    receiptTotal.value = 0;
  } finally {
    receiptLoading.value = false;
  }
}

function handleReceiptSearch(): void {
  receiptQuery.page = 1;
  loadReceipts();
}

function openReceiptDialog(): void {
  // 已加载方案时，默认带出运输任务ID，减少手工录入
  receiptForm.taskTransportId = plan.value?.taskId ?? "";
  receiptForm.transportOrderId = "";
  receiptForm.orderId = "";
  receiptForm.source = ReceiptSource.MANUAL;
  receiptForm.fileUrl = "";
  receiptForm.remark = "";
  receiptDialogVisible.value = true;
}

async function handleReceiptUpload() {
  if (!receiptForm.taskTransportId.trim()) {
    ElMessage.warning("请填写运输任务ID");
    return;
  }
  if (!receiptForm.fileUrl) {
    ElMessage.warning("请上传回单文件");
    return;
  }
  receiptSubmitting.value = true;
  try {
    await WorkStationAPI.uploadReceipt({
      taskTransportId: receiptForm.taskTransportId.trim(),
      transportOrderId: receiptForm.transportOrderId.trim() || undefined,
      orderId: receiptForm.orderId.trim() || undefined,
      source: receiptForm.source,
      fileUrl: receiptForm.fileUrl,
      remark: receiptForm.remark.trim() || undefined,
    });
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    receiptSubmitting.value = false;
  }
  ElMessage.success("回单已上传");
  receiptDialogVisible.value = false;
  await loadReceipts();
}

async function handleArchive(row: WorkReceipt) {
  try {
    await WorkStationAPI.archiveReceipt(row.id ?? "");
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("回单已归档");
  await loadReceipts();
}

async function handleVerify(row: WorkReceipt) {
  try {
    await WorkStationAPI.verifyReceipt(row.id ?? "");
  } catch {
    return; // 失败由拦截器统一提示
  }
  ElMessage.success("回单已核销");
  await loadReceipts();
}

// ==================== 回单挂账 ====================

const suspenseQuery = reactive<SuspenseQuery>({
  page: 1,
  pageSize: 10,
  status: SuspenseStatus.PENDING,
  orderId: "",
  reason: "",
});
const suspenseList = ref<ReceiptSuspense[]>([]);
const suspenseTotal = ref(0);
const suspenseLoading = ref(false);
const suspenseError = ref(false);

const suspenseDialogVisible = ref(false);
const suspenseSubmitting = ref(false);
const suspenseForm = reactive<{
  id: string;
  status: SuspenseStatus;
  fileUrl: string;
  remark: string;
}>({
  id: "",
  status: SuspenseStatus.UPLOADED,
  fileUrl: "",
  remark: "",
});

const handleText = (row: ReceiptSuspense) => {
  const time = formatTime(row.handleTime);
  return row.handleBy ? `${row.handleBy} / ${time}` : time;
};

function handleSuspenseSizeChange(): void {
  suspenseQuery.page = 1;
  loadSuspense();
}

async function loadSuspense() {
  suspenseLoading.value = true;
  suspenseError.value = false;
  try {
    const result = await WorkStationAPI.suspensePage(suspenseQuery);
    suspenseList.value = result.records ?? [];
    suspenseTotal.value = result.total ?? 0;
  } catch {
    suspenseError.value = true;
    suspenseList.value = [];
    suspenseTotal.value = 0;
  } finally {
    suspenseLoading.value = false;
  }
}

function handleSuspenseSearch(): void {
  suspenseQuery.page = 1;
  loadSuspense();
}

function openSuspenseDialog(row: ReceiptSuspense): void {
  suspenseForm.id = row.id ?? "";
  suspenseForm.status = SuspenseStatus.UPLOADED;
  suspenseForm.fileUrl = "";
  suspenseForm.remark = "";
  suspenseDialogVisible.value = true;
}

async function handleSuspenseSubmit() {
  suspenseSubmitting.value = true;
  try {
    await WorkStationAPI.suspenseHandle({
      id: suspenseForm.id,
      status: suspenseForm.status,
      fileUrl: suspenseForm.fileUrl || undefined,
      remark: suspenseForm.remark.trim() || undefined,
    });
  } catch {
    return; // 失败由拦截器统一提示
  } finally {
    suspenseSubmitting.value = false;
  }
  ElMessage.success("挂账已处理，结算阻断解除");
  suspenseDialogVisible.value = false;
  await loadSuspense();
}

// 扫码焦点上下文：上传回单弹窗优先，其次按最近点选的「扫码」按钮/当前页签分发（S8）
type ScanTarget = "plan" | "receipt" | "upload";
let scanTarget: ScanTarget = "plan";

function focusScan(target: ScanTarget): void {
  scanTarget = target;
  const targets = {
    plan: planInputRef,
    receipt: receiptOrderInputRef,
    upload: uploadOrderInputRef,
  };
  targets[target].value?.focus?.();
  ElMessage.info("请扫方案/订单条码，内容将自动填入");
}

const unregisterScanHandler = registerScanHandler((code) => {
  // 三处接口均按数字 ID 处理，非数字明确提示，绝不静默转换
  if (!/^\d{6,24}$/.test(code)) {
    ElMessage.warning("请扫方案/订单条码或输入数字ID");
    return true;
  }
  const target: ScanTarget = receiptDialogVisible.value ? "upload" : scanTarget;
  if (target === "upload") {
    receiptForm.orderId = code;
    ElMessage.success("已填入订单ID，请核对运输任务ID与运单ID");
  } else if (activeTab.value === "receipt" || target === "receipt") {
    receiptQuery.orderId = code;
    handleReceiptSearch();
    ElMessage.success("已按订单ID查询回单");
  } else {
    planId.value = code;
    void loadPlan();
  }
  return true;
});

onMounted(() => {
  loadReceipts();
  loadSuspense();
});

onBeforeUnmount(() => {
  unregisterScanHandler();
});
</script>

<style scoped lang="scss">
/* 仅使用 DESIGN.md token；区块间距走全局变量 */
.ws-plan {
  margin-bottom: var(--space-4);
}

/* 方案定位行：输入框 + 扫码成组留在左侧，「加载方案」由全局 .page-search 规则推到最右。
   全局会把所有含按钮的 form-item 推右，这里用更高特异性把字段项拉回，避免输入框被挤到换行 */
.ws-plan-search.page-search .el-form-item.ws-plan-field {
  margin-right: var(--space-3);
  margin-left: 0;
}

.ws-plan-input-row {
  display: flex;
  gap: var(--space-2);
  align-items: center;
}

.ws-plan-input {
  flex: 0 1 400px;
  width: 400px;
  max-width: 100%;
}

.ws-hint {
  margin-bottom: var(--space-3);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.ws-tabs {
  margin-top: var(--space-4);
}

.ws-block {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
  margin-bottom: var(--space-4);
  background: var(--fill-hover);
  border-radius: var(--radius-md);
}

.ws-block:last-child {
  margin-bottom: 0;
}

.ws-block__title {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.ws-form-inline {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
  align-items: center;
}

.ws-sign-img {
  width: var(--space-8);
  height: var(--space-8);
}

/* 窄屏：本页表格直接放在 .ws-block 里，外层 .el-tabs__content 是 overflow: hidden，
   会把超宽表格整块裁掉且无法滚动。改由 .ws-block 自身横向滚动兜住：
   flex 容器的溢出子项不计入 scrollWidth，故此处退回块级布局，标题吸附左侧保持可见 */
@media (max-width: 767px) {
  .ws-block {
    display: block;
    overflow-x: auto;
    -webkit-overflow-scrolling: touch;

    > * + * {
      margin-top: var(--space-3);
    }

    &__title {
      position: sticky;
      left: 0;
    }
  }

  .ws-plan-input-row {
    flex-wrap: wrap;
    width: 100%;
  }

  .ws-plan-input {
    flex: 1 1 220px;
    width: auto;
  }
}
</style>
