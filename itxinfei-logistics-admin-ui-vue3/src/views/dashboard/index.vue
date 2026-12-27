<template>
  <div class="dash" :class="{ 'has-tip': isDemoMode && demoTipVisible }">
    <!-- 演示站首页提示条：仅 demo 构建显示，走文档流占位不遮挡下方告警；真实环境 isDemo=false 不渲染 -->
    <div v-if="isDemoMode && demoTipVisible" class="dash-demo-tip" role="note">
      <el-icon class="dash-demo-tip__icon"><InfoFilled /></el-icon>
      <div class="dash-demo-tip__content">
        <span class="dash-demo-tip__title">在线演示环境</span>
        <span class="dash-demo-tip__text">
          订单等模块可直接新建、修改、取消，数据保存在本机浏览器，刷新不会丢；点右下角「重置演示数据」可回到样例。登录账号
          <b>admin / 123456</b>，验证码按图片里的字符填写。
        </span>
      </div>
      <button type="button" class="dash-demo-tip__close" aria-label="关闭演示提示" @click="demoTipVisible = false">
        <el-icon><Close /></el-icon>
      </button>
    </div>

    <!-- 4 个核心 KPI（数字均来自后端聚合接口，无环比数据源故不展示假箭头） -->
    <StatCards
      v-if="panels.kpi"
      :cards="statCards"
      :loading="overviewLoading"
      :error="overviewError"
      @retry="loadOverview"
    />

    <!-- 图表区 -->
    <section
      v-if="panels.trend || panels.taskPie"
      class="dash-chart"
      :class="{ 'is-single': panels.trend !== panels.taskPie }"
    >
      <ChartTrend
        v-if="panels.trend"
        :options="trendChartOptions"
        :loading="trendLoading"
        :error="trendError"
        :empty="trendEmpty"
        :date-range="trendDateRange"
        @retry="loadTrend"
        @view-all="goOrders"
        @update:date-range="trendDateRange = $event"
        @click-date="onTrendClick"
      />

      <ChartTaskPie
        v-if="panels.taskPie"
        :options="taskPieOptions"
        :total="taskTotal"
        :loading="overviewLoading"
        :error="overviewError"
        :empty="taskPieEmpty"
        :head-tag="`今日新增 ${overviewError ? '--' : formatNumber(overview.todayTaskCount)}`"
        @retry="loadOverview"
        @click="goTrucks"
      />
    </section>

    <!-- 次图区：三桶占比 + 线路运量 Top5（等宽均衡） -->
    <section
      v-if="panels.status || panels.lineRank"
      class="dash-chart dash-chart--half"
      :class="{ 'is-single': panels.status !== panels.lineRank }"
    >
      <ChartOverview
        v-if="panels.status"
        :bars="statusBars"
        :loading="overviewLoading"
        :error="overviewError"
        :head-tag="`待处理 ${overviewError ? '--' : formatNumber(overview.pendingCount)}`"
        @retry="loadOverview"
        @click="goOrders"
      />

      <ChartRank
        v-if="panels.lineRank"
        :options="lineRankOptions"
        :loading="lineVolumeLoading"
        :error="lineVolumeError"
        :empty="lineVolumeEmpty"
        @retry="loadLineVolumes"
        @click="goLines"
      />
    </section>

    <!-- 底部：待办 + 告警（均为后端真实数据） -->
    <BottomLists
      v-if="panels.todo || panels.alarm"
      :show-todo="panels.todo"
      :show-alarm="panels.alarm"
      :todo-list="todoList"
      :todo-loading="todoLoading"
      :todo-error="todoError"
      :alert-list="alertList"
      :alarm-loading="alarmLoading"
      :alarm-error="alarmError"
      :alert-count-text="alarmError ? '--' : `${formatNumber(alertCount)} 条未处理`"
      @go-orders="goOrders"
      @go-alarms="goAlarms"
      @retry-todo="loadTodo"
      @retry-alarm="loadAlarms"
    />
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "Dashboard", inheritAttrs: false });

