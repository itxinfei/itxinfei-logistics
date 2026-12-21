<!--
  作者：心飞为你飞
  主页：https://gitee.com/itxinfei
  仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
  描述：订单导入对话框
-->
<template>
  <el-dialog
    v-model="visible"
    title="批量导入订单"
    width="880px"
    :close-on-click-modal="false"
    @closed="resetState"
  >
    <div v-loading="parsing" element-loading-text="正在解析文件…">
      <!-- 步骤一：选择文件 -->
      <div v-show="step === 'select'">
        <el-upload
          ref="uploadRef"
          class="w-full"
          drag
          :limit="1"
          :auto-upload="false"
          accept=".xlsx"
          :on-exceed="handleExceed"
          :on-change="handleFileChange"
          :file-list="fileList"
        >
          <el-icon class="el-icon--upload"><upload-filled /></el-icon>
          <div class="el-upload__text">将文件拖到此处，或 <em>点击选择</em></div>
          <template #tip>
            <div class="el-upload__tip">
              仅支持 .xlsx；一行 = 一票货 = 一张订单，外部单号重复的行不会重复建单。
              <el-link type="primary" icon="download" underline="never" @click.stop="downloadTemplate">
                下载导入模板
              </el-link>
            </div>
          </template>
        </el-upload>
        <el-alert type="info" :closable="false" show-icon>
          <template #title>
            先「解析并预检」核对结果，再「确认导入」落库；预检不产生任何订单。
          </template>
        </el-alert>
      </div>

      <!-- 步骤二：预检结果 -->
      <div v-show="step === 'preview'">
        <el-alert :type="summaryAlert.type" :title="summaryAlert.title" :closable="false" show-icon />
        <AppTable :data="displayRows" size="small" border max-height="420">
          <el-table-column prop="rowNo" label="行号" width="70" align="center" />
          <el-table-column prop="externalNo" label="外部单号" min-width="150" show-overflow-tooltip align="center" />
          <el-table-column label="结果" width="90" align="center">
            <template #default="scope">
              <el-tag v-if="scope.row.success && scope.row.duplicated" type="info" size="small">已存在</el-tag>
              <el-tag v-else-if="scope.row.success" type="success" size="small">可导入</el-tag>
              <el-tag v-else type="danger" size="small">失败</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="amount" label="试算金额(元)" width="110" align="center">
            <template #default="scope">{{ formatAmount(scope.row.amount) }}</template>
          </el-table-column>
          <el-table-column label="失败原因" min-width="260" show-overflow-tooltip align="center">
            <template #default="scope">
              <template v-if="scope.row.errors.length">
                <div v-for="(item, idx) in scope.row.errors" :key="idx">
                  {{ item.field }}：{{ item.reason }}
                </div>
              </template>
              <span v-else>-</span>
            </template>
          </el-table-column>
        </AppTable>
      </div>
    </div>

    <template #footer>
      <el-button v-if="step === 'preview'" @click="backToSelect">重新选择</el-button>
      <el-button v-if="step === 'select'" type="primary" :loading="previewing" :disabled="!selectedFile" @click="handlePreview">
        解析并预检
      </el-button>
      <el-button
        v-if="step === 'preview'"
        type="primary"
        :loading="submitting"
        :disabled="!hasImportableRows"
        @click="handleSubmit"
      >
        确认导入（可导入 {{ importableCount }} 行）
      </el-button>
      <el-button @click="closeDialog">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script lang="ts" setup>
import { computed, ref } from "vue";
import { ElMessage, type UploadFile, type UploadUserFile } from "element-plus";
import { UploadFilled } from "@element-plus/icons-vue";
import ExcelJS from "exceljs";
import OrderAPI, { type OrderImportResult, type OrderImportRow } from "@/api/order";
import { downloadFile } from "@/utils/download";
import { formatAmount } from "@/utils/format";

const emit = defineEmits(["import-success"]);
const visible = defineModel("modelValue", { type: Boolean, required: true, default: false });

