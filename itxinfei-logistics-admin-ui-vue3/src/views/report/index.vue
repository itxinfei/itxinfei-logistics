<template>
  <div class="page-container report-page">
    <!-- ===================== 落地页：引擎头牌 + 6 个报表入口 ===================== -->
    <template v-if="view === 'entry'">
      <section class="report-hero">
        <div class="report-hero__text">
          <h2 class="report-hero__title">报表设计器</h2>
          <p class="report-hero__desc">
            由 SpringReport 引擎承载，面向平台管理员做报表设计与在线查看；下方各业务报表由系统按统一口径实时统计。
          </p>
        </div>
        <el-button type="primary" @click="enterEngine">打开设计器</el-button>
      </section>

      <div class="report-grid">
        <div
          v-for="item in entries"
          :key="item.path"
          class="report-card"
          role="button"
          tabindex="0"
          @click="goReport(item.path)"
          @keydown.enter="goReport(item.path)"
        >
          <div class="report-card__head">
            <span class="report-card__title">{{ item.title }}</span>
            <span class="report-card__badge" :class="`is-${item.kind}`">{{ item.kindLabel }}</span>
          </div>
          <p class="report-card__desc">{{ item.desc }}</p>
          <div class="report-card__foot">
            <span class="report-card__meta">{{ item.freshness }}</span>
            <span class="report-card__action">打开</span>
          </div>
        </div>
      </div>
    </template>

    <!-- ===================== 设计器视图：换票 + iframe 承载 ===================== -->
    <template v-else>
      <div class="report-engine-bar">
        <el-button @click="backEntry">返回报表中心</el-button>
        <span class="report-engine-bar__hint">仅平台管理员可打开；票据 300 秒有效，引擎校验通过后自行缓存</span>
        <div class="report-engine-bar__actions">
          <el-button :disabled="!frameUrl" @click="openInNewWindow">新窗口打开</el-button>
          <el-button type="primary" :loading="loading" @click="open">重新加载</el-button>
        </div>
      </div>

      <div v-loading="loading" class="report-engine-body">
        <iframe
          v-if="frameUrl && !errorMsg"
          :src="frameUrl"
          class="report-engine-frame"
          title="报表设计器"
          allow="fullscreen"
        />
        <el-result v-else-if="errorMsg" icon="warning" title="报表未打开" :sub-title="errorMsg">
          <template #extra>
            <el-button type="primary" @click="open">重试</el-button>
          </template>
        </el-result>
        <el-empty v-else description="正在打开报表设计器…" />
      </div>
    </template>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, shallowRef } from "vue";
import { useRouter } from "vue-router";
import ReportAPI from "@/api/report";
import CustomerCreditAPI from "@/api/customer-credit";
import DriverKpiAPI, { CarrierKpiAPI } from "@/api/kpi";

defineOptions({ name: "ReportCenter" });

/**
 * 报表中心落地页：上方头牌直达 SpringReport 引擎，下方 6 张卡片直达各业务报表子页。
 *
 * 引擎只在用户点开时才换票：票据 300 秒有效，且引擎验过后会自行缓存一小时，
 * 定时刷新会把管理员正在编辑的报表冲掉。非平台管理员换票会被后端拒绝，卡片区不受影响。
 */
const router = useRouter();
const view = ref<"entry" | "engine">("entry");

const loading = ref(false);
const errorMsg = ref("");
const frameUrl = shallowRef("");

interface ReportEntry {
  title: string;
  desc: string;
  path: string;
  /** realtime=实时查库；snapshot=手动重算快照 */
  kind: "realtime" | "snapshot";
  kindLabel: string;
  /** 新鲜度说明文案，初始为占位，onMounted 后按接口结果更新 */
  freshness: string;
}

const entries = reactive<ReportEntry[]>([
  {
    title: "油耗报表",
    desc: "按车辆统计区间里程、加油量与油费，折算百公里油耗",
    path: "/report-fuel",
    kind: "realtime",
    kindLabel: "实时",
    freshness: "数据实时查询",
  },
  {
    title: "应收账龄",
    desc: "按账期结束日分桶的应收账款账龄，含已核销/未核销与超期金额",
    path: "/report-receivable",
    kind: "realtime",
    kindLabel: "实时",
    freshness: "数据实时查询",
  },
  {
    title: "车辆利用率",
    desc: "按车辆统计趟次与空载占比，衡量运力利用效率",
    path: "/report-utilization",
    kind: "realtime",
    kindLabel: "实时",
    freshness: "数据实时查询",
  },
  {
    title: "客户价值",
    desc: "客户应收贡献分级（L1~L5），支持单客户趋势下钻",
    path: "/report-customer-value",
    kind: "snapshot",
    kindLabel: "快照",
    freshness: "归集时间读取中",
  },
  {
    title: "司机绩效",
    desc: "司机月度记分卡：作业量、准时率、责任异常与波动标记",
    path: "/report-kpi-driver",
    kind: "snapshot",
    kindLabel: "快照",
    freshness: "归集状态读取中",
  },
  {
    title: "承运商绩效",
    desc: "外协承运商月度承接趟次、准时率与定责异常",
    path: "/report-kpi-carrier",
    kind: "snapshot",
    kindLabel: "快照",
    freshness: "归集状态读取中",
  },
]);