import { ref, reactive, computed, watch, onMounted } from "vue";
import { useRouter } from "vue-router";
import type { EChartsOption } from "echarts";
import { Document, Van, Warning, CircleCheck, InfoFilled, Close } from "@element-plus/icons-vue";
import DashboardAPI, {
  type DashboardOverview,
  type NameValue,
  type OrderTrendPoint,
  type PendingOrder,
} from "@/api/dashboard";
import AlarmAPI, { AlarmHandleStatus, type AlarmRecord } from "@/api/alarm";
import { formatNumber } from "@/utils/format";
import { ElMessage } from "element-plus";
import StatCards, { type StatCardItem } from "./components/stat-cards.vue";
import ChartTrend from "./components/chart-trend.vue";
import ChartTaskPie from "./components/chart-task-pie.vue";
import ChartOverview, { type OverviewBar } from "./components/chart-overview.vue";
import ChartRank from "./components/chart-rank.vue";
import BottomLists from "./components/bottom-lists.vue";
import { storeToRefs } from "pinia";
import { useSiteStore } from "@/stores";
import { isDemo } from "@/demo";

const router = useRouter();

// 演示模式首页顶部提示条：仅本次挂载内可手动关闭，刷新后再现，方便新访客看到演示账号
const isDemoMode = isDemo;
const demoTipVisible = ref(true);

// 首页面板开关（后台「参数配置」的 dashboard.panel.* 维护，缺省全开）
const siteStore = useSiteStore();
const { panels } = storeToRefs(siteStore);

// ---- 总览 KPI + 订单三桶（itxinfei-logistics-oms 订单统计 + itxinfei-logistics-work 任务/车辆聚合） ----
const overviewLoading = ref(false);
/** 总览接口失败：数字统一显 "--"，绝不静默显 0 误导判断 */
const overviewError = ref(false);
const overview = reactive<DashboardOverview>({
  todayOrderCount: 0,
  onTruckCount: 0,
  pendingCount: 0,
  inTransitCount: 0,
  completedCount: 0,
  todayCompletedCount: 0,
  todayTaskCount: 0,
  taskStatusCounts: [],
});

// 4 张 KPI 卡（第 4 张由原"准时率（无数据源）"替换为真实"今日签收"）；接口失败显 "--"
// 每张卡可点击直达对应业务页（action 为路由跳转）；spark 为近 7 日迷你趋势（无数据源卡不显示）
const statCards = computed<StatCardItem[]>(() => [
  {
    label: "今日新增订单",
    value: overviewError.value ? "--" : formatNumber(overview.todayOrderCount),
    icon: Document,
    tone: "order",
    badge: "今日",
    badgeClass: "",
    action: goOrders,
    spark: trendPoints.value.map((p) => Number(p.orderCount) || 0),
  },
  {
    label: "在途车辆",
    value: overviewError.value ? "--" : formatNumber(overview.onTruckCount),
    icon: Van,
    tone: "truck",
    badge: "实时",
    badgeClass: "dash-stat-card__badge--on",
    action: goTrucks,
    spark: null,
  },
  {
    label: "异常告警",
    value: alarmError.value ? "--" : formatNumber(alertCount.value),
    icon: Warning,
    tone: "alert",
    badge: "未处理",
    badgeClass: "dash-stat-card__badge--danger",
    action: goAlarms,
    spark: null,
  },
  {
    label: "今日签收",
    value: overviewError.value ? "--" : formatNumber(overview.todayCompletedCount),
    icon: CircleCheck,
    tone: "rate",
    badge: "今日",
    badgeClass: "dash-stat-card__badge--on",
    action: goOrders,
    spark: trendPoints.value.map((p) => Number(p.completedCount) || 0),
  },
]);