/** 模板列（顺序固定，解析与模板下载共用同一份定义） */
const IMPORT_COLUMNS: { title: string; key: string }[] = [
  { title: "外部单号*", key: "externalNo" },
  { title: "货主会员ID*", key: "memberId" },
  { title: "订单类型(1同城/2城际)", key: "orderType" },
  { title: "取件类型(1网点自寄/2上门取件)*", key: "pickupType" },
  { title: "付款方式(1预结/2到付)*", key: "paymentMethod" },
  { title: "投递方式(1送上门/2自提点自取)", key: "deliveryMode" },
  { title: "自提点组织ID(投递方式=2时必填)", key: "pickupOrgId" },
  { title: "寄件地址簿ID", key: "senderAddressId" },
  { title: "寄件人*", key: "senderName" },
  { title: "寄件电话*", key: "senderPhone" },
  { title: "寄省(可空,不参与计费)", key: "_senderProvince" },
  { title: "寄市(可空,不参与计费)", key: "_senderCity" },
  { title: "寄区县(可空,不参与计费)", key: "_senderCounty" },
  { title: "寄件详细地址*", key: "senderAddress" },
  { title: "收件地址簿ID", key: "receiverAddressId" },
  { title: "收件人*", key: "receiverName" },
  { title: "收件电话*", key: "receiverPhone" },
  { title: "收省(可空,不参与计费)", key: "_receiverProvince" },
  { title: "收市(可空,不参与计费)", key: "_receiverCity" },
  { title: "收区县(可空,不参与计费)", key: "_receiverCounty" },
  { title: "收件详细地址*", key: "receiverAddress" },
  { title: "货物名称", key: "cargoName" },
  { title: "单位", key: "unit" },
  { title: "数量", key: "quantity" },
  { title: "单件重量kg", key: "weight" },
  { title: "单件体积", key: "volume" },
  { title: "总重量(空则按重量×数量)", key: "totalWeight" },
  { title: "备注", key: "remark" }
];

const step = ref<"select" | "preview">("select");
const parsing = ref(false);
const previewing = ref(false);
const submitting = ref(false);
const uploadRef = ref();
const fileList = ref<UploadUserFile[]>([]);
const selectedFile = ref<File | null>(null);
const rows = ref<OrderImportRow[]>([]);
const results = ref<OrderImportResult[]>([]);
const filename = ref("");

const failCount = computed(() => results.value.filter((r) => !r.success).length);
const duplicateCount = computed(() => results.value.filter((r) => r.success && r.duplicated).length);
const importableCount = computed(() => results.value.filter((r) => r.success && !r.duplicated).length);
const hasImportableRows = computed(() => importableCount.value > 0);

const summaryAlert = computed(() => {
  if (failCount.value === 0) {
    return {
      type: "success" as const,
      title: `预检通过 ${results.value.length} 行（其中重复 ${duplicateCount.value} 行不会重复建单）`
    };
  }
  return {
    type: "warning" as const,
    title: `共 ${results.value.length} 行：可导入 ${importableCount.value} 行，重复 ${duplicateCount.value} 行，失败 ${failCount.value} 行`
  };
});

/** 表格展示：行数据 + 预检结果按行号对齐 */
const displayRows = computed(() =>
  rows.value.map((row) => {
    const hit = results.value.find((r) => r.rowNo === row.rowNo);
    return {
      rowNo: row.rowNo,
      externalNo: row.order.externalNo,
      success: hit?.success ?? false,
      duplicated: hit?.duplicated ?? false,
      amount: hit?.amount,
      errors: hit?.errors ?? []
    };
  })
);

function handleExceed(): void {
  ElMessage.warning("只能选择一个文件");
}

function handleFileChange(file: UploadFile): void {
  selectedFile.value = (file.raw as File) ?? null;
  filename.value = file.name ?? "订单导入";
}

/** 读取 Excel（第一个工作表），表头占第 1 行，数据行号从 1 起 */
async function parseWorkbook(file: File): Promise<OrderImportRow[]> {
  const workbook = new ExcelJS.Workbook();
  await workbook.xlsx.load(await file.arrayBuffer());
  const sheet = workbook.worksheets[0];
  if (!sheet) {
    throw new Error("文件里没有工作表");
  }
  const parsed: OrderImportRow[] = [];
  sheet.eachRow((row, rowNumber) => {
    if (rowNumber === 1) {
      return;
    }
    const values = row.values as unknown[];
    const get = (index: number) => cellText(values[index]);
    const num = (index: number) => {
      const text = get(index);
      if (!text) {
        return undefined;
      }
      const value = Number(text);
      return Number.isFinite(value) ? value : undefined;
    };
    const orderCargoDto = {
      name: get(22) || undefined,
      unit: get(23) || undefined,
      quantity: num(24),
      weight: num(25),
      volume: num(26),
      totalWeight: num(27)
    };
    parsed.push({
      rowNo: rowNumber - 1,
      order: {
        externalNo: get(1),
        memberId: get(2),
        orderType: num(3),
        pickupType: num(4),
        paymentMethod: num(5),
        deliveryMode: num(6),
        pickupOrgId: get(7) || undefined,
        senderAddressId: get(8) || undefined,
        senderName: get(9) || undefined,
        senderPhone: get(10) || undefined,
        senderAddress: get(14) || undefined,
        receiverAddressId: get(15) || undefined,
        receiverName: get(16) || undefined,
        receiverPhone: get(17) || undefined,
        receiverAddress: get(21) || undefined,
        orderCargoDto
      }
    });
  });
  return parsed;
}

