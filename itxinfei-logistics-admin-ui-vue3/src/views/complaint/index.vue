<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选 + 主操作（对齐 exception-claim 页范式） -->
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
                  v-for="(label, value) in COMPLAINT_STATUS_LABELS"
                  :key="value"
                  :value="Number(value)"
                  :label="label"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="类型" prop="type">
              <el-select v-model="query.type" placeholder="全部类型" clearable class="field-w140">
                <el-option
                  v-for="item in COMPLAINT_TYPE_OPTIONS"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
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
                  v-for="item in RESPONSIBLE_PARTY_OPTIONS"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
                />
              </el-select>
            </el-form-item>
            <el-form-item prop="overdue">
              <el-checkbox v-model="query.overdue">只看超期未结</el-checkbox>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-button v-hasPerm="'exc:complaint:create'" type="primary" @click="openCreate">
            代录工单
          </el-button>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <el-table-column prop="orderNo" label="工单号 / 发起时间" min-width="150" show-overflow-tooltip align="center">
            <template #default="scope">
              <div>{{ scope.row.orderNo }}</div>
              <div class="page-text-sub">{{ scope.row.createTime || "—" }}</div>
            </template>
          </el-table-column>
          <el-table-column prop="orderId" label="订单ID" min-width="100" show-overflow-tooltip align="center">
            <template #default="scope">{{ scope.row.orderId || "—" }}</template>
          </el-table-column>
          <el-table-column prop="title" label="标题" min-width="150" show-overflow-tooltip align="left">
            <template #default="scope">{{ scope.row.title }}</template>
          </el-table-column>
          <el-table-column label="类型" width="96" align="center">
            <template #default="scope">
              <el-tag :type="typeTagType(scope.row.type)" effect="plain">
                {{ typeLabel(scope.row.type) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120" align="center">
            <template #default="scope">
              <div class="status-cell gap-1">
                <el-tag :type="statusTagType(scope.row.status)" effect="light">
                  {{
                    scope.row.statusName ??
                    COMPLAINT_STATUS_LABELS[scope.row.status] ??
                    scope.row.status
                  }}
                </el-tag>
                <el-tag v-if="isRowOverdue(scope.row)" type="danger" effect="dark">已超期</el-tag>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="来源" width="80" align="center">
            <template #default="scope">{{ COMPLAINT_SOURCE_LABELS[scope.row.source] ?? "—" }}</template>
          </el-table-column>
          <el-table-column label="优先级" width="80" align="center">
            <template #default="scope">
              <el-tag :type="priorityTagType(scope.row.priority)" effect="plain" size="small">
                {{ COMPLAINT_PRIORITY_LABELS[scope.row.priority] ?? "—" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="240" align="center">
            <template #default="scope">
              <div class="table-actions">
                <el-button type="primary" link size="small" @click="openDetail(scope.row)">
                  详情
                </el-button>
                <el-button
                  v-if="canAccept(scope.row)"
                  v-hasPerm="'exc:complaint:accept'"
                  type="primary"
                  link
                  size="small"
                  @click="onAccept(scope.row)"
                >
                  受理
                </el-button>
                <el-button
                  v-if="canFault(scope.row)"
                  v-hasPerm="'exc:complaint:process'"
                  type="primary"
                  link
                  size="small"
                  @click="openProcess(scope.row)"
                >
                  定责
                </el-button>
                <el-button
                  v-if="canCompensate(scope.row)"
                  v-hasPerm="'exc:complaint:process'"
                  type="success"
                  link
                  size="small"
                  @click="openCompensate(scope.row)"
                >
                  赔付
                </el-button>
                <el-button
                  v-if="canClose(scope.row)"
                  v-hasPerm="'exc:complaint:close'"
                  type="success"
                  link
                  size="small"
                  @click="onClose(scope.row)"
                >
                  关闭
                </el-button>
                <el-button
                  v-if="canReject(scope.row)"
                  v-hasPerm="'exc:complaint:cancel'"
                  type="danger"
                  link
                  size="small"
                  @click="openReject(scope.row)"
                >
                  驳回
                </el-button>
                <el-button
                  v-if="canCancel(scope.row)"
                  v-hasPerm="'exc:complaint:cancel'"
                  type="danger"
                  link
                  size="small"
                  @click="onCancel(scope.row)"
                >
                  取消
                </el-button>
                <el-button
                  v-if="canToClaim(scope.row)"
                  v-hasPerm="'exc:complaint:toclaim'"
                  type="warning"
                  link
                  size="small"
                  @click="onToClaim(scope.row)"
                >
                  转理赔
                </el-button>
              </div>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无工单" :image-size="60" />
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
          <span>工单详情 · {{ current?.orderNo }}</span>
          <el-tag v-if="current" :type="statusTagType(current.status)" effect="light">
            {{ current.statusName ?? COMPLAINT_STATUS_LABELS[current.status] }}
          </el-tag>
        </div>
      </template>

      <div v-loading="detailLoading">
        <el-alert
          v-if="current && isRowOverdue(current)"
          type="warning"
          :closable="false"
          show-icon
          title="已超过处理时限，请尽快处理"
          class="mb-3"
        />

        <el-descriptions v-if="current" :column="2" border size="small">
          <el-descriptions-item label="工单号">{{ current.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="订单ID">{{ current.orderId ?? "—" }}</el-descriptions-item>
          <el-descriptions-item label="类型">{{ typeLabel(current.reasonType ?? current.type) }}</el-descriptions-item>
          <el-descriptions-item label="优先级">
            {{ COMPLAINT_PRIORITY_LABELS[current.priority] ?? "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="来源">
            {{ COMPLAINT_SOURCE_LABELS[current.source] ?? "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="SLA 场景">
            {{ sceneLabel(current.complaintScene) }}（升级 {{ current.escalationLevel ?? 0 }} 级）
          </el-descriptions-item>
          <el-descriptions-item label="SLA 截止">{{ current.slaDeadline ?? "—" }}</el-descriptions-item>
          <el-descriptions-item label="处理时限">{{ current.deadline ?? "—" }}</el-descriptions-item>
          <el-descriptions-item label="定责方向">
            {{ responsiblePartyLabel(current.faultDirection ?? current.responsibleParty) }}
          </el-descriptions-item>
          <el-descriptions-item label="定责司机">{{ current.responsibleDriverId ?? "—" }}</el-descriptions-item>
          <el-descriptions-item label="受理人">{{ operatorName(current.handlerId) }}</el-descriptions-item>
          <el-descriptions-item label="解决时间">{{ current.resolveTime ?? current.closeTime ?? "—" }}</el-descriptions-item>
          <el-descriptions-item label="关联理赔">
            {{ current.exceptionClaimId ?? current.claimId ?? "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="定责明细" :span="2">
            {{ current.faultDetail ?? "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="处理结论" :span="2">
            {{ current.handleResult ?? "—" }}
          </el-descriptions-item>
          <el-descriptions-item v-if="current.rejectReason" label="驳回原因" :span="2">
            {{ current.rejectReason }}
          </el-descriptions-item>
          <el-descriptions-item v-if="current.closeRemark" label="关闭备注" :span="2">
            {{ current.closeRemark }}
          </el-descriptions-item>
          <el-descriptions-item label="诉求描述" :span="2">{{ current.description }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-section-title mt-4 mb-2">流程留痕</div>
        <el-timeline v-if="current">
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span class="trace-dot w-3 h-3 trace-dot--done" aria-hidden="true"></span>
            </template>
            <div class="trace-item gap-2">
              <b>发起</b>
              <span>{{ current.createTime ?? "—" }} · {{ operatorName(current.createBy) }}</span>
            </div>
          </el-timeline-item>
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span
                class="trace-dot w-3 h-3"
                :class="current.handlerId ? 'trace-dot--done' : 'trace-dot--pending'"
              ></span>
            </template>
            <div class="trace-item gap-2">
              <b>受理</b>
              <span>
                {{
                  current.handlerId
                    ? `${current.updateTime ?? "—"} · ${operatorName(current.handlerId)}`
                    : "未处理"
                }}
              </span>
            </div>
          </el-timeline-item>
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span
                class="trace-dot w-3 h-3"
                :class="(current.faultDirection ?? current.responsibleParty) ? 'trace-dot--done' : 'trace-dot--pending'"
              ></span>
            </template>
            <div class="trace-item gap-2">
              <b>定责</b>
              <span>
                {{
                  (current.faultDirection ?? current.responsibleParty)
                    ? `${current.updateTime ?? "—"} · ${responsiblePartyLabel(current.faultDirection ?? current.responsibleParty)}`
                    : "未处理"
                }}
              </span>
            </div>
          </el-timeline-item>
          <el-timeline-item timestamp-placement="top">
            <template #dot>
              <span class="trace-dot w-3 h-3" :class="endDotClass(current.status)"></span>
            </template>
            <div class="trace-item gap-2">
              <b>{{ current.status === ComplaintStatus.REJECTED ? "驳回" : "关闭" }}</b>
              <span>{{ endTraceText(current) }}</span>
            </div>
          </el-timeline-item>
        </el-timeline>
      </div>

      <template #footer>
        <div class="drawer-footer gap-2">
          <el-button
            v-if="canAccept(current)"
            v-hasPerm="'exc:complaint:accept'"
            type="primary"
            @click="onAccept(current!)"
          >
            受理
          </el-button>
          <el-button
            v-if="canFault(current)"
            v-hasPerm="'exc:complaint:process'"
            type="primary"
            @click="openProcess(current!)"
          >
            定责
          </el-button>
          <el-button
            v-if="canCompensate(current)"
            v-hasPerm="'exc:complaint:process'"
            type="success"
            plain
            @click="openCompensate(current!)"
          >
            赔付
          </el-button>
          <el-button
            v-if="canClose(current)"
            v-hasPerm="'exc:complaint:close'"
            type="success"
            plain
            @click="onClose(current!)"
          >
            关闭工单
          </el-button>
          <el-button
            v-if="canReject(current)"
            v-hasPerm="'exc:complaint:cancel'"
            type="danger"
            plain
            @click="openReject(current!)"
          >
            驳回
          </el-button>
          <el-button
            v-if="canCancel(current)"
            v-hasPerm="'exc:complaint:cancel'"
            type="danger"
            plain
            @click="onCancel(current!)"
          >
            取消工单
          </el-button>
          <el-button @click="detailVisible = false">返回</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 代录工单 -->
    <el-dialog v-model="createVisible" title="代录工单" width="520px" append-to-body destroy-on-close>
      <el-form ref="createFormRef" :model="createForm" :rules="createRules" label-width="90px" @submit.prevent>
        <el-form-item label="订单ID" prop="orderId">
          <el-input v-model.trim="createForm.orderId" placeholder="可空，关联运单" />
        </el-form-item>
        <el-form-item label="工单类型" prop="type">
          <el-select v-model="createForm.type" class="w-full" placeholder="请选择工单类型">
            <el-option
              v-for="item in COMPLAINT_TYPE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="SLA 场景" prop="complaintScene">
          <el-select v-model="createForm.complaintScene" class="w-full" placeholder="按类型自动推断">
            <el-option
              v-for="item in COMPLAINT_SCENE_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="优先级" prop="priority">
          <el-select v-model="createForm.priority" class="w-full" placeholder="默认普通">
            <el-option
              v-for="(label, value) in COMPLAINT_PRIORITY_LABELS"
              :key="value"
              :value="Number(value)"
              :label="label"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="标题" prop="title">
          <el-input v-model="createForm.title" maxlength="128" show-word-limit placeholder="≤128 字" />
        </el-form-item>
        <el-form-item label="诉求描述" prop="description">
          <el-input
            v-model="createForm.description"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请描述客户诉求（≤1000字）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCreate">保存</el-button>
      </template>
    </el-dialog>

    <!-- 定责弹窗（已受理 → 已定责） -->
    <el-dialog v-model="processVisible" title="工单定责" width="520px" append-to-body destroy-on-close>
      <el-descriptions v-if="current" :column="1" border size="small" class="mb-3">
        <el-descriptions-item label="工单号">{{ current.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="标题">{{ current.title }}</el-descriptions-item>
      </el-descriptions>
      <el-form ref="processFormRef" :model="processForm" :rules="processRules" label-width="90px" @submit.prevent>
        <el-form-item label="定责方向" prop="responsibleParty">
          <el-select v-model="processForm.responsibleParty" class="w-full" placeholder="请选择定责方向">
            <el-option
              v-for="item in RESPONSIBLE_PARTY_OPTIONS"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </el-form-item>
        <el-form-item
          v-if="processForm.responsibleParty === 'DRIVER'"
          label="定责司机"
          prop="responsibleDriverId"
        >
          <el-input v-model.trim="processForm.responsibleDriverId" placeholder="请输入 sys_user.id（必填）" />
          <div class="form-hint mt-1">责任方为司机时必填，KPI complaintCount 按此 ID 归因</div>
        </el-form-item>
        <el-form-item label="定责明细" prop="faultDetail">
          <el-input
            v-model="processForm.faultDetail"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="≤1000字"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="processVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitProcess">保存</el-button>
      </template>
    </el-dialog>

    <!-- 赔付弹窗（已定责 → 已赔付） -->
    <el-dialog v-model="compensateVisible" title="赔付登记" width="520px" append-to-body destroy-on-close>
      <el-descriptions v-if="current" :column="1" border size="small" class="mb-3">
        <el-descriptions-item label="工单号">{{ current.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="标题">{{ current.title }}</el-descriptions-item>
      </el-descriptions>
      <el-form @submit.prevent>
        <el-form-item label="赔付结论" label-width="90px">
          <el-input
            v-model.trim="compensateForm.handleResult"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="选填，记录 EXC-01 赔付结论（≤1000字）"
          />
        </el-form-item>
        <el-form-item label="理赔单ID" label-width="90px">
          <el-input v-model.trim="compensateForm.exceptionClaimId" placeholder="选填，回填 EXC-01 理赔单ID" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="compensateVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitCompensate">保存</el-button>
      </template>
    </el-dialog>

    <!-- 驳回弹窗（已提交/已受理 → 已驳回） -->
    <el-dialog v-model="rejectVisible" title="驳回工单" width="520px" append-to-body destroy-on-close>
      <el-descriptions v-if="current" :column="1" border size="small" class="mb-3">
        <el-descriptions-item label="工单号">{{ current.orderNo }}</el-descriptions-item>
        <el-descriptions-item label="标题">{{ current.title }}</el-descriptions-item>
      </el-descriptions>
      <el-form ref="rejectFormRef" :model="rejectForm" :rules="rejectRules" label-width="90px" @submit.prevent>
        <el-form-item label="驳回原因" prop="rejectReason">
          <el-input
            v-model.trim="rejectForm.rejectReason"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="必填，说明驳回依据（≤500字）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import CommonSimpleAPI from "@/api/common-simple";
import ComplaintAPI, {
  COMPLAINT_PRIORITY_LABELS,
  COMPLAINT_SCENE_OPTIONS,
  COMPLAINT_SOURCE_LABELS,
  COMPLAINT_STATUS_LABELS,
  COMPLAINT_TYPE_OPTIONS,
  ComplaintStatus,
  RESPONSIBLE_PARTY_OPTIONS,
  type ComplaintRecord,
  type ComplaintScene,
  type ComplaintType,
  type ResponsibleParty,
} from "@/api/complaint";
import { hasPerm } from "@/utils/auth";

defineOptions({ name: "Complaint" });

type TagType = "primary" | "success" | "info" | "warning" | "danger";

/* ---------- 展示辅助 ---------- */

const statusTagType = (status?: number): TagType => {
  const map: Record<number, TagType> = {
    [ComplaintStatus.SUBMITTED]: "warning",
    [ComplaintStatus.ACCEPTED]: "primary",
    [ComplaintStatus.FAULT_CONFIRMED]: "warning",
    [ComplaintStatus.COMPENSATED]: "success",
    [ComplaintStatus.CLOSED]: "info",
    [ComplaintStatus.REJECTED]: "danger",
  };
  return (status != null && map[status]) || "info";
};

const sceneLabel = (scene?: string) =>
  COMPLAINT_SCENE_OPTIONS.find((item) => item.value === scene)?.label ?? (scene || "默认");

const typeLabel = (type?: string) =>
  COMPLAINT_TYPE_OPTIONS.find((item) => item.value === type)?.label ?? (type || "—");

const typeTagType = (type?: string): TagType => {
  const map: Record<string, TagType> = {
    ATTITUDE: "warning",
    DELAY: "warning",
    INFO_MISMATCH: "primary",
    OVERCHARGE: "danger",
    LOSS: "danger",
    DAMAGE: "danger",
    OTHER: "info",
  };
  return (type && map[type]) || "info";
};

const priorityTagType = (p?: number): TagType => {
  if (p === 1) return "danger";
  if (p === 3) return "info";
  return "warning";
};

const responsiblePartyLabel = (party?: string) => {
  if (!party) return "—";
  return RESPONSIBLE_PARTY_OPTIONS.find((o) => o.value === party)?.label ?? party;
};

/** 前端读时计算超期：未结（已提交/已受理/已定责/已赔付）且已过 deadline。 */
const isRowOverdue = (row?: ComplaintRecord): boolean => {
  if (!row) return false;
  if (![1, 2, 3, 4].includes(row.status)) return false;
  if (!row.deadline) return false;
  const t = new Date(row.deadline).getTime();
  return Number.isFinite(t) && t < Date.now();
};

const endDotClass = (status?: ComplaintStatus): string => {
  if (status === ComplaintStatus.CLOSED) return "trace-dot--done";
  if (status === ComplaintStatus.REJECTED) return "trace-dot--cancelled";
  return "trace-dot--pending";
};

const endTraceText = (row: ComplaintRecord): string => {
  if (row.status === ComplaintStatus.CLOSED) return row.resolveTime ?? row.closeTime ?? "—";
  if (row.status === ComplaintStatus.REJECTED) return row.rejectReason ?? row.updateTime ?? "—";
  return "未处理";
};

/* ---------- 操作人字典（后端只存 userId，前端经 userOptions 翻译；失败降级为 ID） ---------- */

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

const operatorName = (userId?: string | number | null) => {
  if (userId == null || userId === "") return "—";
  const key = String(userId);
  return userNameMap.value[key] || key;
};

/* ---------- 动作显隐（前端仅控 UI，后端 @SaCheckPermission 兜底） ---------- */

const can = (perm: string) => hasPerm(perm);
const canAccept = (row?: ComplaintRecord) =>
  !!row && row.status === ComplaintStatus.SUBMITTED && can("exc:complaint:accept");
const canFault = (row?: ComplaintRecord) =>
  !!row && row.status === ComplaintStatus.ACCEPTED && can("exc:complaint:process");
const canCompensate = (row?: ComplaintRecord) =>
  !!row && row.status === ComplaintStatus.FAULT_CONFIRMED && can("exc:complaint:process");
const canClose = (row?: ComplaintRecord) =>
  !!row &&
  (row.status === ComplaintStatus.FAULT_CONFIRMED || row.status === ComplaintStatus.COMPENSATED) &&
  can("exc:complaint:close");
const canReject = (row?: ComplaintRecord) =>
  !!row &&
  (row.status === ComplaintStatus.SUBMITTED || row.status === ComplaintStatus.ACCEPTED) &&
  can("exc:complaint:cancel");
const canCancel = (row?: ComplaintRecord) =>
  !!row && row.status === ComplaintStatus.SUBMITTED && can("exc:complaint:cancel");
const canToClaim = (row?: ComplaintRecord) =>
  !!row &&
  (row.reasonType ?? row.type) === "DAMAGE" &&
  !(row.exceptionClaimId ?? row.claimId) &&
  [ComplaintStatus.ACCEPTED, ComplaintStatus.FAULT_CONFIRMED, ComplaintStatus.COMPENSATED].includes(
    row.status
  ) &&
  can("exc:complaint:toclaim");

/* ---------- 列表 ---------- */

const query = ref<{
  page: number;
  pageSize: number;
  orderId?: string;
  status?: ComplaintStatus;
  type?: ComplaintType;
  responsibleParty?: ResponsibleParty;
  overdue?: boolean;
  complaintScene?: ComplaintScene;
  escalationLevel?: number;
}>({ page: 1, pageSize: 10 });

const loading = ref(false);
const loadError = ref(false);
const list = ref<ComplaintRecord[]>([]);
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

async function loadList(): Promise<void> {
  loading.value = true;
  loadError.value = false;
  try {
    const res = await ComplaintAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      orderId: query.value.orderId ? Number(query.value.orderId) : undefined,
      status: query.value.status,
      type: query.value.type,
      responsibleParty: query.value.responsibleParty,
      overdue: query.value.overdue || undefined,
    });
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

/* ---------- 详情抽屉 ---------- */

const detailVisible = ref(false);
const detailLoading = ref(false);
const current = ref<ComplaintRecord>();

function openDetail(row: ComplaintRecord): void {
  current.value = row;
  detailVisible.value = true;
}

async function refreshAfterAction(): Promise<void> {
  await loadList();
  if (detailVisible.value && current.value) {
    const fresh = list.value.find((row) => row.id === current.value!.id);
    if (fresh) current.value = fresh;
  }
}

/* ---------- 代录 ---------- */

const createVisible = ref(false);
const createFormRef = ref<FormInstance>();
const submitting = ref(false);

const createForm = reactive<{
  orderId: string;
  type?: ComplaintType;
  complaintScene?: ComplaintScene;
  title: string;
  description: string;
  priority?: number;
}>({
  orderId: "",
  type: undefined,
  complaintScene: undefined,
  title: "",
  description: "",
  priority: undefined,
});

const optionalPositiveIntValidator = (
  _rule: unknown,
  value: string,
  callback: (error?: Error) => void
) => {
  if (value && !/^\d+$/.test(value)) return callback(new Error("订单ID必须为数字"));
  callback();
};

const createRules: FormRules<typeof createForm> = {
  orderId: [{ validator: optionalPositiveIntValidator, trigger: "blur" }],
  type: [{ required: true, message: "请选择工单类型", trigger: "change" }],
  title: [{ required: true, message: "请填写标题", trigger: "blur" }],
  description: [{ required: true, message: "请填写诉求描述", trigger: "blur" }],
};

function openCreate(): void {
  createForm.orderId = "";
  createForm.type = undefined;
  createForm.complaintScene = undefined;
  createForm.title = "";
  createForm.description = "";
  createForm.priority = undefined;
  createVisible.value = true;
}

async function submitCreate(): Promise<void> {
  try {
    await createFormRef.value?.validate();
  } catch {
    return;
  }
  submitting.value = true;
  try {
    await ComplaintAPI.create({
      type: createForm.type!,
      title: createForm.title.trim(),
      description: createForm.description.trim(),
      orderId: createForm.orderId ? Number(createForm.orderId) : undefined,
      priority: createForm.priority,
      complaintScene: createForm.complaintScene,
      source: 3, // 管理端固定 3=后台代录
    });
    ElMessage.success("工单已发起");
    createVisible.value = false;
    await loadList();
  } catch {
    // 拦截器统一提示，保持弹窗供修正重试
  } finally {
    submitting.value = false;
  }
}

/* ---------- 定责（已受理 → 已定责） ---------- */

const processVisible = ref(false);
const processFormRef = ref<FormInstance>();

const processForm = reactive<{
  responsibleParty?: ResponsibleParty;
  responsibleDriverId: string;
  faultDetail: string;
}>({ responsibleParty: undefined, responsibleDriverId: "", faultDetail: "" });

const driverIdRequiredWhenDriver = (
  _rule: unknown,
  value: string,
  callback: (error?: Error) => void
) => {
  if (processForm.responsibleParty !== "DRIVER") return callback();
  if (!value) return callback(new Error("责任方为司机时必须指定定责司机ID"));
  if (!/^\d+$/.test(value)) return callback(new Error("定责司机ID必须为数字"));
  callback();
};

const processRules: FormRules<typeof processForm> = {
  responsibleParty: [{ required: true, message: "请选择定责方向", trigger: "change" }],
  responsibleDriverId: [{ validator: driverIdRequiredWhenDriver, trigger: "blur" }],
  faultDetail: [{ required: true, message: "请填写定责明细", trigger: "blur" }],
};

function openProcess(row: ComplaintRecord): void {
  current.value = row;
  processForm.responsibleParty = undefined;
  processForm.responsibleDriverId = "";
  processForm.faultDetail = "";
  processVisible.value = true;
}

async function submitProcess(): Promise<void> {
  try {
    await processFormRef.value?.validate();
  } catch {
    return;
  }
  if (!current.value) return;
  submitting.value = true;
  try {
    await ComplaintAPI.fault(current.value.id, {
      responsibleParty: processForm.responsibleParty!,
      responsibleDriverId:
        processForm.responsibleParty === "DRIVER" && processForm.responsibleDriverId
          ? Number(processForm.responsibleDriverId)
          : undefined,
      faultDetail: processForm.faultDetail.trim(),
    });
    ElMessage.success("已定责");
    processVisible.value = false;
    await refreshAfterAction();
  } catch {
    // 拦截器提示
  } finally {
    submitting.value = false;
  }
}

/* ---------- 赔付（已定责 → 已赔付） ---------- */

const compensateVisible = ref(false);
const compensateForm = reactive<{ handleResult: string; exceptionClaimId: string }>({
  handleResult: "",
  exceptionClaimId: "",
});

function openCompensate(row: ComplaintRecord): void {
  current.value = row;
  compensateForm.handleResult = "";
  compensateForm.exceptionClaimId = "";
  compensateVisible.value = true;
}

async function submitCompensate(): Promise<void> {
  if (!current.value) return;
  submitting.value = true;
  try {
    await ComplaintAPI.compensate(current.value.id, {
      handleResult: compensateForm.handleResult || undefined,
      exceptionClaimId: compensateForm.exceptionClaimId
        ? Number(compensateForm.exceptionClaimId)
        : undefined,
    });
    ElMessage.success("已登记赔付");
    compensateVisible.value = false;
    await refreshAfterAction();
  } catch {
    /* 拦截器提示 */
  } finally {
    submitting.value = false;
  }
}

/* ---------- 驳回（已提交/已受理 → 已驳回） ---------- */

const rejectVisible = ref(false);
const rejectFormRef = ref<FormInstance>();
const rejectForm = reactive<{ rejectReason: string }>({ rejectReason: "" });
const rejectRules: FormRules<typeof rejectForm> = {
  rejectReason: [{ required: true, message: "请填写驳回原因", trigger: "blur" }],
};

function openReject(row: ComplaintRecord): void {
  current.value = row;
  rejectForm.rejectReason = "";
  rejectVisible.value = true;
}

async function submitReject(): Promise<void> {
  try {
    await rejectFormRef.value?.validate();
  } catch {
    return;
  }
  if (!current.value) return;
  submitting.value = true;
  try {
    await ComplaintAPI.reject(current.value.id, { rejectReason: rejectForm.rejectReason.trim() });
    ElMessage.success("已驳回");
    rejectVisible.value = false;
    await refreshAfterAction();
  } catch {
    /* 拦截器提示 */
  } finally {
    submitting.value = false;
  }
}

/* ---------- 受理 / 关闭 / 取消 / 转理赔 ---------- */

const confirmAction = async (title: string, message: string): Promise<boolean> => {
  try {
    await ElMessageBox.confirm(message, title, {
      type: "warning",
      confirmButtonText: title,
      cancelButtonText: "取消",
    });
    return true;
  } catch {
    return false;
  }
};

async function onAccept(row: ComplaintRecord): Promise<void> {
  submitting.value = true;
  try {
    await ComplaintAPI.accept(row.id);
    ElMessage.success("已受理");
    await refreshAfterAction();
  } catch {
    /* 拦截器提示 */
  } finally {
    submitting.value = false;
  }
}

async function onClose(row: ComplaintRecord): Promise<void> {
  if (!(await confirmAction("确认关闭", `确认关闭工单 ${row.orderNo}？关闭后进入终态不可再改。`))) {
    return;
  }
  submitting.value = true;
  try {
    await ComplaintAPI.close(row.id);
    ElMessage.success("已关闭");
    await refreshAfterAction();
  } catch {
    /* 拦截器提示 */
  } finally {
    submitting.value = false;
  }
}

async function onCancel(row: ComplaintRecord): Promise<void> {
  if (!(await confirmAction("确认取消", `确认取消工单 ${row.orderNo}？取消后不可再受理或处理。`))) {
    return;
  }
  submitting.value = true;
  try {
    await ComplaintAPI.cancel(row.id);
    ElMessage.success("已取消");
    await refreshAfterAction();
  } catch {
    /* 拦截器提示 */
  } finally {
    submitting.value = false;
  }
}

async function onToClaim(row: ComplaintRecord): Promise<void> {
  if (
    !(await confirmAction(
      "转理赔",
      `将破损工单 ${row.orderNo} 转 EXC-01 理赔登记？此动作会新建理赔单并回填关联。`
    ))
  ) {
    return;
  }
  submitting.value = true;
  try {
    await ComplaintAPI.toClaim(row.id);
    ElMessage.success("已转理赔");
    await refreshAfterAction();
  } catch {
    /* 拦截器提示 */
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
/* 状态单元格：状态标签与超期标记并排 */
.status-cell {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
}

/* 详情抽屉头部 */
.detail-header {
  display: flex;
  align-items: center;
}

.detail-section-title {
  font-size: var(--el-font-size-base);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

/* 流程留痕 */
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
