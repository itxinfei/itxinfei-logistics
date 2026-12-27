<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <!-- 筛选：管理端只按订单号 + 打印状态过滤（后端 list 契约仅这两个条件） -->
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="订单号" prop="orderNo">
              <el-input
                v-model.trim="query.orderNo"
                placeholder="请输入订单号"
                clearable
                class="field-w180"
                @keyup.enter="handleSearch"
              />
            </el-form-item>
            <el-form-item label="状态" prop="status">
              <el-select v-model="query.status" placeholder="全部状态" clearable class="field-w140">
                <el-option
                  v-for="item in WAYBILL_STATUS_OPTIONS"
                  :key="item.value"
                  :value="item.value"
                  :label="item.label"
                />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="面单内容已按 PI-01 脱敏（姓名隐≥1字、电话隐≥6位、地址隐户室号），明文不出库；「打印」会记录打印次数，PDF 按需生成，生成失败请稍后重试。"
      />

      <div class="page-table-wrapper">
        <AppTable v-loading="loading" :data="list" class="page-table" border>
          <el-table-column
            prop="orderNo"
            label="订单号"
            min-width="160"
            show-overflow-tooltip
            align="center"
          />
          <el-table-column
            prop="transportOrderNo"
            label="运输单号"
            min-width="150"
            show-overflow-tooltip
            align="center"
          >
            <template #default="scope">
              {{ scope.row.transportOrderNo || "—" }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="110" align="center">
            <template #default="scope">
              <el-tag :type="statusTagType(scope.row.status)" effect="light" size="small">
                {{ WAYBILL_STATUS_LABELS[scope.row.status] ?? "未知" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="打印次数" width="100" align="center">
            <template #default="scope">
              {{ scope.row.printCount ? `${scope.row.printCount} 次` : "尚未打印" }}
            </template>
          </el-table-column>
          <el-table-column label="最后打印时间" min-width="160" align="center">
            <template #default="scope">
              {{ scope.row.lastPrintAt || "—" }}
            </template>
          </el-table-column>
          <el-table-column label="生成时间" min-width="160" align="center">
            <template #default="scope">
              {{ scope.row.createdAt || "—" }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" align="center">
            <template #default="scope">
              <!-- 行内收敛为「1 主操作 + 更多」：详情最常用，打印类动作收进下拉不丢能力 -->
              <el-button
                v-hasPerm="'waybill:view'"
                type="primary"
                link
                size="small"
                @click="openDetail(scope.row)"
              >
                详情
              </el-button>
              <el-dropdown
                trigger="click"
                @command="(command: string) => onRowCommand(command, scope.row)"
              >
                <el-button type="primary" link size="small" @click.stop>
                  更多<el-icon class="row-more__icon"><ArrowDown /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item
                      v-if="hasPerm(['waybill:print'])"
                      command="print"
                      :disabled="!!printingId"
                    >
                      {{ printingId === String(scope.row.id) ? "打印中…" : "打印" }}
                    </el-dropdown-item>
                    <el-dropdown-item
                      v-if="hasPerm(['waybill:print'])"
                      command="regenerate"
                      :disabled="!!regeneratingId"
                    >
                      {{ regeneratingId === String(scope.row.orderId) ? "生成中…" : "重新生成" }}
                    </el-dropdown-item>
                    <el-dropdown-item v-if="hasPerm(['waybill:view'])" command="pdf" divided>
                      下载 PDF
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </template>
          </el-table-column>
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadList">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无面单" :image-size="60" />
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

    <!-- 详情抽屉：元信息 + 面单预览（iframe 隔离模板样式，避免租户模板的通用类名污染后台全局样式） -->
    <el-drawer v-model="detailVisible" size="min(720px, 94%)" append-to-body>
      <template #header>
        <div class="detail-header gap-2">
          <span>电子面单 · {{ current?.orderNo }}</span>
          <el-tag v-if="current" :type="statusTagType(current.status)" effect="light">
            {{ WAYBILL_STATUS_LABELS[current.status] ?? "未知" }}
          </el-tag>
        </div>
      </template>

      <div v-loading="detailLoading">
        <el-descriptions v-if="current" :column="2" border size="small">
          <el-descriptions-item label="订单号">{{ current.orderNo }}</el-descriptions-item>
          <el-descriptions-item label="订单ID">{{ current.orderId }}</el-descriptions-item>
          <el-descriptions-item label="运输单号">
            {{ current.transportOrderNo || "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="打印次数">
            {{ current.printCount ? `${current.printCount} 次` : "尚未打印" }}
          </el-descriptions-item>
          <el-descriptions-item label="最后打印时间">
            {{ current.lastPrintAt || "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="签收派送员">
            {{ current.courierId ?? "—" }}
          </el-descriptions-item>
          <el-descriptions-item label="使用模板">{{ current.templateId ?? "—" }}</el-descriptions-item>
          <el-descriptions-item label="生成时间">{{ current.createdAt || "—" }}</el-descriptions-item>
        </el-descriptions>

        <div class="detail-section-title">面单预览（脱敏）</div>
        <iframe
          v-if="current && current.htmlContent"
          ref="frameRef"
          class="sheet-frame"
          :srcdoc="current.htmlContent"
          title="电子面单预览"
        ></iframe>
        <el-empty v-else-if="current" description="该记录暂无可预览的面单内容" :image-size="60" />
      </div>

      <template #footer>
        <div class="drawer-footer">
          <el-button @click="detailVisible = false">关闭</el-button>
          <el-button
            v-hasPerm="'waybill:view'"
            type="success"
            plain
            :loading="pdfLoading"
            @click="onDownloadPdf(current)"
          >
            下载 PDF
          </el-button>
          <el-button
            v-hasPerm="'waybill:print'"
            type="warning"
            plain
            :loading="regenerating"
            @click="onRegenerate(current)"
          >
            重新生成
          </el-button>
          <el-button
            v-if="current"
            v-hasPerm="'waybill:print'"
            type="primary"
            :disabled="!current.htmlContent"
            :loading="!!printingId"
            @click="doPrint(current)"
          >
            打印面单
          </el-button>
        </div>
      </template>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onMounted, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { ArrowDown } from "@element-plus/icons-vue";
import WaybillAPI, {
  WAYBILL_STATUS_LABELS,
  WAYBILL_STATUS_OPTIONS,
  type WaybillRecordVO,
} from "@/api/waybill";
import { hasPerm } from "@/utils/auth";

defineOptions({ name: "Waybill" });

type TagType = "primary" | "success" | "info" | "warning" | "danger";

const statusTagType = (status?: number): TagType =>
  status === 1 ? "success" : status === 0 ? "warning" : "info";

/* ---------- 列表 ---------- */

const query = ref<{
  page: number;
  pageSize: number;
  orderNo?: string;
  status?: number;
}>({ page: 1, pageSize: 10 });

const loading = ref(false);
const loadError = ref(false);
const list = ref<WaybillRecordVO[]>([]);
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
    const res = await WaybillAPI.page({
      page: query.value.page,
      pageSize: query.value.pageSize,
      orderNo: query.value.orderNo || undefined,
      status: query.value.status,
    });
    list.value = res.records;
    total.value = res.total;
  } catch {
    loadError.value = true;
    list.value = [];
    total.value = 0;
  } finally {
    loading.value = false;
  }
}

/* ---------- 详情 ---------- */

const detailVisible = ref(false);
const detailLoading = ref(false);
const current = ref<WaybillRecordVO>();
const frameRef = ref<HTMLIFrameElement>();

async function fillDetail(row: WaybillRecordVO): Promise<void> {
  current.value = row;
  detailVisible.value = true;
  detailLoading.value = true;
  try {
    const fresh = await WaybillAPI.detail(String(row.id));
    if (fresh) current.value = { ...row, ...fresh };
  } catch {
    // 请求层已提示；保留列表行数据，抽屉仍可打开
  } finally {
    detailLoading.value = false;
  }
}

function openDetail(row: WaybillRecordVO): void {
  if (!hasPerm("waybill:view")) return;
  void fillDetail(row);
}

/**
 * 行内「更多」下拉的命令分发
 *
 * @param command 命令名
 * @param row 当前面单行
 */
function onRowCommand(command: string, row: WaybillRecordVO): void {
  switch (command) {
    case "print":
      void onPrintRow(row);
      break;
    case "regenerate":
      void onRegenerate(row);
      break;
    case "pdf":
      void onDownloadPdf(row);
      break;
    default:
      break;
  }
}

/* ---------- 打印 ---------- */

const printingId = ref("");

/** 列表行「打印」：先取脱敏 HTML 再调浏览器打印，保证打出来的是面单而不是整个后台页面 */
async function onPrintRow(row: WaybillRecordVO): Promise<void> {
  if (!hasPerm("waybill:print")) return;
  await fillDetail(row);
  await doPrint(row);
}

async function doPrint(row: WaybillRecordVO): Promise<void> {
  if (printingId.value) return;
  if (!row.htmlContent && !current.value?.htmlContent) {
    ElMessage.warning("该面单没有可打印的内容，请先重新生成");
    return;
  }
  printingId.value = String(row.id);
  try {
    await WaybillAPI.print(String(row.id));
    await nextTick();
    const frame = frameRef.value;
    if (frame?.contentWindow) {
      frame.contentWindow.focus();
      frame.contentWindow.print();
      ElMessage.success("已记录打印");
      await loadList();
    } else {
      ElMessage.warning("面单预览未就绪，请打开详情后再打印");
    }
  } catch {
    // 请求层已提示
  } finally {
    printingId.value = "";
  }
}

/* ---------- 补打（主动重生成） ---------- */

const regenerating = ref(false);
const regeneratingId = ref("");

async function onRegenerate(row: WaybillRecordVO): Promise<void> {
  if (!hasPerm("waybill:print")) return;
  try {
    await ElMessageBox.confirm(
      `按订单 ${row.orderNo} 重新生成面单：已存在则返回原记录（幂等）。确定继续？`,
      "重新生成面单",
      { type: "warning", confirmButtonText: "重新生成", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  regenerating.value = true;
  regeneratingId.value = String(row.orderId);
  try {
    const fresh = await WaybillAPI.regenerate(row.orderId);
    if (fresh) current.value = { ...row, ...fresh };
    ElMessage.success("面单已重新生成");
    await loadList();
  } catch {
    // 请求层已提示
  } finally {
    regenerating.value = false;
    regeneratingId.value = "";
  }
}

/* ---------- PDF ---------- */

const pdfLoading = ref(false);

async function onDownloadPdf(row?: WaybillRecordVO): Promise<void> {
  if (!hasPerm("waybill:view")) return;
  const target = row ?? current.value;
  if (!target) return;
  pdfLoading.value = true;
  try {
    await WaybillAPI.downloadPdf(String(target.id));
  } catch {
    // 503 / 失败已由请求层提示
  } finally {
    pdfLoading.value = false;
  }
}

onMounted(() => {
  if (!hasPerm("waybill:view")) {
    loadError.value = true;
    return;
  }
  loadList();
});
</script>

<style lang="scss" scoped>
/* 「更多」下拉的箭头，与文字留一点呼吸 */
.row-more__icon {
  margin-left: var(--space-1);
  font-size: var(--font-tip);
}
/* 详情抽屉头部 */
.detail-header {
  display: flex;
  align-items: center;
}

.detail-section-title {
  margin-top: var(--page-gap);
  font-size: var(--el-font-size-base);
  font-weight: var(--font-weight-semibold);
  color: var(--el-text-color-primary);
}

/* 面单预览：iframe 隔离租户模板样式；高度固定便于 A4/热敏比例查看 */
.sheet-frame {
  display: block;
  width: 100%;
  height: 520px;
  background: var(--el-fill-color-blank);
  border: var(--el-border-width) var(--el-border-style) var(--el-border-color);
  border-radius: var(--el-border-radius-small);
}

.drawer-footer {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
}
</style>
