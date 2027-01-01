<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- ============ EMS-01 收件清单 ============ -->
        <el-tab-pane label="收件清单" name="intake">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form :model="intakeQuery" inline @submit.prevent>
                <el-form-item label="运单号">
                  <el-input
                    v-model="intakeQuery.waybillNo"
                    placeholder="精确匹配运单号"
                    clearable
                    class="filter-w200"
                    @keyup.enter="handleIntakeSearch"
                  />
                </el-form-item>
                <el-form-item label="分拣状态">
                  <el-select v-model="intakeQuery.sortStatus" placeholder="全部" clearable class="filter-w140">
                    <el-option v-for="item in INTAKE_SORT_STATUS_LABELS" :key="item" :value="item" :label="INTAKE_SORT_STATUS_LABELS[item]" />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" :loading="intakeLoading" @click="handleIntakeSearch">查询</el-button>
                  <el-button @click="handleIntakeReset">重置</el-button>
                </el-form-item>
              </el-form>
            </div>
            <div class="page-toolbar__right">
              <el-button type="primary" @click="openIntakeDialog">批量收件登记</el-button>
            </div>
          </div>

          <div class="page-table-wrapper">
            <AppTable v-loading="intakeLoading" :data="intakeList" class="page-table" border>
              <template #empty>
                <el-empty v-if="intakeLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadIntake">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无收件记录" :image-size="56" />
              </template>
              <el-table-column prop="waybillNo" label="运单号" min-width="139" show-overflow-tooltip align="center"/>
              <el-table-column prop="pieceCount" label="件数" width="79" align="center" />
              <el-table-column label="称重复核(kg)" width="113" align="center">
                <template #default="scope">{{ money(scope.row.grossWeight) }}</template>
              </el-table-column>
              <el-table-column prop="receiverName" label="收件人" min-width="105" show-overflow-tooltip align="center"/>
              <el-table-column prop="receiverPhone" label="收件电话" width="121" show-overflow-tooltip align="center"/>
              <el-table-column prop="destinationText" label="目的地" min-width="114" show-overflow-tooltip align="center"/>
              <el-table-column label="分拣状态" width="96" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.sortStatus === IntakeSortStatus.SORTED ? 'success' : 'info'" size="small">
                    {{ INTAKE_SORT_STATUS_LABELS[scope.row.sortStatus] }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="交接" width="79" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.handoverStatus === 1 ? 'success' : 'info'" size="small" effect="plain">
                    {{ scope.row.handoverStatus === 1 ? "已交接" : "未交接" }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="createTime" label="收件时间" width="154" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.createTime) }}</span>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="intakeQuery.page"
              v-model:page-size="intakeQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="intakeTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadIntake"
              @current-change="loadIntake"
            />
          </div>
        </el-tab-pane>

        <!-- ============ EMS-02 分拣路由 ============ -->
        <el-tab-pane label="分拣路由" name="sort">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-form :model="ruleQuery" inline @submit.prevent>
                <el-form-item label="规则名称">
                  <el-input
                    v-model="ruleQuery.ruleName"
                    placeholder="规则名称"
                    clearable
                    class="filter-w180"
                    @keyup.enter="handleRuleSearch"
                  />
                </el-form-item>
                <el-form-item label="状态">
                  <el-select v-model="ruleQuery.status" placeholder="全部" clearable class="filter-w120">
                    <el-option v-for="item in RULE_STATUS_LABELS" :key="item" :value="item" :label="RULE_STATUS_LABELS[item]" />
                  </el-select>
                </el-form-item>
                <el-form-item>
                  <el-button type="primary" :loading="ruleLoading" @click="handleRuleSearch">查询</el-button>
                  <el-button @click="handleRuleReset">重置</el-button>
                </el-form-item>
              </el-form>
            </div>
            <div class="page-toolbar__right">
              <el-button type="primary" @click="openRuleDialog()">新增规则</el-button>
              <el-button type="success" :loading="sorting" @click="handleSortRun">执行分拣</el-button>
            </div>
          </div>

          <div class="page-table-wrapper">
            <AppTable v-loading="ruleLoading" :data="ruleList" class="page-table" border>
              <template #empty>
                <el-empty v-if="ruleLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadRules">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无路由规则" :image-size="56" />
              </template>
              <el-table-column prop="ruleName" label="规则名称" min-width="140" show-overflow-tooltip align="center"/>
              <el-table-column prop="destinationPrefix" label="目的地前缀" min-width="120" show-overflow-tooltip align="center"/>
              <el-table-column prop="lineId" label="命中线路" width="100" align="center" />
              <el-table-column label="时效档" width="90" align="center">
                <template #default="scope">{{ TIME_LEVEL_LABELS[scope.row.timeLevel] }}</template>
              </el-table-column>
              <el-table-column prop="priority" label="优先级" width="90" align="center" />
              <el-table-column label="状态" width="90" align="center">
                <template #default="scope">
                  <el-tag :type="scope.row.status === RuleStatus.ENABLED ? 'success' : 'info'" size="small">
                    {{ RULE_STATUS_LABELS[scope.row.status] }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip align="center"/>
              <el-table-column label="操作" width="150" align="center">
                <template #default="scope">
                  <el-button link type="primary" size="small" @click="openRuleDialog(scope.row)">编辑</el-button>
                  <el-button
                    link
                    :type="scope.row.status === RuleStatus.ENABLED ? 'danger' : 'success'"
                    size="small"
                    @click="handleRuleToggle(scope.row)"
                  >
                    {{ scope.row.status === RuleStatus.ENABLED ? "停用" : "启用" }}
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="ruleQuery.page"
              v-model:page-size="ruleQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="ruleTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadRules"
              @current-change="loadRules"
            />
          </div>

          <el-divider content-position="left">装车清单（分拣结果）</el-divider>
          <div class="page-table-wrapper">
            <AppTable v-loading="loadLoading" :data="loadList" class="page-table" border>
              <template #empty>
                <el-empty description="暂无装车清单，执行分拣后生成" :image-size="56" />
              </template>
              <el-table-column prop="lineId" label="线路" width="100" align="center" />
              <el-table-column prop="loadNo" label="装车序号" width="100" align="center" />
              <el-table-column prop="waybillNo" label="运单号" min-width="150" show-overflow-tooltip align="center"/>
              <el-table-column prop="sortTime" label="分拣时间" width="168" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.sortTime) }}</span>
                </template>
              </el-table-column>
            </AppTable>
          </div>
        </el-tab-pane>

        <!-- ============ EMS-03 发运交接 ============ -->
        <el-tab-pane label="发运交接" name="handover">
          <div class="page-toolbar">
            <div class="page-toolbar__left">
              <el-button type="primary" @click="openHandoverDialog">登记交接</el-button>
            </div>
            <div class="page-toolbar__right">
              <el-tag effect="light">交接后自动为每张运单生成派件任务，并回写运单交接状态</el-tag>
            </div>
          </div>
          <div class="page-table-wrapper">
            <AppTable v-loading="handoverLoading" :data="handoverList" class="page-table" border>
              <template #empty>
                <el-empty v-if="handoverLoadError" description="加载失败" :image-size="56">
                  <el-button type="primary" @click="loadHandoverList">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无交接记录" :image-size="56" />
              </template>
              <el-table-column prop="handoverNo" label="交接单号" min-width="180" show-overflow-tooltip align="center"/>
              <el-table-column prop="lineId" label="线路" width="90" align="center" />
              <el-table-column prop="waybillCount" label="运单数" width="90" align="center" />
              <el-table-column label="总重(kg)" width="110" align="center">
                <template #default="scope">{{ money(scope.row.totalWeight) }}</template>
              </el-table-column>
              <el-table-column prop="fromStationId" label="交出网点" width="110" align="center" />
              <el-table-column prop="toStationId" label="接收网点" width="110" align="center" />
              <el-table-column label="交接时间" width="168" align="center">
                <template #default="scope">
                  <span class="page-cell-nowrap">{{ formatTime(scope.row.handoverTime) }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip align="center"/>
            </AppTable>
          </div>
          <div class="page-pagination">
            <el-pagination
              v-model:current-page="handoverQuery.page"
              v-model:page-size="handoverQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="handoverTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadHandoverList"
              @current-change="loadHandoverList"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 批量收件登记弹窗 -->
    <el-dialog v-model="intakeDialogVisible" title="批量收件登记" width="720px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="收件即建运单：逐行填写收发件信息，系统按站点自寄路径创建订单并生成收件清单"
      />
      <div class="intake-scan-bar">
        <el-button plain @click="onIntakeScanHint">扫码枪逐单录入</el-button>
        <el-button plain :loading="intakeOcrLoading" @click="openIntakeOcrPicker">拍照识别面单</el-button>
        <input
          ref="intakeOcrFileRef"
          type="file"
          accept="image/*"
          class="intake-ocr-file"
          @change="handleIntakeOcrChange"
        />
        <span class="intake-scan-tip">扫纯数字订单ID带出历史收件信息，连续扫自动加行</span>
      </div>
      <el-alert
        v-if="intakeOcrRaw"
        class="intake-ocr-raw"
        type="warning"
        :closable="true"
        show-icon
        title="识别原文（请核对下方预填内容）"
        :description="intakeOcrRaw"
        @close="intakeOcrRaw = ''"
      />
      <AppTable :data="intakeForm.items" border class="intake-form-table" max-height="320">
        <el-table-column label="收件人" min-width="140" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.receiverName" placeholder="收件人姓名" />
          </template>
        </el-table-column>
        <el-table-column label="收件电话" min-width="140" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.receiverPhone" placeholder="收件人电话" />
          </template>
        </el-table-column>
        <el-table-column label="收件地址" min-width="200" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.receiverAddress" placeholder="收件地址（必填）" />
          </template>
        </el-table-column>
        <el-table-column label="目的地" min-width="120" align="center">
          <template #default="scope">
            <el-input v-model="scope.row.destinationText" placeholder="如：湖北武汉" />
          </template>
        </el-table-column>
        <el-table-column label="重量(kg)" width="110" align="center">
          <template #default="scope">
            <el-input-number v-model="scope.row.grossWeight" :min="0" :precision="2" :controls="false" class="w-full" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
          <el-button link type="danger" size="small" @click="removeIntakeRow(scope.$index)">删除</el-button>
        </template>
        </el-table-column>
      </AppTable>
      <div class="intake-form-actions">
        <el-button @click="addIntakeRow">增加一行</el-button>
      </div>
      <template #footer>
        <el-button @click="intakeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="intakeSubmitting" @click="submitIntake">确认登记</el-button>
      </template>
    </el-dialog>

    <!-- 路由规则弹窗 -->
    <el-dialog v-model="ruleDialogVisible" :title="ruleForm.id ? '编辑规则' : '新增规则'" width="560px" :close-on-click-modal="false">
      <el-form :model="ruleForm" label-width="100px">
        <el-form-item label="规则名称" required>
          <el-input v-model="ruleForm.ruleName" placeholder="如：湖北件走沪蓉线" />
        </el-form-item>
        <el-form-item label="目的地前缀" required>
          <el-input v-model="ruleForm.destinationPrefix" placeholder="如：湖北（收件目的地 startsWith 匹配）" />
        </el-form-item>
        <el-form-item label="命中线路" required>
          <el-select v-model="ruleForm.lineId" placeholder="选择发运线路" filterable class="w-full">
            <el-option v-for="line in lineOptions" :key="line.id" :value="line.id" :label="line.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="时效档">
          <el-select v-model="ruleForm.timeLevel" class="w-full">
            <el-option v-for="item in TIME_LEVEL_LABELS" :key="item" :value="item" :label="TIME_LEVEL_LABELS[item]" />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="ruleForm.priority" :min="1" :max="999" class="w-full" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="ruleForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="ruleDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="ruleSubmitting" @click="submitRule">保存</el-button>
      </template>
    </el-dialog>

    <!-- 发运交接弹窗 -->
    <el-dialog v-model="handoverDialogVisible" title="登记发运交接" width="520px" :close-on-click-modal="false">
      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="按线路汇总：该线路已分拣且未交接的运单一次性交接，交接单号与总重在服务端生成留痕"
      />
      <el-form :model="handoverForm" label-width="100px">
        <el-form-item label="发运线路" required>
          <el-select v-model="handoverForm.lineId" placeholder="选择线路" filterable class="w-full">
            <el-option v-for="line in lineOptions" :key="line.id" :value="line.id" :label="line.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="交出网点ID" required>
          <el-input v-model="handoverForm.fromStationId" placeholder="网点ID（sys_org）" />
        </el-form-item>
        <el-form-item label="接收网点ID" required>
          <el-input v-model="handoverForm.toStationId" placeholder="接收网点/转运中心ID" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="handoverForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="handoverDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="handoverSubmitting" @click="submitHandover">确认交接</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted, onBeforeUnmount } from "vue";