// 未处理告警：与"最新告警"列表共用一次 netty 请求，total 即未处理总数
const alertCount = ref(0);
const alarmLoading = ref(false);
const alarmError = ref(false);
const alertList = ref<AlarmRecord[]>([]);

// 待处理订单
const todoLoading = ref(false);
const todoError = ref(false);
const todoList = ref<PendingOrder[]>([]);

// 三桶进度条（占比按三桶总量，拒收/取消不计入；各桶固定色 + 渐变）
const statusBars = computed<OverviewBar[]>(() => {
  const p = overview.pendingCount;
  const t = overview.inTransitCount;
  const c = overview.completedCount;
  const total = p + t + c;
  const pct = (v: number) => (total > 0 ? Math.round((v / total) * 100) : 0);
  return [
    {
      label: "待处理",
      valueText: `${formatNumber(p)} 单 · ${pct(p)}%`,
      percent: pct(p),
      color: getCssVar("--el-color-warning", "#ff7d00"),
    },
    {
      label: "运输中",
      valueText: `${formatNumber(t)} 单 · ${pct(t)}%`,
      percent: pct(t),
      color: getCssVar("--el-color-primary", "#CC0029"),
    },
    {
      label: "已签收",
      valueText: `${formatNumber(c)} 单 · ${pct(c)}%`,
      percent: pct(c),
      color: getCssVar("--el-color-success", "#00b42a"),
    },
  ];
});

// 近7日线路运量 Top5（数据来自大屏聚合 lineVolumes，取前 5）
const lineVolumeLoading = ref(false);
const lineVolumeError = ref(false);
const lineVolumeEmpty = ref(false);
const lineVolumes = ref<{ name: string; taskCount: number }[]>([]);
const lineRankOptions = computed<EChartsOption>(() => {
  const textSecondary = getCssVar("--el-text-color-secondary", "#909399");
  const textRegular = getCssVar("--el-text-color-regular", "#4e5969");
  const primary = getCssVar("--el-color-primary", "#CC0029");
  const primaryLight = getCssVar("--el-color-primary-light-5", "#ff8fa3");
  const fillLight = getCssVar("--el-fill-color-light", "#f2f3f5");
  // 只给第 1 名实心主色，其余用同色系浅档：五条全实心会让整张卡变成一片红，
  // 名次本来靠序号和条长就能读出来
  const rows = lineVolumes.value.map((item, idx) => ({
    value: Number(item.taskCount) || 0,
    itemStyle: { color: idx === 0 ? primary : primaryLight },
  }));
  return {
    tooltip: {
      trigger: "axis",
      axisPointer: { type: "shadow" },
      formatter: (params) => {
        const list = params as { name: string; value: number }[];
        const p = list[0];
        const rank = (lineVolumes.value.findIndex((i) => i.name === p.name) ?? 0) + 1;
        return `第 ${rank} 名 ${p.name}<br/>运输任务 ${p.value} 个`;
      },
    },
    // 与趋势图/参考卡(订单状态概览)统一：grid 左右均取 0，containLabel 负责把"线路名+序号"标签
    // 与条形末尾数值标签算进留白，绘图区左右贴满 16px 内容区，消除原 left:7%/right:24 的非对称空白。
    // 数值标签改 position:insideRight（见 series.label）避免 right:0 时被画布右缘裁切。
    grid: { left: 0, right: 22, bottom: "2%", top: "4%", containLabel: true },
    xAxis: { type: "value", show: false },
    yAxis: {
      type: "category",
      inverse: true,
      data: lineVolumes.value.map((item) => item.name),
      axisLabel: {
        fontSize: 12,
        color: textRegular,
        // 序号徽章：第 1 名主题色实心，其余浅灰
        formatter: (name: string, idx: number) =>
          idx === 0 ? `{rankTop|${idx + 1}} {name|${name}}` : `{rank|${idx + 1}} {name|${name}}`,
        rich: {
          rankTop: {
            display: "inline-block",
            width: 16,
            height: 16,
            lineHeight: 16,
            textAlign: "center",
            borderRadius: 3,
            color: "#fff",
            fontSize: 12,
            backgroundColor: primary,
          },
          rank: {
            display: "inline-block",
            width: 16,
            height: 16,
            lineHeight: 16,
            textAlign: "center",
            borderRadius: 3,
            color: textSecondary,
            fontSize: 12,
            backgroundColor: fillLight,
          },
          name: { color: textRegular, fontSize: 12 },
        },
      },
      axisLine: { show: false },
      axisTick: { show: false },
    },
    series: [
      {
        type: "bar",
        barWidth: 10,
        data: rows,
        // 条宽只有 10px，白色 insideRight 数值会溢到条外的浅色底上、几乎看不见；
        // 改成条外右侧深色标签，grid 右侧留 22px 承接
        label: { show: true, position: "right", distance: 6, fontSize: 12, color: textRegular, formatter: "{c}" },
        itemStyle: { borderRadius: [0, 4, 4, 0] },
      },
    ],
  };
});

