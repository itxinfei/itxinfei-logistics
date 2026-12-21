<template>
  <div class="page-container">
    <!-- KPI 概览：从 summary 树扁平化统计，节点自身 capacity/current_stock，父不累加子孙（与后端 §SPEC-4.1 同口径） -->
    <div class="outlet-kpi-grid">
      <el-card class="outlet-kpi-card" shadow="never">
        <div class="outlet-kpi-label">网点总数</div>
        <div class="outlet-kpi-value">{{ kpi.total }}</div>
      </el-card>
      <el-card class="outlet-kpi-card" shadow="never">
        <div class="outlet-kpi-label">爆仓网点</div>
        <div class="outlet-kpi-value" :class="{ 'is-alert': kpi.alerted > 0 }">{{ kpi.alerted }}</div>
      </el-card>
      <el-card class="outlet-kpi-card" shadow="never">
        <div class="outlet-kpi-label">在库件量合计</div>
        <div class="outlet-kpi-value">{{ kpi.stock }}</div>
      </el-card>
      <el-card class="outlet-kpi-card" shadow="never">
        <div class="outlet-kpi-label">登记容量合计</div>
        <div class="outlet-kpi-value">{{ kpi.capacity }}</div>
      </el-card>
    </div>

    <el-card class="page-content" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__left">
          <span class="outlet-toolbar-tip">共 {{ flatNodes.length }} 个机构</span>
        </div>
        <div class="page-toolbar__right">
          <el-switch v-model="onlyAlert" active-text="仅看爆仓" />
          <el-divider class="page-toolbar__divider" direction="vertical" />
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="loadSummary">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>

      <div class="page-table-wrapper">
        <AppTable
          v-loading="loading"
          :data="displayTree"
          class="page-table"
          row-key="id"
          default-expand-all
          border
          :tree-props="{ children: 'children', hasChildren: 'hasChildren' }"
        >
          <template #empty>
            <el-empty v-if="loadError" description="加载失败">
              <el-button type="primary" @click="loadSummary">重试</el-button>
            </el-empty>
            <el-empty v-else description="暂无网点数据" />
          </template>
          <el-table-column prop="name" label="网点名称" min-width="220" show-overflow-tooltip align="center" />
          <el-table-column prop="level" label="层级" width="90" align="center">
            <template #default="scope">{{ levelLabel(scope.row.level) }}</template>
          </el-table-column>
          <el-table-column prop="orgType" label="机构类型" width="120" align="center">
            <template #default="scope">{{ orgTypeLabel(scope.row.orgType) }}</template>
          </el-table-column>
          <el-table-column label="库存 / 容量" width="150" align="center">
            <template #default="scope">
              <span v-if="hasCapacity(scope.row)" class="outlet-cell-num">
                {{ scope.row.currentStock ?? 0 }} / {{ scope.row.capacity }}
              </span>
              <span v-else class="outlet-cell-muted">未启用</span>
            </template>
          </el-table-column>
          <el-table-column label="使用率" width="200" align="center">
            <template #default="scope">
              <template v-if="hasCapacity(scope.row)">
                <el-progress
                  :percentage="clampPercent(scope.row.usagePercent)"
                  :status="scope.row.alerted ? 'exception' : percentStatus(scope.row.usagePercent)"
                  :stroke-width="10"
                />
                <el-tag v-if="scope.row.alerted" type="danger" size="small" class="outlet-alert-tag">爆仓</el-tag>
              </template>
              <span v-else class="outlet-cell-muted">—</span>
            </template>
          </el-table-column>
        </AppTable>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import AppTable from "@/components/AppTable/index.vue";
import OutletAPI, { type OutletSummaryNode } from "@/api/outlet";

defineOptions({ name: "OutletStock" });

const tree = ref<OutletSummaryNode[]>([]);
const loading = ref(false);
const loadError = ref(false);
const onlyAlert = ref(false);

const LEVEL_LABELS: Record<number, string> = { 1: "县级", 2: "镇级", 3: "村级" };
const ORG_TYPE_LABELS: Record<number, string> = {
  1: "分公司",
  2: "一级转运中心",
  3: "二级转运中心",
  4: "网点",
  5: "自提点",
};
function levelLabel(level?: number): string {
  return level != null ? LEVEL_LABELS[level] ?? "—" : "—";
}
function orgTypeLabel(orgType?: number): string {
  return orgType != null ? ORG_TYPE_LABELS[orgType] ?? "—" : "—";
}

/** 是否登记了有效容量（null/0 视为未启用容量管理，与后端 usagePercent=0 同口径） */
function hasCapacity(node: OutletSummaryNode): boolean {
  return (node.capacity ?? 0) > 0;
}
function clampPercent(percent?: number): number {
  if (percent == null) return 0;
  return Math.max(0, Math.min(100, percent));
}
function percentStatus(percent?: number): "" | "success" | "warning" {
  const p = clampPercent(percent);
  if (p >= 80) return "warning";
  return "";
}

/** 深度优先展开为扁平列表（KPI 统计用，父节点不累加子孙，仅计各自登记值） */
const flatNodes = computed<OutletSummaryNode[]>(() => {
  const acc: OutletSummaryNode[] = [];
  const walk = (nodes: OutletSummaryNode[]) => {
    for (const n of nodes) {
      acc.push(n);
      if (n.children && n.children.length) walk(n.children);
    }
  };
  walk(tree.value);
  return acc;
});

const kpi = computed(() => {
  let alerted = 0;
  let stock = 0;
  let capacity = 0;
  for (const n of flatNodes.value) {
    if (n.alerted) alerted += 1;
    if (hasCapacity(n)) {
      stock += n.currentStock ?? 0;
      capacity += n.capacity ?? 0;
    }
  }
  return { total: flatNodes.value.length, alerted, stock, capacity };
});

/** 仅看爆仓时按节点 alerted 过滤（保留原始父子结构，命中节点连同其爆仓子孙一起显示） */
const displayTree = computed<OutletSummaryNode[]>(() => {
  if (!onlyAlert.value) return tree.value;
  const filter = (nodes: OutletSummaryNode[]): OutletSummaryNode[] => {
    const out: OutletSummaryNode[] = [];
    for (const n of nodes) {
      const children = n.children ? filter(n.children) : [];
      if (n.alerted || children.length) {
        out.push({ ...n, children });
      }
    }
    return out;
  };
  return filter(tree.value);
});

async function loadSummary() {
  loading.value = true;
  loadError.value = false;
  try {
    tree.value = await OutletAPI.summary();
  } catch {
    loadError.value = true;
    tree.value = [];
  } finally {
    loading.value = false;
  }
}

onMounted(loadSummary);
</script>

<style scoped>
.outlet-kpi-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--space-3);
  margin-bottom: var(--space-3);
}
.outlet-kpi-card {
  border-radius: var(--radius-md);
}
.outlet-kpi-label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}
.outlet-kpi-value {
  margin-top: var(--space-1);
  font-family: var(--font-num);
  font-size: var(--font-hero);
  color: var(--text-title);
}
.outlet-kpi-value.is-alert {
  color: var(--brand);
}
.outlet-toolbar-tip {
  font-size: var(--font-tip);
  color: var(--text-caption);
}
.outlet-cell-num {
  font-family: var(--font-num);
  font-variant-numeric: tabular-nums;
  color: var(--text-body);
}
.outlet-cell-muted {
  color: var(--text-placeholder);
}
.outlet-alert-tag {
  margin-top: var(--space-1);
}
</style>