import { ElMessage } from "element-plus";
import OrderAPI from "@/api/order";
import { registerScanHandler } from "@/utils/scan-bus";
import { recognizeWaybill, disposeOcrWorker } from "@/utils/waybill-ocr";
import EmsAPI, {
  IntakeSortStatus,
  INTAKE_SORT_STATUS_LABELS,
  RuleStatus,
  RULE_STATUS_LABELS,
  TimeLevel,
  TIME_LEVEL_LABELS,
  type BatchIntakeItem,
  type HandoverRecord,
  type IntakeRecord,
  type SortRule,
  type SortResult,
} from "@/api/ems";
import TransportLineAPI, { type TransportLineRecord } from "@/api/transport-line";

defineOptions({ name: "Ems" });

/** ---------- 通用 ---------- */
function money(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toLocaleString("zh-CN", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function formatTime(value?: string | null): string {
  if (!value) return "-";
  return String(value).replace("T", " ").slice(0, 19);
}

const activeTab = ref<"intake" | "sort" | "handover">("intake");

/** ---------- EMS-01 收件清单 ---------- */
const intakeLoading = ref(false);
const intakeLoadError = ref(false);
const intakeList = ref<IntakeRecord[]>([]);
const intakeTotal = ref(0);
const intakeQuery = ref<{ page: number; pageSize: number; waybillNo?: string; sortStatus?: number }>({
  page: 1,
  pageSize: 10,
});

async function loadIntake() {
  intakeLoading.value = true;
  intakeLoadError.value = false;
  try {
    const res = await EmsAPI.intakePage(intakeQuery.value);
    intakeList.value = res?.items ?? [];
    intakeTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态，避免残留上页结果
    intakeLoadError.value = true;
    intakeList.value = [];
    intakeTotal.value = 0;
  } finally {
    intakeLoading.value = false;
  }
}

function handleIntakeSearch() {
  intakeQuery.value.page = 1;
  loadIntake();
}

function handleIntakeReset() {
  intakeQuery.value = { page: 1, pageSize: 10 };
  loadIntake();
}

/** 批量收件弹窗 */
const intakeDialogVisible = ref(false);
const intakeSubmitting = ref(false);
const intakeForm = reactive<{ items: BatchIntakeItem[] }>({ items: [] });

function openIntakeDialog() {
  intakeForm.items = [newIntakeRow()];
  intakeScannedIds.value = [];
  intakeOcrRaw.value = "";
  intakeDialogVisible.value = true;
}

function newIntakeRow(): BatchIntakeItem {
  return {
    pieceCount: 1,
    senderAddress: "",
    receiverName: "",
    receiverPhone: "",
    receiverAddress: "",
    destinationText: "",
    grossWeight: null,
  };
}

function addIntakeRow() {
  intakeForm.items.push(newIntakeRow());
}

// ===== 批量收件扫码 / OCR 预填（《131》S10）=====
const intakeScannedIds = ref<string[]>([]);
const intakeOcrLoading = ref(false);
const intakeOcrRaw = ref("");
const intakeOcrFileRef = ref<HTMLInputElement | null>(null);

function onIntakeScanHint(): void {
  ElMessage.info("请直接扫纯数字订单ID，识别后自动加行");
}

async function applyIntakeScan(code: string): Promise<void> {
  if (intakeScannedIds.value.includes(code)) {
    ElMessage.warning("当前批次已录入，未重复加行");
    return;
  }
  try {
    const res = await OrderAPI.page({ id: code, page: 1, pageSize: 10 } as any);
    const order = res?.items?.[0];
    const row = newIntakeRow();
    if (order) {
      row.receiverName = order.receiverName ?? "";
      row.receiverPhone = order.receiverPhone ?? "";
      row.receiverAddress = [
        order.receiverProvince?.name,
        order.receiverCity?.name,
        order.receiverCounty?.name,
        order.receiverAddress,
      ].filter(Boolean).join("");
      row.destinationText = [order.receiverProvince?.name, order.receiverCity?.name].filter(Boolean).join("");
      ElMessage.success("已带出历史收件信息，请核对");
    } else {
      ElMessage.info("未找到历史客户，请补录新行");
    }
    intakeForm.items.push(row);
    intakeScannedIds.value.push(code);
  } catch {
    ElMessage.error("查询历史订单失败，请手动补录");
    intakeForm.items.push(newIntakeRow());
  }
}

const unregisterIntakeScan = registerScanHandler((code) => {
  if (!intakeDialogVisible.value) return false;
  if (!/^\d{6,24}$/.test(code)) {
    ElMessage.warning("请扫纯数字订单ID");
    return true;
  }
  void applyIntakeScan(code);
  return true;
});

function openIntakeOcrPicker(): void {
  intakeOcrFileRef.value?.click();
}

async function handleIntakeOcrChange(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = "";
  if (!file) return;
  intakeOcrLoading.value = true;
  try {
    const result = await recognizeWaybill(file);
    const row = newIntakeRow();
    row.receiverName = result.receiverName;
    row.receiverPhone = result.receiverPhone;
    row.receiverAddress = result.receiverAddress;
    intakeForm.items.push(row);
    intakeOcrRaw.value = result.rawText || "未识别到文字，请手动录入";
    ElMessage.success(`识别完成，命中 ${result.matchedFields} 项，请核对后提交`);
  } catch {
    ElMessage.error("识别失败，请手动录入");
  } finally {
    intakeOcrLoading.value = false;
  }
}

function removeIntakeRow(index: number) {
  intakeForm.items.splice(index, 1);
  if (intakeForm.items.length === 0) {
    ElMessage.warning("至少保留一行收件明细");
    intakeForm.items.push(newIntakeRow());
  }
}

async function submitIntake() {
  const rows = intakeForm.items.filter((item) => item.receiverName && item.receiverAddress);
  if (rows.length === 0) {
    ElMessage.warning("请至少填写一行完整的收件明细（收件人+收件地址）");
    return;
  }
  intakeSubmitting.value = true;
  try {
    const res = await EmsAPI.batchIntake({ items: rows });
    ElMessage.success(`收件登记完成：成功 ${res?.count ?? rows.length} 单`);
    intakeDialogVisible.value = false;
    loadIntake();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    intakeSubmitting.value = false;
  }
}

/** ---------- EMS-02 分拣路由 ---------- */
const ruleLoading = ref(false);
const ruleLoadError = ref(false);
const ruleList = ref<SortRule[]>([]);
const ruleTotal = ref(0);
const ruleQuery = ref<{ page: number; pageSize: number; ruleName?: string; status?: number }>({
  page: 1,
  pageSize: 10,
});

/** 规则分页 */
async function loadRuleList() {
  ruleLoading.value = true;
  ruleLoadError.value = false;
  try {
    const res = await EmsAPI.rulePage(ruleQuery.value);
    ruleList.value = res?.items ?? [];
    ruleTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态
    ruleLoadError.value = true;
    ruleList.value = [];
    ruleTotal.value = 0;
  } finally {
    ruleLoading.value = false;
  }
}

function handleRuleSearch() {
  ruleQuery.value.page = 1;
  loadRuleList();
}

function handleRuleReset() {
  ruleQuery.value = { page: 1, pageSize: 10 };
  loadRuleList();
}

/** 线路下拉选项（规则与交接共用） */
const lineOptions = ref<TransportLineRecord[]>([]);

async function loadLineOptions() {
  try {
    const res = await TransportLineAPI.page({ page: 1, pageSize: 100 });
    lineOptions.value = res?.items ?? [];
  } catch {
    lineOptions.value = [];
  }
}

/** 规则弹窗 */
const ruleDialogVisible = ref(false);
const ruleSubmitting = ref(false);
const ruleForm = reactive<Partial<SortRule>>({});

function openRuleDialog(row?: SortRule) {
  Object.assign(ruleForm, row ? { ...row } : { ruleName: "", destinationPrefix: "", lineId: undefined, timeLevel: TimeLevel.STANDARD, priority: 100, remark: "" });
  ruleDialogVisible.value = true;
}

async function submitRule() {
  if (!ruleForm.ruleName || !ruleForm.destinationPrefix || !ruleForm.lineId) {
    ElMessage.warning("规则名称/目的地前缀/命中线路为必填");
    return;
  }
  ruleSubmitting.value = true;
  try {
    await EmsAPI.saveRule({ ...ruleForm });
    ElMessage.success("规则已保存");
    ruleDialogVisible.value = false;
    loadRuleList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    ruleSubmitting.value = false;
  }
}

async function handleRuleToggle(row: SortRule) {
  const next = row.status === RuleStatus.ENABLED ? RuleStatus.DISABLED : RuleStatus.ENABLED;
  try {
    await EmsAPI.toggleRuleStatus(row.id, next);
  } catch {
    return; // 失败由拦截器统一提示，列表保持原状
  }
  ElMessage.success(`规则已${RULE_STATUS_LABELS[next]}`);
  loadRuleList();
}

/** 执行分拣 */
const sorting = ref(false);

async function handleSortRun() {
  sorting.value = true;
  try {
    const sorted = await EmsAPI.sortAll();
    ElMessage.success(`分拣完成：本次路由 ${sorted} 单`);
    loadRuleList();
    loadLoadList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    sorting.value = false;
  }
}

/** 装车清单 */
const loadLoading = ref(false);
const loadList = ref<SortResult[]>([]);

async function loadLoadList() {
  loadLoading.value = true;
  try {
    const res = await EmsAPI.sortResultPage({ page: 1, pageSize: 50 });
    loadList.value = res?.items ?? [];
  } catch {
    loadList.value = [];
  } finally {
    loadLoading.value = false;
  }
}

/** ---------- EMS-03 发运交接 ---------- */
const handoverDialogVisible = ref(false);
const handoverSubmitting = ref(false);
const handoverForm = reactive<{ lineId?: number; fromStationId?: string; toStationId?: string; remark?: string }>({});

/** 交接记录（交接留痕列表） */
const handoverLoading = ref(false);
const handoverLoadError = ref(false);
const handoverList = ref<HandoverRecord[]>([]);
const handoverTotal = ref(0);
const handoverQuery = ref<{ page: number; pageSize: number }>({ page: 1, pageSize: 10 });

async function loadHandoverList() {
  handoverLoading.value = true;
  handoverLoadError.value = false;
  try {
    const res = await EmsAPI.handoverPage(handoverQuery.value);
    handoverList.value = res?.items ?? [];
    handoverTotal.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态
    handoverLoadError.value = true;
    handoverList.value = [];
    handoverTotal.value = 0;
  } finally {
    handoverLoading.value = false;
  }
}

function openHandoverDialog() {
  Object.assign(handoverForm, { lineId: undefined, fromStationId: "", toStationId: "", remark: "" });
  handoverDialogVisible.value = true;
}

async function submitHandover() {
  if (!handoverForm.lineId || !handoverForm.fromStationId || !handoverForm.toStationId) {
    ElMessage.warning("发运线路与交出/接收网点为必填");
    return;
  }
  handoverSubmitting.value = true;
  try {
    const res = await EmsAPI.handover({
      lineId: handoverForm.lineId,
      fromStationId: Number(handoverForm.fromStationId),
      toStationId: Number(handoverForm.toStationId),
      remark: handoverForm.remark,
    });
    const created = Number(res?.dispatchTaskCreated ?? 0);
    ElMessage.success(
      created > 0
        ? `交接已登记，已生成 ${created} 条派件任务，运单交接状态已回写`
        : "交接已登记，运单交接状态已回写（无新增派件任务）"
    );
    handoverDialogVisible.value = false;
    loadIntake();
    handoverQuery.value.page = 1;
    loadHandoverList();
  } catch {
    // 错误提示由请求拦截器统一弹出
  } finally {
    handoverSubmitting.value = false;
  }
}

/** ---------- Tab 懒加载 ---------- */
function handleTabChange(name: string | number) {
  if (name === "sort" && ruleList.value.length === 0) {
    loadRuleList();
    loadLoadList();
  }
  if (name === "handover") {
    if (lineOptions.value.length === 0) {
      loadLineOptions();
    }
    loadHandoverList();
  }
}

onMounted(() => {
  loadIntake();
  loadLineOptions();
});

onBeforeUnmount(() => {
  unregisterIntakeScan();
  void disposeOcrWorker();
});
</script>

<style scoped lang="scss">
/* 筛选区控件宽度（原模板内联 style 收口为类，遵 UI 三铁律） */
.filter-w200 {
  width: 200px;
}

.filter-w180 {
  width: 180px;
}

.filter-w140 {
  width: 140px;
}

.filter-w120 {
  width: 120px;
}

.intake-scan-bar {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  margin-top: var(--space-3);
}
.intake-scan-tip {
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-secondary);
}
.intake-ocr-file {
  display: none;
}
.intake-ocr-raw {
  margin-top: var(--space-3);
}
.intake-form-table {
  margin-top: var(--space-4);
}

.intake-form-actions {
  margin-top: var(--space-3);
  text-align: right;
}

</style>