// 任务环形图空数据判定：无分类或各分类计数全为 0 时不渲染空 canvas
const taskPieEmpty = computed(() => {
  const counts = overview.taskStatusCounts ?? [];
  return counts.length === 0 || counts.every((item) => !item.value);
});

// 环心 HTML 覆盖层展示的任务总数（与环图各分类求和同源）
const taskTotal = computed(() =>
  (overview.taskStatusCounts ?? []).reduce((sum, item) => sum + (item.value ?? 0), 0),
);

// 运输任务五态环形图（中文名后端给出，前端按状态语义配色：待执行橙 / 执行中红 / 已完成绿 / 已取消中性 / 异常深红）
// 颜色跟状态含义走，不再按数组顺序硬塞，避免"已完成是橙色、异常是灰色"这种反直觉配色
const taskPieOptions = computed<EChartsOption>(() => {
  const textSecondary = getCssVar("--el-text-color-secondary", "#909399");
  const taskStatusColors = [
    getCssVar("--el-color-warning", "#ff7d00"),
    getCssVar("--el-color-primary", "#CC0029"),
    getCssVar("--el-color-success", "#00b42a"),
    "#A8B0BD",
    getCssVar("--el-color-danger", "#f53f3f"),
  ];
  const items = (overview.taskStatusCounts ?? []).map((item: NameValue) => ({
    name: item.name,
    value: item.value ?? 0,
  }));
  const total = items.reduce((sum, item) => sum + item.value, 0);
  const pctOf = (v: number) => (total > 0 ? Math.round((v / total) * 100) : 0);
  return {
    tooltip: {
      trigger: "item",
      formatter: (p) => {
        const d = p as { name: string; value: number; percent: number };
        return `${d.name}：${d.value} 个（${d.percent}%）`;
      },
    },
    legend: {
      bottom: 0,
      left: "center",
      // 5 个分类的单行图例在 560~620px 卡片里会挤成一串小字，限定宽度让 ECharts 折成两行
      width: "92%",
      icon: "circle",
      itemWidth: 7,
      itemHeight: 7,
      itemGap: 10,
      // canvas 不认 CSS var()，需取计算值；图例带数量 + 占比
      textStyle: { fontSize: 11, color: textSecondary },
      formatter: (name: string) => {
        const item = items.find((i) => i.name === name);
        if (!item) return name;
        return `${name}${item.value}·${pctOf(item.value)}%`;
      },
    },
    color: taskStatusColors,
    // 中心总数改由 chart-task-pie.vue 的 HTML 覆盖层渲染（两行），这里不再放 graphic 文字，
    // 避免桌面矮画布（实测约 489×133）下多行文字与圆环交叠
    series: [
      {
        type: "pie",
        radius: ["50%", "66%"],
        center: ["50%", "38%"],
        avoidLabelOverlap: true,
        emphasis: { scaleSize: 4, itemStyle: { shadowBlur: 12, shadowColor: "rgba(0,0,0,0.15)" } },
        itemStyle: { borderRadius: 6, borderColor: "#fff", borderWidth: 2 },
        label: { show: false },
        data: items,
      },
    ],
  };
});

