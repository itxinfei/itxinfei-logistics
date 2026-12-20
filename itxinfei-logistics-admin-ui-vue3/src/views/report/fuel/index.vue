<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <!-- ===================== 油耗报表 ===================== -->
        <el-tab-pane label="油耗报表" name="report">
          <el-form class="fuel-search" :model="reportQuery" inline>
            <el-form-item label="统计区间">
              <el-date-picker
                v-model="reportRange"
                type="daterange"
                value-format="YYYY-MM-DD"
                start-placeholder="开始"
                end-placeholder="结束"
                :clearable="false"
              />
            </el-form-item>
            <el-form-item label="车辆">
              <el-select
                v-model="reportQuery.truckId"
                placeholder="全部车辆"
                clearable
                filterable
                remote
                :remote-method="searchTrucks"
                :loading="truckLoading"
              >
                <el-option v-for="t in truckOptions" :key="t.id" :value="t.id" :label="t.licensePlate" />
              </el-select>
            </el-form-item>
            <el-form-item label="车队">
              <el-select v-model="reportQuery.fleetId" placeholder="全部车队" clearable filterable>
                <el-option v-for="f in fleetOptions" :key="f.id" :value="f.id" :label="f.name" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="reportLoading" @click="loadReport">查询</el-button>
              <el-button @click="resetReport">重置</el-button>
            </el-form-item>
          </el-form>

          <!-- 汇总：无数据时显示"未采集"，不用 0 冒充 -->
          <div class="fuel-summary">
            <div class="fuel-summary__item">
              <span class="fuel-summary__label">区间里程</span>
              <span class="fuel-summary__value">
                {{ report?.collected ? formatNumber(report.total.mileage) : "未采集" }}
                <em v-if="report?.collected">km</em>
              </span>
            </div>
            <div class="fuel-summary__item">
              <span class="fuel-summary__label">加油量</span>
              <span class="fuel-summary__value">
                {{ report?.collected ? formatNumber(report.total.fuelVolume) : "未采集" }}
                <em v-if="report?.collected">L</em>
              </span>
            </div>
            <div class="fuel-summary__item">
              <span class="fuel-summary__label">油费</span>
              <span class="fuel-summary__value">
                {{ report?.collected ? formatNumber(report.total.amount) : "未采集" }}
                <em v-if="report?.collected">元</em>
              </span>
            </div>
            <div class="fuel-summary__item fuel-summary__item--key">
              <span class="fuel-summary__label">百公里油耗</span>
              <span class="fuel-summary__value">
                {{ formatFuel(report?.total?.fuelPer100km) }}
                <em v-if="report?.total?.fuelPer100km != null">L/100km</em>
              </span>
            </div>
          </div>
          <p class="fuel-note">
            口径：百公里油耗 = 区间总加油量 ÷ 区间总里程 × 100。里程来自手工登记的行驶公里数（当前无 GPS 里程采集）。
          </p>

          <div class="page-table-wrapper">
            <AppTable v-loading="reportLoading" :data="report?.rows ?? []" class="page-table" border>
              <template #empty>
                <el-empty v-if="reportError" description="加载失败">
                  <el-button type="primary" @click="loadReport">重试</el-button>
                </el-empty>
                <el-empty v-else description="该区间未登记油耗" />
              </template>
              <el-table-column label="车牌" width="130" align="center">
                <template #default="scope">{{ scope.row.truckPlate || "-" }}</template>
              </el-table-column>
              <el-table-column prop="recordCount" label="登记次数" width="100" align="center" />
              <el-table-column label="区间里程(km)" width="130" align="center">
                <template #default="scope">{{ formatNumber(scope.row.mileage) }}</template>
              </el-table-column>
              <el-table-column label="加油量(L)" width="120" align="center">
                <template #default="scope">{{ formatNumber(scope.row.fuelVolume) }}</template>
              </el-table-column>
              <el-table-column label="油费(元)" width="120" align="center">
                <template #default="scope">{{ formatNumber(scope.row.amount) }}</template>
              </el-table-column>
              <el-table-column label="百公里油耗(L/100km)" min-width="170" align="center">
                <template #default="scope">
                  <span :class="{ 'fuel-missing': scope.row.fuelPer100km == null }">
                    {{ formatFuel(scope.row.fuelPer100km) }}
                  </span>
                </template>
              </el-table-column>
            </AppTable>
          </div>
        </el-tab-pane>

        <!-- ===================== 登记明细 ===================== -->
        <el-tab-pane label="登记明细" name="detail">
          <el-form class="fuel-search" :model="detailQuery" inline>
            <el-form-item label="车牌">
              <el-select
                v-model="detailQuery.truckId"
                placeholder="全部车辆"
                clearable
                filterable
                remote
                :remote-method="searchTrucks"
                :loading="truckLoading"
              >
                <el-option v-for="t in truckOptions" :key="t.id" :value="t.id" :label="t.licensePlate" />
              </el-select>
            </el-form-item>
            <el-form-item label="统计日期">
              <el-date-picker
                v-model="detailRange"
                type="daterange"
                value-format="YYYY-MM-DD"
                start-placeholder="开始"
                end-placeholder="结束"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="handleDetailSearch">查询</el-button>
              <el-button @click="resetDetail">重置</el-button>
            </el-form-item>
          </el-form>

          <div class="page-toolbar">
            <el-button v-hasPerm="'report:fuel:edit'" type="primary" @click="openForm()">新增登记</el-button>
          </div>

          <div class="page-table-wrapper">
            <AppTable v-loading="detailLoading" :data="detailList" class="page-table" border>
              <template #empty>
                <el-empty v-if="detailError" description="加载失败">
                  <el-button type="primary" @click="loadDetail">重试</el-button>
                </el-empty>
                <el-empty v-else description="暂无登记" />
              </template>
              <el-table-column label="车牌" width="130" align="center">
                <template #default="scope">{{ scope.row.truckPlate || "-" }}</template>
              </el-table-column>
              <el-table-column prop="fuelDate" label="统计日期" width="120" align="center" />
              <el-table-column label="行驶里程(km)" width="130" align="center">
                <template #default="scope">{{ formatNumber(scope.row.mileage) }}</template>
              </el-table-column>
              <el-table-column label="加油量(L)" width="120" align="center">
                <template #default="scope">{{ formatNumber(scope.row.fuelVolume) }}</template>
              </el-table-column>
              <el-table-column label="油费(元)" width="120" align="center">
                <template #default="scope">{{ formatMoney(scope.row.amount) }}</template>
              </el-table-column>
              <el-table-column label="来源" width="110" align="center">
                <template #default="scope">
                  <el-tag effect="plain" type="info">
                    {{ FUEL_SOURCE_LABELS[scope.row.source] ?? scope.row.source }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="remark" label="备注" min-width="160" show-overflow-tooltip align="center">
                <template #default="scope">{{ scope.row.remark || "-" }}</template>
              </el-table-column>
              <el-table-column label="操作" width="140" align="center">
                <template #default="scope">
                  <el-button
                    v-hasPerm="'report:fuel:edit'"
                    type="primary"
                    link
                    @click="openForm(scope.row as TruckFuelRecord)"
                  >
                    编辑
                  </el-button>
                  <el-button
                    v-hasPerm="'report:fuel:edit'"
                    type="danger"
                    link
                    @click="handleRemove(scope.row as TruckFuelRecord)"
                  >
                    删除
                  </el-button>
                </template>
              </el-table-column>
            </AppTable>
          </div>

          <div class="page-pagination">
            <el-pagination
              v-model:current-page="detailQuery.page"
              v-model:page-size="detailQuery.pageSize"
              :page-sizes="[10, 20, 50, 100]"
              :total="detailTotal"
              background
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="handleSizeChange"
              @current-change="loadDetail"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <!-- 新增/编辑登记 -->
    <el-dialog v-model="formVisible" :title="form.id ? '编辑油耗登记' : '新增油耗登记'" width="560px" append-to-body>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="110px">
        <el-form-item label="车辆" prop="truckId">
          <el-select v-model="form.truckId" placeholder="输入车牌搜索" filterable remote :remote-method="searchTrucks" :loading="truckLoading">
            <el-option v-for="t in truckOptions" :key="t.id" :value="t.id" :label="t.licensePlate" />
          </el-select>
        </el-form-item>
        <el-form-item label="统计日期" prop="fuelDate">
          <el-date-picker v-model="form.fuelDate" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item label="行驶里程(km)" prop="mileage">
          <el-input-number v-model="form.mileage" :min="0.01" :precision="2" controls-position="right" />
        </el-form-item>
        <el-form-item label="加油量(L)" prop="fuelVolume">
          <el-input-number v-model="form.fuelVolume" :min="0" :precision="2" controls-position="right" />
        </el-form-item>
        <el-form-item label="油费(元)" prop="amount">
          <el-input-number v-model="form.amount" :min="0" :precision="2" controls-position="right" />
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import TruckFuelAPI, {
  FUEL_SOURCE_LABELS,
  FuelSource,
  type FuelReportResult,
  type TruckFuelRecord,
} from "@/api/truck-fuel";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import FleetAPI, { type FleetRecord } from "@/api/fleet";

defineOptions({ name: "ReportFuel" });

/**
 * 油耗报表 RPT-02（《79》卡 E ①）。
 *
 * 两个视角：
 * - 油耗报表：按车辆聚合区间数据，附区间总体汇总；无登记时显式显示"未采集"，不用 0 冒充。
 * - 登记明细：油耗原始登记的分页维护（新增/编辑/删除）。
 *
 * 里程来源：手工登记的行驶公里数（当前无 GPS 里程采集，属硬件域 P2-10）。
 */

const activeTab = ref<"report" | "detail">("report");

/* ---------------- 车辆 / 车队下拉 ---------------- */
const truckLoading = ref(false);
const truckOptions = ref<TruckRecord[]>([]);
const fleetOptions = ref<FleetRecord[]>([]);

async function searchTrucks(keyword: string) {
  if (!keyword) {
    truckOptions.value = [];
    return;
  }
  truckLoading.value = true;
  try {
    const res = await TruckAPI.page({ page: 1, pageSize: 20, licensePlate: keyword });
    truckOptions.value = res?.items ?? [];
  } catch {
    truckOptions.value = [];
  } finally {
    truckLoading.value = false;
  }
}

async function loadFleets() {
  try {
    const res = await FleetAPI.page({ page: 1, pageSize: 100 });
    fleetOptions.value = res?.items ?? [];
  } catch {
    fleetOptions.value = [];
  }
}

/* ---------------- 报表 ---------------- */
const reportLoading = ref(false);
const reportError = ref(false);
const report = ref<FuelReportResult | null>(null);
const reportRange = ref<[string, string]>(currentMonthRange());
const reportQuery = reactive({ truckId: undefined as string | undefined, fleetId: undefined as string | undefined });

/** 默认统计本月：月初 → 今天 */
function currentMonthRange(): [string, string] {
  const now = new Date();
  const first = new Date(now.getFullYear(), now.getMonth(), 1);
  const fmt = (d: Date) =>
    `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
  return [fmt(first), fmt(now)];
}

async function loadReport() {
  if (!reportRange.value?.[0] || !reportRange.value?.[1]) {
    ElMessage.warning("请选择统计区间");
    return;
  }
  reportLoading.value = true;
  reportError.value = false;
  try {
    report.value = await TruckFuelAPI.report({
      startDate: reportRange.value[0],
      endDate: reportRange.value[1],
      truckId: reportQuery.truckId,
      fleetId: reportQuery.fleetId,
    });
  } catch {
    reportError.value = true;
    report.value = null;
  } finally {
    reportLoading.value = false;
  }
}

function resetReport() {
  reportRange.value = currentMonthRange();
  reportQuery.truckId = undefined;
  reportQuery.fleetId = undefined;
  loadReport();
}

/* ---------------- 登记明细 ---------------- */
const detailLoading = ref(false);
const detailError = ref(false);
const detailList = ref<TruckFuelRecord[]>([]);
const detailTotal = ref(0);
const detailRange = ref<[string, string] | undefined>();
const detailQuery = reactive({
  page: 1,
  pageSize: 10,
  truckId: undefined as string | undefined,
});

async function loadDetail() {
  detailLoading.value = true;
  detailError.value = false;
  try {
    const res = await TruckFuelAPI.page({
      ...detailQuery,
      startDate: detailRange.value?.[0],
      endDate: detailRange.value?.[1],
    });
    detailList.value = res?.items ?? [];
    detailTotal.value = res?.counts ?? 0;
  } catch {
    detailError.value = true;
    detailList.value = [];
    detailTotal.value = 0;
  } finally {
    detailLoading.value = false;
  }
}

function handleDetailSearch() {
  detailQuery.page = 1;
  loadDetail();
}

function resetDetail() {
  detailQuery.truckId = undefined;
  detailRange.value = undefined;
  handleDetailSearch();
}

/** 切换每页条数后回到第一页再查询，避免停留在越界页 */
function handleSizeChange() {
  detailQuery.page = 1;
  loadDetail();
}

/* ---------------- Tab 懒加载 ---------------- */
const detailLoaded = ref(false);

function handleTabChange(name: string | number) {
  if (name === "detail" && !detailLoaded.value) {
    detailLoaded.value = true;
    loadDetail();
  }
}

/* ---------------- 新增 / 编辑 / 删除 ---------------- */
const formVisible = ref(false);
const saving = ref(false);
const formRef = ref<FormInstance>();
const form = reactive<Partial<TruckFuelRecord>>({});

const rules: FormRules = {
  truckId: [{ required: true, message: "请选择车辆", trigger: "change" }],
  fuelDate: [{ required: true, message: "请选择统计日期", trigger: "change" }],
  mileage: [{ required: true, message: "请输入行驶里程", trigger: "blur" }],
  fuelVolume: [{ required: true, message: "请输入加油量", trigger: "blur" }],
};

function openForm(row?: TruckFuelRecord) {
  Object.assign(form, { source: FuelSource.MANUAL, ...(row ?? {}) });
  if (row?.truckId) {
    truckOptions.value = [{ id: row.truckId, licensePlate: row.truckPlate ?? "" } as TruckRecord];
  }
  formVisible.value = true;
}

async function handleSave() {
  try {
    await formRef.value?.validate();
  } catch {
    return; // 校验未通过，错误已在字段下方展示
  }
  saving.value = true;
  try {
    if (form.id) {
      await TruckFuelAPI.update(form.id, { ...form });
    } else {
      await TruckFuelAPI.save({ ...form });
    }
    ElMessage.success("保存成功");
    formVisible.value = false;
    // 报表与明细都刷新：新增一条登记会改变报表聚合
    if (activeTab.value === "report") {
      loadReport();
    } else {
      loadDetail();
    }
  } catch {
    // 失败由请求拦截器统一提示；保持弹窗供修正重试
  } finally {
    saving.value = false;
  }
}

async function handleRemove(row: TruckFuelRecord) {
  try {
    await ElMessageBox.confirm(
      `确认删除「${row.truckPlate || row.truckId} · ${row.fuelDate}」这条油耗登记？`,
      "删除确认",
      { type: "warning" },
    );
  } catch {
    return; // 用户取消
  }
  try {
    await TruckFuelAPI.remove(row.id);
  } catch {
    return; // 失败提示由请求拦截器统一弹出
  }
  ElMessage.success("删除成功");
  loadDetail();
}

/* ---------------- 格式化 ---------------- */
function formatNumber(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

function formatMoney(value?: number | null): string {
  if (value == null) return "-";
  return Number(value).toFixed(2);
}

/** 百公里油耗：null 表示该车里程为 0 / 无登记，显示"未采集"而非 0 */
function formatFuel(value?: number | null): string {
  if (value == null) return "未采集";
  return Number(value).toFixed(2);
}

onMounted(() => {
  loadFleets();
  loadReport();
});
</script>

<style scoped>
.fuel-search {
  margin-bottom: var(--space-3);
}

.fuel-summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-2);
}

.fuel-summary__item {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  background: var(--fill-hover);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
}

.fuel-summary__item--key {
  background: var(--brand-tint);
  border-color: var(--brand-tint);
}

.fuel-summary__label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.fuel-summary__value {
  font-size: var(--font-title);
  font-weight: var(--font-weight-semibold);
  font-variant-numeric: tabular-nums;
  color: var(--text-title);
}

.fuel-summary__value em {
  font-size: var(--font-tip);
  font-style: normal;
  font-weight: var(--font-weight-regular);
  color: var(--text-caption);
}

.fuel-note {
  margin: 0 0 var(--space-3);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.fuel-missing {
  color: var(--text-caption);
}
</style>
