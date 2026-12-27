<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（member/freightBill 基准范式） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="订单ID" prop="orderId">
              <el-input
                v-model.trim="query.orderId"
                placeholder="请输入订单ID"
                clearable
                class="field-w160"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w140">
                <el-option
                  v-for="(label, value) in EXCEPTION_CLAIM_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="责任方" prop="responsibleParty">
              <el-select
                v-model="query.responsibleParty"
                placeholder="全部责任方"
                clearable
                class="field-w140"
              >
                <el-option
                  v-for="item in partyOptions"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="异常类型" prop="exceptionType">
              <el-select
                v-model="query.exceptionType"
                placeholder="全部类型"
                clearable
                class="field-w160"
              >
                <el-option
                  v-for="item in EXCEPTION_TYPE_OPTIONS"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
                />
              </el-select>
            </el-form-item>
            <el-form-item prop="overdue">
              <el-checkbox v-model="query.overdue">只看超期单</el-checkbox>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'exc:claim:list'" :loading="exporting" @click="handleExport">
            导出
          </el-button>
          <el-button v-hasPerm="'exc:claim:register'" type="primary" @click="openRegister">
            登记理赔
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <!-- 登记时间并进理赔 ID 第二行：10 列平铺在 1280 下会溢出一屏，操作列被挤到可视区外 -->
          <el-table-column prop="id" label="理赔ID / 登记时间" min-width="130" show-overflow-tooltip align="center">
            <template #default="scope">
              <div>{{ scope.row.id }}</div>
              <div class="page-text-sub">{{ scope.row.registerTime || "-" }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="orderId" label="订单ID" min-width="100" show-overflow-tooltip align="center"/>
          <el-table-column label="异常类型" width="96" align="center">
            <template #default="scope">
              <el-tag :type="exceptionTypeTagType(scope.row.exceptionType)" effect="plain">
                {{ exceptionTypeLabel(scope.row.exceptionType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="100" align="center">
            <template #default="scope">
              <div class="status-cell gap-1">
                <el-tag :type="statusTagType(scope.row.status)" effect="light">
                  {{
                    scope.row.statusName ??
                    EXCEPTION_CLAIM_STATUS_LABELS[scope.row.status] ??
                    scope.row.status
                  }}
                </el-tag>
                <el-tag v-if="scope.row.overdue" type="danger" effect="dark">已超期</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="责任方" width="72" align="center">
            <template #default="scope">{{ scope.row.responsiblePartyName ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="定责理由" min-width="96" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.responsibilityReasonName ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="赔付金额" width="88" align="center">
            <template #default="scope">{{ formatMoney(scope.row.compensateAmount) }}</template>
          </el-table-column>
          <el-table-column label="赔付方式" width="96" align="center">
            <template #default="scope">{{ scope.row.compensateTypeName ?? "-" }}</template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center">
            <template #default="scope">
              <!-- 行内收敛为「1 主操作 + 更多」：详情最常用，其余动作收进下拉不丢能力 -->
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row)">
                  详情
                </el-button>
                <el-dropdown
                  trigger="click"
                  @command="(command: string) => onRowCommand(command, scope.row as ExceptionClaimRecord)"
                >
                  <el-button type="primary" link size="small" @click.stop>
                    更多<el-icon class="row-more__icon"><ArrowDown /></el-icon>
                  </el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item v-if="canConfirm(scope.row)" command="confirm">
                        定责
                      </el-dropdown-item>
                      <el-dropdown-item v-if="canCompensate(scope.row)" command="compensate">
                        赔付
                      </el-dropdown-item>
                      <el-dropdown-item v-if="canCancel(scope.row)" command="cancel" divided>
                        取消
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无理赔记录" :image-size="60" />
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

    <!-- 详情抽屉 -->
    <el-drawer v-model="detailVisible" size="min(640px, 92%)" append-to-body>
      <template #header>
        <div class="detail-header gap-2">
          <span>理赔详情 · {{ current?.id }}</span>
          <el-tag v-if="current" :type="statusTagType(current.status)" effect="light">
            {{ current.statusName ?? EXCEPTION_CLAIM_STATUS_LABELS[current.status] }}
          </el-tag>
        </div>
      </template>

      <div v-loading="detailLoading">
        <el-alert
          v-if="current?.overdue"
          type="warning"
          :closable="false"
          show-icon
          title="已超过结案时限，请尽快处理"
          class="mb-3"
        />

        <el-descriptions v-if="current" :column="2" border size="small">
          <el-descriptions-item label="理赔ID">{{ current.id }}</el-descriptions-item>
          <el-descriptions-item label="订单ID">{{ current.orderId }}</el-descriptions-item>
          <el-descriptions-item label="运单ID">
            {{ current.tranOrderId ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="异常类型">
            {{ exceptionTypeLabel(current.exceptionType) }}
          </el-descriptions-item>
          <el-descriptions-item label="责任方">
            {{ current.responsiblePartyName ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="定责理由">
            {{ current.responsibilityReasonName ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="赔付金额">
            {{ formatMoney(current.compensateAmount) }}
          </el-descriptions-item>
          <el-descriptions-item label="赔付方式">
            {{ current.compensateTypeName ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="结案时限">
            {{ current.deadline ?? "-" }}
          </el-descriptions-item>
          <el-descriptions-item label="备注">{{ current.remark ?? "-" }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-section-title mt-4 mb-2">流程留痕</div>
        <el-timeline v-if="current">
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span class="trace-dot w-3 h-3 trace-dot--done" aria-hidden="true"></span>
            </template>
            <div class="trace-item gap-2">
              <b>登记</b>
              <span>
                {{ current.registerTime ?? "-" }} · {{ operatorName(current.registerBy) }}
              </span>
            </div>
          </el-timeline-item>
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span
                class="trace-dot w-3 h-3"
                :class="current.confirmTime ? 'trace-dot--done' : 'trace-dot--pending'"
              ></span>
            </template>
            <div class="trace-item gap-2">
              <b>定责</b>
              <span>
                {{
                  current.confirmTime
                    ? `${current.confirmTime} · ${operatorName(current.confirmBy)}`
                    : "未处理"
                }}
              </span>
            </div>
          </el-timeline-item>
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span
                class="trace-dot w-3 h-3"
                :class="current.compensateTime ? 'trace-dot--done' : 'trace-dot--pending'"
              ></span>
            </template>
            <div class="trace-item gap-2">
              <b>赔付</b>
              <span>
                {{
                  current.compensateTime
                    ? `${current.compensateTime} · ${operatorName(current.compensateBy)}`
                    : "未处理"
                }}
              </span>
            </div>
          </el-timeline-item>
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span
                class="trace-dot w-3 h-3"
                :class="current.cancelTime ? 'trace-dot--cancelled' : 'trace-dot--pending'"
              ></span>
            </template>
            <div class="trace-item gap-2">
              <b>取消</b>
              <span>
                {{
                  current.cancelTime
                    ? `${current.cancelTime} · ${operatorName(current.cancelBy)}`
                    : "未处理"
                }}
              </span>
            </div>
          </el-timeline-item>
        </el-timeline>
      </div>

      <template #footer>
        <div class="drawer-footer gap-2">
          <el-button
            v-if="canConfirm(current)"
            v-hasPerm="'exc:claim:responsibility'"
            type="primary"
            @click="openConfirm(current!)"
          >
            定责
          </el-button>
          <el-button
            v-if="canCompensate(current)"
            v-hasPerm="'exc:claim:compensate'"
            type="primary"
            @click="openCompensate(current!)"
          >
            赔付
          </el-button>
          <el-button
            v-if="canCancel(current)"
            v-hasPerm="'exc:claim:cancel'"
            type="danger"
            plain
            @click="onCancel(current!)"
          >
            取消理赔
          </el-button>
          <el-button @click="detailVisible = false">关闭</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 登记弹窗 -->
    <el-dialog
      v-model="registerVisible"
      title="登记异常理赔"
      width="520px"
      append-to-body
      destroy-on-close
    >
      <el-form
        ref="registerFormRef"
        :model="registerForm"
        :rules="registerRules"
        label-width="90px"
        @submit.prevent
      >
        <el-form-item label="订单ID" prop="orderId">
          <el-input v-model.trim="registerForm.orderId" placeholder="请输入订单ID" />
        </el-form-item>
        <el-form-item label="运单ID" prop="tranOrderId">
          <el-input v-model.trim="registerForm.tranOrderId" placeholder="可空，关联运输运单" />
        </el-form-item>
        <el-form-item label="异常类型" prop="exceptionType">
          <el-select v-model="registerForm.exceptionType" class="w-full">
            <el-option
              v-for="item in EXCEPTION_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="异常说明" prop="remark">
          <el-input
            v-model="registerForm.remark"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="请描述异常情况与当前处理进展（≤500字）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="registerVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitRegister">保存</el-button>
      </template>
    </el-dialog>

    <!-- 定责弹窗（模式 A：列表行与抽屉触发同一个弹窗） -->
    <el-dialog
      v-model="confirmVisible"
      title="理赔定责"
      width="520px"
      append-to-body
      destroy-on-close
    >
      <el-descriptions v-if="current" :column="1" border size="small" class="mb-3">
        <el-descriptions-item label="理赔ID">{{ current.id }}</el-descriptions-item>
        <el-descriptions-item label="订单ID">{{ current.orderId }}</el-descriptions-item>
        <el-descriptions-item label="异常类型">
          {{ exceptionTypeLabel(current.exceptionType) }}
        </el-descriptions-item>
      </el-descriptions>
      <el-form
        ref="confirmFormRef"
        :model="confirmForm"
        :rules="confirmRules"
        label-width="90px"
        @submit.prevent
      >
        <el-form-item label="责任方" prop="responsibleParty">
          <el-select v-model="confirmForm.responsibleParty" class="w-full">
            <el-option
              v-for="item in partyOptions"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="定责理由" prop="responsibilityReason">
          <el-select v-model="confirmForm.responsibilityReason" class="w-full">
            <el-option
              v-for="item in RESPONSIBILITY_REASON_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="confirmVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitConfirm">保存</el-button>
      </template>
    </el-dialog>

    <!-- 赔付弹窗 -->
    <el-dialog
      v-model="compensateVisible"
      title="理赔赔付确认"
      width="520px"
      append-to-body
      destroy-on-close
    >
      <el-descriptions v-if="current" :column="1" border size="small" class="mb-3">
        <el-descriptions-item label="理赔ID">{{ current.id }}</el-descriptions-item>
        <el-descriptions-item label="责任方">
          {{ current.responsiblePartyName ?? "-" }} / {{ current.responsibilityReasonName ?? "-" }}
        </el-descriptions-item>
      </el-descriptions>
      <el-form
        ref="compensateFormRef"
        :model="compensateForm"
        :rules="compensateRules"
        label-width="90px"
        @submit.prevent
      >
        <el-form-item label="赔付方式" prop="compensateType">
          <el-select v-model="compensateForm.compensateType" class="w-full">
            <el-option
              v-for="item in COMPENSATE_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="赔付金额" prop="compensateAmount">
          <el-input-number
            v-model="compensateForm.compensateAmount"
            :min="0.01"
            :max="99999999.99"
            :precision="2"
            :step="100"
            class="w-full"
          />
          <div class="form-hint mt-1">仅登记记账口径，不触发任何支付通道（卡 B 边界）</div>
        </el-form-item>
        <el-form-item label="赔付说明" prop="remark">
          <el-input
            v-model="compensateForm.remark"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="选填，登记赔付依据与后续跟进（≤500字）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="compensateVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCompensate">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { ArrowDown } from "@element-plus/icons-vue";
import CommonSimpleAPI from "@/api/common-simple";
import ExceptionClaimAPI, {
  COMPENSATE_TYPE_OPTIONS,
  EXCEPTION_CLAIM_STATUS_LABELS,
  ExceptionClaimStatus,
  EXCEPTION_TYPE_OPTIONS,
  RESPONSIBILITY_REASON_OPTIONS,
  type ExceptionClaimExportRow,
  type ExceptionClaimRecord,
  type ExceptionClaimType,
  type ResponsibleParty,
  type ResponsibilityReason,
} from "@/api/exception-claim";
import { hasPerm } from "@/utils/auth";
import { useFaultDirectionDict } from "@/utils/business-dicts";

// Q-X56：责任方下拉与文案走 fault_direction 字典（与客服工单同一份，禁两套硬编码）
const { partyOptions, partyLabel: responsiblePartyLabel } = useFaultDirectionDict();

defineOptions({ name: "ExceptionClaim" });

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/* ---------- 展示辅助 ---------- */

const statusTagType = (status?: number): TagType => {
  const map: Record<number, TagType> = {
    [ExceptionClaimStatus.REGISTERED]: "warning",
    [ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED]: "primary",
    [ExceptionClaimStatus.COMPENSATED]: "success",
    [ExceptionClaimStatus.CANCELLED]: "info",
  };
  return (status != null && map[status]) || "info";
};

const exceptionTypeLabel = (type?: string) =>
  EXCEPTION_TYPE_OPTIONS.find((item) => item.value === type)?.label ?? (type || "-");

const exceptionTypeTagType = (type?: string): TagType => {
  const map: Record<string, TagType> = {
    GOODS_DAMAGED: "danger",
    REJECTED: "warning",
    ADDRESS_ERROR: "warning",
    VEHICLE_BREAKDOWN: "primary",
    CARGO_LOSS: "danger",
    DELAY: "warning",
    OTHER: "info",
  };
  return (type && map[type]) || "info";
};

const formatMoney = (value?: number | string | null) => {
  if (value == null || value === "") return "-";
  const num = Number(value);
  return Number.isFinite(num) ? num.toFixed(2) : "-";
};

/** 操作人名称映射（后端只存 userId，前端经用户下拉接口翻译；失败降级显示 ID） */
const userNameMap = ref<Record<string, string>>({});
let userLoaded = false;

async function loadUserNames(): Promise<void> {
  if (userLoaded) return;
  userLoaded = true;
  try {
    const users = await CommonSimpleAPI.userOptions();
    userNameMap.value = Object.fromEntries(
      (users ?? []).map((u) => [String(u.userId), u.name || u.username || String(u.userId)])
    );
  } catch {
    // 用户字典不可用不影响主流程，操作人降级显示 ID
  }
}

const operatorName = (userId?: string | null) => {
  if (userId == null || userId === "") return "-";
  const key = String(userId);
  return userNameMap.value[key] || key;
};

/** 操作权限（三角色分离：前端仅控制显隐，后端 @SaCheckPermission 兜底） */
const can = (perm: string) => hasPerm(perm);
const canConfirm = (row?: ExceptionClaimRecord) =>
  !!row && row.status === ExceptionClaimStatus.REGISTERED && can("exc:claim:responsibility");
const canCompensate = (row?: ExceptionClaimRecord) =>
  !!row &&
  row.status === ExceptionClaimStatus.RESPONSIBILITY_CONFIRMED &&
  can("exc:claim:compensate");
const canCancel = (row?: ExceptionClaimRecord) =>
  !!row && row.status === ExceptionClaimStatus.REGISTERED && can("exc:claim:cancel");

/* ---------- 列表 ---------- */

const query = ref<{
  page: number;
  pageSize: number;
  orderId?: string;
  status?: ExceptionClaimStatus;
  responsibleParty?: ResponsibleParty;
  exceptionType?: ExceptionClaimType;
  overdue?: boolean;
}>({ page: 1, pageSize: 10 });

const loading = ref(false);
const loadError = ref(false);
const list = ref<ExceptionClaimRecord[]>([]);
const total = ref(0);

function handleSizeChange(): void {
  query.value.page = 1;
  loadList();
}

function handleSearch(): void {
  query.value.page = 1;
  loadList();
}

function handleReset(): void {
  query.value = { page: 1, pageSize: query.value.pageSize };
  loadList();
}

/* ---------- 导出（同当前筛选，不分页；后端上限 5000 行） ---------- */

const exporting = ref(false);

/** CSV 表头，列序与后端 exportRows 一致 */
const EXPORT_HEADER = [
  "理赔ID",
  "订单ID",
  "运单ID",
  "异常类型",
  "状态",
  "责任方",
  "定责理由",
  "赔付金额",
  "赔付方式",
  "是否超期",
  "结案时限",
  "登记时间",
  "登记人",
  "定责时间",
  "定责人",
  "赔付时间",
  "赔付人",
  "取消时间",
  "备注",
];

async function handleExport(): Promise<void> {
  exporting.value = true;
  try {
    const rows = await ExceptionClaimAPI.export({
      orderId: query.value.orderId ? Number(query.value.orderId) : undefined,
      status: query.value.status,
      responsibleParty: query.value.responsibleParty,
      exceptionType: query.value.exceptionType,
      overdue: query.value.overdue || undefined,
    });
    if (!rows || rows.length === 0) {
      ElMessage.warning("所选条件下没有理赔记录");
      return;
    }
    downloadCsv(rows);
    ElMessage.success(`已导出 ${rows.length} 条留痕`);
  } catch {
    // 失败已由请求拦截器统一提示，保留筛选条件供重试
  } finally {
    exporting.value = false;
  }
}

/** 行数组 → CSV（BOM 头保证 Excel 中文不乱码） */
function downloadCsv(rows: ExceptionClaimExportRow[]): void {
  const body = rows.map((row) =>
    EXPORT_HEADER.map((key) => row[key] ?? "")
      .map((cell) => `"${String(cell).replace(/"/g, '""')}"`)
      .join(",")
  );
  // CSV 加 BOM，避免 Excel 直开中文乱码
  const csv = `\uFEFF${[EXPORT_HEADER.join(","), ...body].join("\r\n")}`;
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  const stamp = new Date().toISOString().slice(0, 19).replace(/[T:]/g, "");
  link.download = `理赔留痕_${stamp}.csv`;
  link.click();
  URL.revokeObjectURL(url);
}

async function loadList(): Promise<void> {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await ExceptionClaimAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      orderId: query.value.orderId ? Number(query.value.orderId) : undefined,
      status: query.value.status,
      responsibleParty: query.value.responsibleParty,
      exceptionType: query.value.exceptionType,
      overdue: query.value.overdue || undefined,
    });
    list.value = res?.records ?? [];
    total.value = res?.total ?? 0;
  } catch {
    // 失败由拦截器统一提示；清空旧数据并置错误态
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/* ---------- 详情抽屉 ---------- */

const detailVisible = ref(false);
const detailLoading = ref(false);
const current = ref<ExceptionClaimRecord>();

/**
 * 行内「更多」下拉的命令分发
 *
 * @param command 命令名
 * @param row 当前理赔单行
 */
function onRowCommand(command: string, row: ExceptionClaimRecord): void {
  switch (command) {
    case "confirm":
      openConfirm(row);
      break;
    case "compensate":
      openCompensate(row);
      break;
    case "cancel":
      void onCancel(row);
      break;
    default:
      break;
  }
}

function openDetail(row: ExceptionClaimRecord): void {
  current.value = row;
  detailVisible.value = true;
}

/** 动作完成后刷新列表，并同步抽屉内数据（避免用户手动刷新） */
async function refreshAfterAction(): Promise<void> {
  await loadList();
  if (detailVisible.value && current.value) {
    const fresh = list.value.find((row) => row.id === current.value!.id);
    if (fresh) current.value = fresh;
  }
}

/* ---------- 登记 ---------- */

const registerVisible = ref(false);
const registerFormRef = ref<FormInstance>();
const submitting = ref(false);

const registerForm = reactive<{
  orderId: string;
  tranOrderId: string;
  exceptionType: ExceptionClaimType;
  remark: string;
}>({
  orderId: "",
  tranOrderId: "",
  exceptionType: "GOODS_DAMAGED",
  remark: "",
});

const positiveIntValidator = (_rule: unknown, value: string, callback: (error?: Error) => void) => {
  if (!value) return callback(new Error("请输入订单ID"));
  if (!/^\d+$/.test(value)) return callback(new Error("订单ID必须为数字"));
  callback();
};

const optionalPositiveIntValidator = (
  _rule: unknown,
  value: string,
  callback: (error?: Error) => void
) => {
  if (value && !/^\d+$/.test(value)) return callback(new Error("运单ID必须为数字"));
  callback();
};

const registerRules: FormRules<typeof registerForm> = {
  orderId: [{ validator: positiveIntValidator, trigger: "blur" }],
  tranOrderId: [{ validator: optionalPositiveIntValidator, trigger: "blur" }],
  exceptionType: [{ required: true, message: "请选择异常类型", trigger: "change" }],
  remark: [{ required: true, message: "请填写异常说明", trigger: "blur" }],
};

function openRegister(): void {
  registerForm.orderId = "";
  registerForm.tranOrderId = "";
  registerForm.exceptionType = "GOODS_DAMAGED";
  registerForm.remark = "";
  registerVisible.value = true;
}

async function submitRegister(): Promise<void> {
  try {
    await registerFormRef.value?.validate();
  } catch {
    return;
  }
  submitting.value = true;
  try {
    await ExceptionClaimAPI.register({
      orderId: Number(registerForm.orderId),
      tranOrderId: registerForm.tranOrderId ? Number(registerForm.tranOrderId) : undefined,
      exceptionType: registerForm.exceptionType,
      remark: registerForm.remark.trim(),
    });
    ElMessage.success("理赔登记成功");
    registerVisible.value = false;
    await loadList();
  } catch {
    // 失败已由请求拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/* ---------- 定责 ---------- */

const confirmVisible = ref(false);
const confirmFormRef = ref<FormInstance>();

const confirmForm = reactive<{
  responsibleParty?: ResponsibleParty;
  responsibilityReason?: ResponsibilityReason;
}>({
  responsibleParty: undefined,
  responsibilityReason: undefined,
});

const confirmRules: FormRules<typeof confirmForm> = {
  responsibleParty: [{ required: true, message: "请选择责任方", trigger: "change" }],
  responsibilityReason: [{ required: true, message: "请选择定责理由", trigger: "change" }],
};

function openConfirm(row: ExceptionClaimRecord): void {
  current.value = row;
  confirmForm.responsibleParty = undefined;
  confirmForm.responsibilityReason = undefined;
  confirmVisible.value = true;
}

async function submitConfirm(): Promise<void> {
  try {
    await confirmFormRef.value?.validate();
  } catch {
    return;
  }
  if (!current.value) return;
  submitting.value = true;
  try {
    await ExceptionClaimAPI.confirmResponsibility(current.value.id, {
      responsibleParty: confirmForm.responsibleParty!,
      responsibilityReason: confirmForm.responsibilityReason!,
    });
    ElMessage.success("定责完成");
    confirmVisible.value = false;
    await refreshAfterAction();
  } catch {
    // 失败已由请求拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/* ---------- 赔付 ---------- */

const compensateVisible = ref(false);
const compensateFormRef = ref<FormInstance>();

const compensateForm = reactive<{
  compensateType?: string;
  compensateAmount?: number;
  remark: string;
}>({
  compensateType: undefined,
  compensateAmount: undefined,
  remark: "",
});

const compensateRules: FormRules<typeof compensateForm> = {
  compensateType: [{ required: true, message: "请选择赔付方式", trigger: "change" }],
  compensateAmount: [
    { required: true, message: "请输入赔付金额", trigger: "blur" },
    {
      validator: (_rule: unknown, value: number | undefined, callback: (error?: Error) => void) => {
        if (value == null) return callback(new Error("请输入赔付金额"));
        if (!(value > 0)) return callback(new Error("赔付金额必须大于 0"));
        if (value > 99999999.99) return callback(new Error("赔付金额超出上限"));
        callback();
      },
      trigger: "blur",
    },
  ],
};

function openCompensate(row: ExceptionClaimRecord): void {
  current.value = row;
  compensateForm.compensateType = undefined;
  compensateForm.compensateAmount = undefined;
  compensateForm.remark = "";
  compensateVisible.value = true;
}

async function submitCompensate(): Promise<void> {
  try {
    await compensateFormRef.value?.validate();
  } catch {
    return;
  }
  if (!current.value) return;
  submitting.value = true;
  try {
    await ExceptionClaimAPI.compensate(current.value.id, {
      compensateAmount: Number(compensateForm.compensateAmount),
      compensateType:
        compensateForm.compensateType as (typeof COMPENSATE_TYPE_OPTIONS)[number]["value"],
      remark: compensateForm.remark.trim(),
    });
    ElMessage.success("赔付确认完成");
    compensateVisible.value = false;
    await refreshAfterAction();
  } catch {
    // 失败已由请求拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/* ---------- 取消（危险操作二次确认） ---------- */

async function onCancel(row: ExceptionClaimRecord): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确认取消该理赔单（${row.id}）？取消后不可再定责或赔付。`,
      "取消理赔",
      {
        type: "warning",
        // 危险二次确认的动作名直说后果动作，不用泛化的「确定」
        confirmButtonText: "确认取消",
        cancelButtonText: "取消",
      }
    );
  } catch {
    return;
  }
  submitting.value = true;
  try {
    await ExceptionClaimAPI.cancel(row.id);
    ElMessage.success("理赔已取消");
    await refreshAfterAction();
  } catch {
    // 失败已由请求拦截器统一提示
  } finally {
    submitting.value = false;
  }
}

onMounted(() => {
  loadUserNames();
  loadList();
});
</script>

<style lang="scss" scoped>
/* 「更多」下拉的箭头，与文字留一点呼吸 */
.row-more__icon {
  margin-left: var(--space-1);
  font-size: var(--font-tip);
}

/* 表单控件固定宽度（收口为类，避免模板内联样式） */

/* 状态单元格：状态标签与超期标记并排，超期单一眼可辨 */
.status-cell {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
}

/* ---------- 详情抽屉 ---------- */
.detail-header {
  display: flex;
  align-items: center;
}

.detail-section-title {
  font-size: var(--el-font-size-base);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

.trace-item {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  font-size: var(--el-font-size-small);
  color: var(--el-text-color-regular);

  b {
    color: var(--el-text-color-primary);
  }
}

.trace-dot {
  display: block;
  background: var(--el-fill-color-darker);
  border-radius: 50%;

  &--done {
    background: var(--el-color-success);
  }

  &--pending {
    background: var(--el-text-color-placeholder);
  }

  &--cancelled {
    background: var(--el-color-danger);
  }
}

.drawer-footer {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.form-hint {
  width: 100%;
  font-size: var(--el-font-size-extra-small);
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}
</style>