// ---- 订单量趋势 ----
const trendDateRange = ref(7);
const trendLoading = ref(false);
const trendError = ref(false);
const trendEmpty = ref(false);
// 近 7 日原始数据点：KPI 迷你趋势线复用（仅 7 天口径）
const trendPoints = ref<OrderTrendPoint[]>([]);
const trendChartOptions = ref<EChartsOption>({});
/** 趋势请求序号：7/30 天快速切换时丢弃过期响应，防止旧数据覆盖新数据 */
let trendRequestSeq = 0;

/** 后端 yyyy-MM-dd → M/d */
function dayLabel(date: string) {
  const parts = date.split("-");
  return parts.length === 3 ? `${Number(parts[1])}/${Number(parts[2])}` : date;
}

function renderTrend(points: OrderTrendPoint[]) {
  const primary = getCssVar("--el-color-primary", "#CC0029");
  const success = getCssVar("--el-color-success", "#00b42a");
  const textSecondary = getCssVar("--el-text-color-secondary", "#909399");
  const textRegular = getCssVar("--el-text-color-regular", "#4e5969");
  const borderLighter = getCssVar("--el-border-color-lighter", "#ebeef5");

  // 30 天口径点数密集：斜排 + 隔点显示，防止标签重叠
  const dense = points.length > 15;
  // 整条系列全 0（如新环境近 7 天无单）时每点标 "0" 是纯噪音，隐藏数值标签
  const orderAllZero = points.every((p) => !Number(p.orderCount));
  const doneAllZero = points.every((p) => !Number(p.completedCount));
  trendChartOptions.value = {
    tooltip: {
      trigger: "axis",
      axisPointer: { type: "line", lineStyle: { color: getCssVar("--el-border-color", "#dcdfe6") } },
      valueFormatter: (value) => `${value} 单`,
    },
    legend: { data: ["下单量", "签收量"], right: 4, top: 0, itemGap: 12, itemWidth: 14, itemHeight: 8, icon: "roundRect", textStyle: { fontSize: 12, color: textRegular } },
    // boundaryGap:false 折线贴 Y 轴与右缘（category 轴默认 true 会首尾各空半格，线"浮"在中间）
    // left/right 一律取 0：containLabel=true 时 ECharts 已把「y 轴刻度宽」「末尾日期标签的半宽
    // (≈18px)」算进留白，再叠加百分比只会让两侧多出无意义空白（原 4%/3% 在 1000px 卡上左右各多 30~40px）。
    // 该半宽也正好覆盖峰值 pin(30px 直径/半径 15px)：末点即峰值时不会被画布右缘裁切，无需再留缓冲。
    // 右侧留 14px：末点恰在画布边缘时圆点会被 clip 切掉，数值标签（如 "22"）也会被右缘裁掉一半
    // 左侧留 18px：首点数值标签居中绘制，标签宽度的一半加上去，才不会压到 y 轴刻度文字
    grid: { left: 18, right: 14, bottom: "14%", top: "24%", containLabel: true },
    xAxis: {
      type: "category",
      boundaryGap: false,
      data: points.map((p) => dayLabel(p.date)),
      axisLabel: {
        fontSize: 12,
        color: textSecondary,
        // 近 7 天在手机窄屏也会挤：auto 让 ECharts 按绘图宽度自动抽稀，hideOverlap 兜底隐藏重叠标签
        interval: dense ? 1 : "auto",
        hideOverlap: true,
        rotate: dense ? 35 : 0,
        // alignMinLabel/alignMaxLabel：让首尾日期标签分别"左/右对齐"到各自刻度，
        // 不再以刻度为中心向两侧各探出半字宽。否则真实字体下末尾标签半宽(~18px)被
        // containLabel 算进留白，导致折线末端与画布右缘间凭空多出一段（原≈34px）。
        // 改为右对齐后，末点 10/19 紧贴画布右缘，右侧空白仅剩卡片内边距 16px。
        alignMinLabel: "left",
        alignMaxLabel: "right",
      },
      axisLine: { lineStyle: { color: borderLighter } },
      axisTick: { show: false },
    },
    yAxis: {
      type: "value",
      minInterval: 1,
      // 数据偏小/全 0 时线压在轴上、上下标签互叠，拉高基线改善可读性；
      // 乘 1.15 给峰值上方的数值标签留位置，否则标签会顶到图例那一行
      max: (value: { max: number }) => Math.max(Math.ceil(value.max * 1.15), 4),
      axisLabel: { fontSize: 12, color: textSecondary },
      splitLine: { lineStyle: { type: "dashed", color: borderLighter } },
    },
    series: [
      {
        name: "下单量",
        type: "line",
        smooth: true,
        // 首点数值标签改到点的右侧：它居中时会压在 y 轴刻度文字上（"20" 贴 "25"）
        data: points.map((p, i) => {
          const value = Number(p.orderCount) || 0;
          return i === 0 ? { value, label: { position: "right", distance: 4 } } : value;
        }),
        symbol: "circle",
        symbolSize: 6,
        showSymbol: true,
        // 7 天点数少：直接标注数值；颜色跟系列色 + 半粗体，归属一眼可辨
        label: dense || orderAllZero
          ? { show: false }
          : { show: true, position: "top", distance: 6, fontSize: 12, fontWeight: 600, color: primary, formatter: "{c}" },
        // 卡片窄（1366 下约 560px）时末点数值会撞图例，交给 ECharts 按碰撞隐藏
        labelLayout: { hideOverlap: true },
        lineStyle: { color: primary, width: 2.4 },
        itemStyle: { color: primary, borderColor: "#fff", borderWidth: 1.5 },
      },
      {
        name: "签收量",
        type: "line",
        smooth: true,
        // 首点紧贴 Y 轴：其 bottom 数值标签会压到轴刻度「10」（与下单量首点右置同理），
        // 给首点标签加水平偏移离开轴标签区，其余点保持居中底部；其余样式从系列 label 合并
        data: points.map((p, i) => {
          const value = Number(p.completedCount) || 0;
          return i === 0 ? { value, label: { offset: [18, 0] } } : value;
        }),
        symbol: "circle",
        symbolSize: 6,
        showSymbol: true,
        label: dense || doneAllZero ? { show: false } : { show: true, position: "bottom", distance: 6, fontSize: 12, color: textSecondary, formatter: "{c}" },
        labelLayout: { hideOverlap: true },
        lineStyle: { color: success, width: 1.5, opacity: 0.85 },
        itemStyle: { color: success, borderColor: "#fff", borderWidth: 1.5 },
      },
    ],
  };
}

