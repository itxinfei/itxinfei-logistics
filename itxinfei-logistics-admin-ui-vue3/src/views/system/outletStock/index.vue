<template>
  <div class="page-container">
    <div class="page-head">
      <div class="page-title">网点库存看板</div>
      <div class="page-actions">
        <el-button :loading="!loaded" @click="load">刷新</el-button>
      </div>
    </div>

    <div class="panel">
      <div class="summary-strip">
        <div class="summary-item">
          <span class="summary-label">网点机构数</span>
          <span class="summary-value">{{ stats.outlets }}</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">爆仓机构数</span>
          <span class="summary-value danger">{{ stats.alerted }}</span>
        </div>
        <div class="summary-item">
          <span class="summary-label">当前库存合计</span>
          <span class="summary-value">{{ stats.stock }}</span>
        </div>
      </div>

      <!-- 表格统一走 AppTable（UI 守卫 tableTags 只降不升，禁直写 el-table） -->
      <AppTable
        v-loading="!loaded"
        :data="tableRows"
        row-key="id"
        :tree-props="{ children: 'children' }"
        default-expand-all
        tooltip-effect="dark"
      >
        <el-table-column label="机构名称" prop="name" min-width="220" align="left" show-overflow-tooltip />
        <el-table-column label="行政层级" prop="level" width="90" align="center">
          <template #default="{ row }">{{ levelLabel(row.level) }}</template>
        </el-table-column>
        <el-table-column label="机构类型" prop="orgType" width="110" align="center">
          <template #default="{ row }">{{ orgTypeLabel(row.orgType) }}</template>
        </el-table-column>
        <el-table-column label="登记容量" prop="capacity" width="100" align="center">
          <template #default="{ row }">{{ row.capacity ?? "-" }}</template>
        </el-table-column>
        <el-table-column label="当前库存" prop="currentStock" width="100" align="center">
          <template #default="{ row }">{{ row.currentStock ?? "-" }}</template>
        </el-table-column>
        <el-table-column label="使用率" prop="usagePercent" width="120" align="center">
          <template #default="{ row }">
            <span :class="{ 'text-danger': row.alerted }">{{ row.usagePercent ?? 0 }}%</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag v-if="row.alerted" type="danger" size="small">爆仓</el-tag>
            <el-tag v-else-if="row.orgType === 4 || row.orgType === 5" type="success" size="small">正常</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <template #empty>
          <span>{{ loaded ? "暂无网点数据" : "加载中…" }}</span>
        </template>
      </AppTable>
    </div>
  </div>
</template>

<script lang="ts" setup>
/**
 * 网点库存看板（K1，《107》§SPEC-4.1）。
 *
 * 数据源：GET /api/manager/outlet/summary（BFF → aggregation → auth /internal/outlet/summary），
 * 树形出参按 parent_id 组树；节点容量/库存取该机构自身登记值，父节点不累加子孙。
 *
 * 五态：加载中（表格 loading + 空态文案）、空态（#empty 插槽）、错误（拦截器提示 + 保持空态）、
 *       超长（列 show-overflow-tooltip）、超多（表格自身滚动，无横向滚动）。
 */
import { computed, onMounted, ref } from "vue";
import AppTable from "@/components/AppTable/index.vue";
import OutletAPI, { type OutletSummaryNode } from "@/api/outlet";

/** 层级文案（与 OrgService.resolveLevelByParent 口径：仅 org_type∈{4,5} 有值） */
const LEVEL_LABELS: Record<number, string> = { 1: "县级", 2: "镇级", 3: "村级" };

const ORG_TYPE_LABELS: Record<number, string> = {
  1: "分公司",
  2: "一级转运中心",
  3: "二级转运中心",
  4: "网点",
  5: "自提点",
};

function levelLabel(level?: number): string {
  return (level && LEVEL_LABELS[level]) || "-";
}

function orgTypeLabel(orgType?: number): string {
  return (orgType && ORG_TYPE_LABELS[orgType]) || "-";
}

const tree = ref<OutletSummaryNode[]>([]);
const loaded = ref(false);

/** AppTable 树模式要求一维数据且每项自带 children：同对象引用递归铺平即可 */
function flatten(nodes: OutletSummaryNode[]): OutletSummaryNode[] {
  const out: OutletSummaryNode[] = [];
  const walk = (list: OutletSummaryNode[]) => {
    for (const node of list) {
      out.push(node);
      if (node.children?.length) {
        walk(node.children);
      }
    }
  };
  walk(nodes);
  return out;
}

const tableRows = computed<OutletSummaryNode[]>(() => flatten(tree.value));

const stats = computed(() => {
  let outlets = 0;
  let alerted = 0;
  let stock = 0;
  for (const row of tableRows.value) {
    if (row.orgType === 4 || row.orgType === 5) {
      outlets += 1;
    }
    if (row.alerted) {
      alerted += 1;
    }
    stock += row.currentStock ?? 0;
  }
  return { outlets, alerted, stock };
});

async function load() {
  loaded.value = false;
  try {
    const data = await OutletAPI.summary();
    tree.value = data ?? [];
  } catch {
    // 失败由请求拦截器统一提示；此处保持空态，避免页面空白无解释
    tree.value = [];
  } finally {
    loaded.value = true;
  }
}

onMounted(load);
</script>

<style lang="scss" scoped>
.summary-strip {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-6);
  padding-bottom: var(--space-4);
  margin-bottom: var(--space-4);
  border-bottom: 1px solid var(--border-color-lighter);
}

.summary-item {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.summary-label {
  font-size: var(--font-size-base);
  color: var(--text-color-secondary);
}

.summary-value {
  font-size: var(--font-size-xl);
  font-weight: 600;
  color: var(--text-color-primary);

  &.danger {
    color: var(--el-color-danger);
  }
}

.text-danger {
  color: var(--el-color-danger);
  font-weight: 600;
}
</style>