function goReport(path: string) {
  router.push(path);
}

function enterEngine() {
  view.value = "engine";
  if (!frameUrl.value && !errorMsg.value) open();
}

function backEntry() {
  view.value = "entry";
}

async function open() {
  loading.value = true;
  errorMsg.value = "";
  try {
    const data = await ReportAPI.getSsoTicket();
    frameUrl.value = data.url;
  } catch (e) {
    frameUrl.value = "";
    errorMsg.value = (e as Error)?.message || "报表服务暂不可用，请联系管理员";
  } finally {
    loading.value = false;
  }
}

function openInNewWindow() {
  if (frameUrl.value) window.open(frameUrl.value, "_blank", "noopener");
}

/** 快照类报表的新鲜度：客户价值取列表首行 computeTime；kpi 两类无时间戳字段，用统计月份 + 是否已归集 */
async function loadFreshness() {
  const [customer, driver, carrier] = await Promise.all([
    CustomerCreditAPI.page({ page: 1, pageSize: 1 }).catch(() => null),
    DriverKpiAPI.page({ page: 1, pageSize: 1, month: currentMonth() }).catch(() => null),
    CarrierKpiAPI.page({ page: 1, pageSize: 1, month: currentMonth() }).catch(() => null),
  ]);

  const customerRow = (customer as { items?: Array<{ computeTime?: string | null }> } | null)?.items?.[0];
  const customerTime = customerRow?.computeTime;
  setFreshness("/report-customer-value", customerTime
    ? `最近归集 ${formatTime(String(customerTime))}`
    : "尚未归集，进页面后请点重算");

  setFreshness(
    "/report-kpi-driver",
    formatSnapshotSummary((driver as { summary?: { month?: string; collected?: boolean } } | null)?.summary),
  );
  setFreshness(
    "/report-kpi-carrier",
    formatSnapshotSummary((carrier as { summary?: { month?: string; collected?: boolean } } | null)?.summary),
  );
}

function formatSnapshotSummary(summary?: { month?: string; collected?: boolean }): string {
  if (!summary?.month) return "归集状态读取失败";
  return `${summary.month} ${summary.collected ? "已归集" : "未归集"}`;
}

function formatTime(value: string): string {
  return value.slice(0, 16).replace("T", " ");
}

function setFreshness(path: string, text: string) {
  const target = entries.find((item) => item.path === path);
  if (target) target.freshness = text;
}

function currentMonth(): string {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, "0")}`;
}

onMounted(loadFreshness);
</script>

<style scoped>
.report-page {
  gap: var(--space-3);
}

/* ---------- 引擎头牌 ---------- */
.report-hero {
  display: flex;
  gap: var(--space-4);
  align-items: center;
  justify-content: space-between;
  padding: var(--space-4) var(--space-5);
  background: var(--surface-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
}

.report-hero__text {
  min-width: 0;
}

.report-hero__title {
  margin: 0 0 var(--space-1);
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.report-hero__desc {
  margin: 0;
  font-size: var(--font-tip);
  line-height: 1.6;
  color: var(--text-caption);
}

/* ---------- 入口卡片 ---------- */
.report-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: var(--space-3);
  align-content: start;
}

.report-card {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4);
  cursor: pointer;
  background: var(--surface-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
  transition:
    border-color 0.2s var(--ease-out),
    transform 0.2s var(--ease-out);
}

.report-card:hover,
.report-card:focus-visible {
  outline: none;
  border-color: var(--brand);
  transform: translateY(-1px);
}

.report-card:active {
  transform: scale(var(--tap-scale));
}

.report-card__head {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
}

.report-card__title {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.report-card__badge {
  flex-shrink: 0;
  padding: 0 var(--space-2);
  font-size: var(--font-tip);
  line-height: 20px;
  border-radius: var(--radius-sm);
}

.report-card__badge.is-realtime {
  color: var(--brand);
  background: var(--brand-tint);
}

.report-card__badge.is-snapshot {
  color: var(--text-caption);
  background: var(--fill-hover);
}

.report-card__desc {
  flex: 1 1 0;
  margin: 0;
  font-size: var(--font-tip);
  line-height: 1.6;
  color: var(--text-caption);
}

.report-card__foot {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
  padding-top: var(--space-2);
  border-top: 1px dashed var(--line);
}

.report-card__meta {
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: var(--font-tip);
  color: var(--text-placeholder);
  white-space: nowrap;
}

.report-card__action {
  flex-shrink: 0;
  font-size: var(--font-tip);
  color: var(--brand);
}

/* ---------- 设计器视图 ---------- */
.report-engine-bar {
  display: flex;
  gap: var(--space-3);
  align-items: center;
}

.report-engine-bar__hint {
  flex: 1 1 0;
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.report-engine-bar__actions {
  display: flex;
  gap: var(--space-2);
}

.report-engine-body {
  position: relative;
  flex: 1 1 0;
  min-height: 0;
  overflow: hidden;
  background: var(--surface-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
}

.report-engine-frame {
  display: block;
  width: 100%;
  height: 100%;
  border: 0;
}
</style>