function getCssVar(name: string, fallback: string) {
  if (typeof window === "undefined") return fallback;
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback;
}

async function loadOverview() {
  overviewLoading.value = true;
  overviewError.value = false;
  try {
    const data = await DashboardAPI.getOverview();
    if (data) {
      overview.todayOrderCount = Number(data.todayOrderCount) || 0;
      overview.onTruckCount = Number(data.onTruckCount) || 0;
      overview.pendingCount = Number(data.pendingCount) || 0;
      overview.inTransitCount = Number(data.inTransitCount) || 0;
      overview.completedCount = Number(data.completedCount) || 0;
      overview.todayCompletedCount = Number(data.todayCompletedCount) || 0;
      overview.todayTaskCount = Number(data.todayTaskCount) || 0;
      overview.taskStatusCounts = Array.isArray(data.taskStatusCounts) ? data.taskStatusCounts : [];
    }
  } catch {
    // 错误提示由请求拦截器统一弹出；区块切换为错误态 + 重试，数字显 "--" 而非 0
    overviewError.value = true;
  } finally {
    overviewLoading.value = false;
  }
}

async function loadTrend() {
  // 自增序号：响应返回时若已不是最新请求（快速切换 7/30 天），直接丢弃
  const seq = ++trendRequestSeq;
  trendLoading.value = true;
  trendError.value = false;
  try {
    const points = await DashboardAPI.getTrend(trendDateRange.value);
    if (seq !== trendRequestSeq) return;
    const list = Array.isArray(points) ? points : [];
    trendEmpty.value = list.length === 0;
    // 无论 7/30 天都保留近 7 天窗口给 KPI sparkline
    trendPoints.value = list.slice(-7);
    renderTrend(list);
  } catch {
    if (seq !== trendRequestSeq) return;
    trendError.value = true;
  } finally {
    if (seq === trendRequestSeq) trendLoading.value = false;
  }
}

