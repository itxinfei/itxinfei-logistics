<template>
  <div class="order-freight-share">
    <div class="order-freight-share__head">
      <span class="order-freight-share__title">拼车运费分摊</span>
      <span v-if="planCount > 1" class="order-freight-share__tag">
        跨 {{ planCount }} 个拼车方案
      </span>
    </div>

    <el-alert
      v-if="degraded"
      type="warning"
      :closable="false"
      show-icon
      class="order-freight-share__alert"
      :title="degradeReason || '权重数据缺失，已降级为均摊'"
    />

    <div v-loading="loading" class="order-freight-share__body">
      <el-result
        v-if="error"
        icon="error"
        title="分摊依据加载失败"
        sub-title="请检查网络后重试"
      >
        <template #extra>
          <el-button type="primary" @click="loadList">重新加载</el-button>
        </template>
      </el-result>

      <AppTable v-else-if="items.length" :data="items" border size="small">
        <el-table-column label="拼车方案" min-width="150" show-overflow-tooltip align="center">
          <template #default="{ row }">
            <span class="order-freight-share__mono">{{ row.planId || "-" }}</span>
          </template>
        </el-table-column>
        <el-table-column label="分摊口径" width="96" align="center">
          <template #default="{ row }">{{ strategyLabel(row.strategy) }}</template>
        </el-table-column>
        <el-table-column label="本单权重" width="118" align="center">
          <template #default="{ row }">{{ basisText(row) }}</template>
        </el-table-column>
        <el-table-column label="分摊比例" width="104" align="center">
          <template #default="{ row }">{{ ratioText(row.shareRatio) }}</template>
        </el-table-column>
        <el-table-column label="分摊运费(元)" width="118" align="right">
          <template #default="{ row }">{{ formatAmount(row.shareAmount) }}</template>
        </el-table-column>
        <el-table-column label="整车运费(元)" width="120" align="right">
          <template #default="{ row }">{{ formatAmount(row.totalFreight) }}</template>
        </el-table-column>
        <el-table-column label="批次" min-width="140" show-overflow-tooltip align="center">
          <template #default="{ row }">
            <span class="order-freight-share__mono">{{ row.batchNo || "-" }}</span>
          </template>
        </el-table-column>
      </AppTable>

      <el-empty
        v-else-if="!loading"
        description="该订单未参与零担拼车运费分摊"
        :image-size="48"
      />
    </div>

    <div v-if="items.length" class="order-freight-share__sum">
      分摊合计 <b>¥{{ formatAmount(allocatedSum) }}</b>
      <span class="order-freight-share__hint">比例可复算：分摊比例 × 整车运费</span>
    </div>
  </div>
</template>

<script setup lang="ts">
/**
 * 订单拼车运费分摊依据面板（POD-07 需求②「账单透明」）
 *
 * <p>只读展示：查询该订单在全部零担拼车方案下的运费分摊明细（一个客户可跨多车，故按订单聚合）。
 * 比例可复算——分摊比例 × 整车运费 = 分摊运费，尾差由末单吸收。</p>
 */
import { onMounted, ref, watch } from "vue";
import OrderAPI, { type OrderFreightShareItem } from "@/api/order";
import { formatAmount } from "@/utils/format";

const props = defineProps<{
  /** 订单 id（雪花 Long 字符串形态） */
  orderId: string;
}>();

const loading = ref(false);
const error = ref(false);
const items = ref<OrderFreightShareItem[]>([]);
const planCount = ref(0);
const allocatedSum = ref(0);
const degraded = ref(false);
const degradeReason = ref("");

async function loadList() {
  if (!props.orderId) return;
  loading.value = true;
  error.value = false;
  try {
    const res = await OrderAPI.freightShare(props.orderId);
    items.value = res?.items ?? [];
    planCount.value = Number(res?.planCount ?? 0);
    allocatedSum.value = Number(res?.allocatedSum ?? 0);
    const first = items.value[0];
    degraded.value = Number(first?.degraded ?? 0) === 1;
    degradeReason.value = first?.degradeReason ?? "";
  } catch {
    // 静默：错误由请求拦截器统一提示；清空旧数据避免切换订单后残留
    items.value = [];
    error.value = true;
  } finally {
    loading.value = false;
  }
}

watch(() => props.orderId, loadList);
onMounted(loadList);

/** 分摊口径中文名 */
function strategyLabel(strategy?: string): string {
  switch (strategy) {
    case "QUANTITY":
      return "按件数";
    case "WEIGHT":
      return "按重量";
    case "VOLUME":
      return "按体积";
    case "EQUAL":
      return "均摊";
    default:
      return strategy || "-";
  }
}

/** 权重原始值 + 单位（单位随口径变化；降级均摊无权重） */
function basisText(row: OrderFreightShareItem): string {
  if (row.basisValue === null || row.basisValue === undefined) return "-";
  const unit =
    row.strategy === "QUANTITY" ? "件" : row.strategy === "VOLUME" ? "m³" : row.strategy === "WEIGHT" ? "kg" : "";
  return `${formatAmount(row.basisValue)}${unit}`;
}

/** 分摊比例 → 百分比（两位小数） */
function ratioText(ratio?: number): string {
  if (ratio === null || ratio === undefined) return "-";
  return `${(Number(ratio) * 100).toFixed(2)}%`;
}
</script>

<style scoped>
.order-freight-share__head {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: baseline;
}

.order-freight-share__title {
  font-size: var(--font-aux);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.order-freight-share__tag {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.order-freight-share__alert {
  margin-top: var(--space-2);
}

.order-freight-share__body {
  margin-top: var(--space-2);
}

.order-freight-share__mono {
  font-family: var(--el-font-family-mono, monospace);
  font-size: var(--font-tip);
}

.order-freight-share__sum {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  align-items: baseline;
  justify-content: flex-end;
  margin-top: var(--space-2);
  font-size: var(--font-aux);
  color: var(--el-text-color-secondary);
}

.order-freight-share__sum b {
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.order-freight-share__hint {
  font-size: var(--font-tip);
}
</style>