/** 单元格取值兼容 ExcelJS 的富文本/公式形态 */
function cellText(value: unknown): string {
  if (value === null || value === undefined) {
    return "";
  }
  if (typeof value === "object") {
    const obj = value as Record<string, unknown>;
    if (Array.isArray(obj.richText)) {
      return obj.richText.map((item) => String((item as { text?: string }).text ?? "")).join("");
    }
    if (obj.text !== undefined) {
      return String(obj.text);
    }
    if (obj.result !== undefined) {
      return String(obj.result);
    }
    return "";
  }
  return String(value).trim();
}

async function handlePreview(): Promise<void> {
  if (!selectedFile.value) {
    ElMessage.warning("请先选择文件");
    return;
  }
  parsing.value = true;
  try {
    rows.value = await parseWorkbook(selectedFile.value);
    if (rows.value.length === 0) {
      ElMessage.warning("文件内没有数据行");
      return;
    }
    previewing.value = true;
    results.value = await OrderAPI.importPreview({ filename: filename.value, rows: rows.value });
    step.value = "preview";
  } catch {
    // 解析或请求失败已由请求拦截器统一提示；解析异常在此保留现场
  } finally {
    parsing.value = false;
    previewing.value = false;
  }
}

async function handleSubmit(): Promise<void> {
  submitting.value = true;
  try {
    const result = await OrderAPI.importSubmit({ filename: filename.value, rows: rows.value });
    const job = result.job;
    ElMessage.success(
      `导入完成：成功 ${job.successRows ?? 0} 行，重复 ${job.duplicateRows ?? 0} 行，失败 ${job.failRows ?? 0} 行`
    );
    emit("import-success");
    closeDialog();
  } catch {
    // 失败已由请求拦截器统一提示，保留当前结果便于查看
  } finally {
    submitting.value = false;
  }
}

function backToSelect(): void {
  step.value = "select";
  results.value = [];
}

function resetState(): void {
  step.value = "select";
  fileList.value = [];
  selectedFile.value = null;
  rows.value = [];
  results.value = [];
  filename.value = "";
}

function closeDialog(): void {
  visible.value = false;
}

/** 前端直接生成模板（与解析共用列定义，避免后端加接口） */
async function downloadTemplate(): Promise<void> {
  const workbook = new ExcelJS.Workbook();
  const sheet = workbook.addWorksheet("订单导入");
  sheet.columns = IMPORT_COLUMNS.map((column) => ({ header: column.title, width: 20 }));
  sheet.getRow(1).font = { bold: true };
  sheet.addRow({
    externalNo: "EXP20261218001",
    memberId: "1234567890",
    orderType: 2,
    pickupType: 2,
    paymentMethod: 1,
    deliveryMode: 1,
    pickupOrgId: "",
    senderAddressId: "",
    senderName: "张三",
    senderPhone: "13800000000",
    _senderProvince: "江苏省",
    _senderCity: "南京市",
    _senderCounty: "鼓楼区",
    senderAddress: "中山路 1 号",
    receiverAddressId: "",
    receiverName: "李四",
    receiverPhone: "13900000000",
    _receiverProvince: "浙江省",
    _receiverCity: "杭州市",
    _receiverCounty: "西湖区",
    receiverAddress: "文三路 2 号",
    cargoName: "样品",
    unit: "件",
    quantity: 1,
    weight: 1.5,
    volume: 0.01,
    totalWeight: 1.5,
    remark: ""
  });
  const buffer = await workbook.xlsx.writeBuffer();
  downloadFile({ data: buffer }, "订单导入模板.xlsx");
}
</script>