async function loadTodo() {
  todoLoading.value = true;
  todoError.value = false;
  try {
    const list = await DashboardAPI.getTodo(5);
    todoList.value = Array.isArray(list) ? list : [];
  } catch {
    // 错误提示由请求拦截器统一弹出；区块切换为错误态 + 重试
    todoError.value = true;
  } finally {
    todoLoading.value = false;
  }
}

async function loadAlarms() {
  alarmLoading.value = true;
  alarmError.value = false;
  try {
    // 一次请求同时拿到最新 5 条未处理告警与未处理总数 total
    const res = await AlarmAPI.page({
      page: 1,
      pageSize: 5,
      status: AlarmHandleStatus.PENDING,
    });
    alertList.value = res?.items ?? [];
    alertCount.value = Number(res?.total) || 0;
  } catch {
    // 错误提示由请求拦截器统一弹出；区块切换为错误态 + 重试
    alarmError.value = true;
  } finally {
    alarmLoading.value = false;
  }
}

async function loadLineVolumes() {
  lineVolumeLoading.value = true;
  lineVolumeError.value = false;
  try {
    // 复用大屏聚合接口：近 7 日各线路运量 Top10，工作台取前 5
    const data = await DashboardAPI.getBigScreenSummary();
    const list = Array.isArray(data?.lineVolumes) ? data.lineVolumes : [];
    lineVolumes.value = list.slice(0, 5);
    lineVolumeEmpty.value = list.length === 0;
  } catch {
    // 错误提示由请求拦截器统一弹出；区块切换为错误态 + 重试
    lineVolumeError.value = true;
  } finally {
    lineVolumeLoading.value = false;
  }
}

/**
 * 带权限的跳转：菜单为动态注册，未开通模块的路由不在路由表中，
 * 直接 push 会落到 404；先校验再跳，无权限给明确提示。
 */
function guardPush(path: string, query?: Record<string, string>) {
  const exists = router.getRoutes().some((r) => r.path === path);
  if (!exists) {
    ElMessage.warning("暂无该模块访问权限，请联系管理员开通");
    return;
  }
  router.push(query ? { path, query } : path);
}

function goOrders() {
  guardPush("/order");
}

/** 趋势图日期下钻：点击数据点/柱子 → 订单列表并筛选该日 */
function onTrendClick(date: string) {
  guardPush("/order", { date });
}

function goAlarms() {
  guardPush("/alarm");
}

function goTrucks() {
  guardPush("/truck");
}

function goLines() {
  guardPush("/transport-line");
}

watch(() => trendDateRange.value, () => loadTrend());

// 各区块独立加载、独立容错，单个接口失败不拖垮整页；进入页面即并发拉取
onMounted(() => {
  Promise.allSettled([loadOverview(), loadTrend(), loadTodo(), loadAlarms(), loadLineVolumes()]);
});
</script>

<style lang="scss">
@use "./components/dashboard-card";
</style>
