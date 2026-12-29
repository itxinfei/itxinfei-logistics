<template>
  <div class="page-container">
    <el-card class="page-content" shadow="never">
      <div class="page-toolbar outlet-stats__toolbar">
        <div class="page-toolbar__left">
          <el-form :model="query" inline @submit.prevent="handleSearch">
            <el-form-item label="自提点" prop="orgId">
              <OutletOrgSelect v-model="query.orgId" />
            </el-form-item>
            <el-form-item label="统计周期" prop="dateRange">
              <el-date-picker
                v-model="query.dateRange"
                type="daterange"
                value-format="YYYY-MM-DD"
                range-separator="至"
                start-placeholder="开始日期"
                end-placeholder="结束日期"
                :clearable="false"
                aria-label="统计周期"
              />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="loading" @click="handleSearch">查询</el-button>
              <el-button @click="handleReset">重置</el-button>
            </el-form-item>
          </el-form>
        </div>
        <div class="page-toolbar__right">
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="loadStats">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>

      <el-alert
        type="info"
        :closable="false"
        show-icon
        title="口径：按 pickup_arrive_time 归入到件，pickup_verify_time 非空计为已核销，代取以 pickup_verify_method=PROXY 为准；周期结束日为不含（选当天即查当天）。"
      />

      <div v-if="loadError" class="outlet-stats__block">
        <el-empty description="统计加载失败">
          <el-button type="primary" @click="loadStats">重试</el-button>
        </el-empty>
      </div>

      <div v-else-if="!query.orgId" class="outlet-stats__block">
        <el-empty description="请先选择自提点" />
      </div>

      <div v-else v-loading="loading" class="outlet-stats__block">
        <div class="outlet-stats-grid">
          <el-card class="outlet-stat-card" shadow="never">
            <div class="outlet-stat-label">到件数</div>
            <div class="outlet-stat-value">{{ formatNumber(stats?.arrivedCount) }}</div>
          </el-card>
          <el-card class="outlet-stat-card" shadow="never">
            <div class="outlet-stat-label">已核销</div>
            <div class="outlet-stat-value">{{ formatNumber(stats?.verifiedCount) }}</div>
          </el-card>
          <el-card class="outlet-stat-card" shadow="never">
            <div class="outlet-stat-label">网点核销率</div>
            <div class="outlet-stat-value">{{ percentText(stats?.verifyRate) }}</div>
            <div class="outlet-stat-sub">已核销 / 到件数</div>
          </el-card>
          <el-card class="outlet-stat-card" shadow="never">
            <div class="outlet-stat-label">代取占比</div>
            <div class="outlet-stat-value">{{ percentText(stats?.proxyRatio) }}</div>
            <div class="outlet-stat-sub">代取 {{ formatNumber(stats?.proxyVerifiedCount) }} 单</div>
          </el-card>
          <el-card class="outlet-stat-card" shadow="never">
            <div class="outlet-stat-label">平均取件时长</div>
            <div class="outlet-stat-value">{{ minutesText(stats?.avgPickupMinutes) }}</div>
            <div class="outlet-stat-sub">入库 → 核销</div>
          </el-card>
          <el-card class="outlet-stat-card" shadow="never">
            <div class="outlet-stat-label">超 7 天未取</div>
            <div class="outlet-stat-value" :class="{ 'is-alert': (stats?.overdue7dCount ?? 0) > 0 }">
              {{ formatNumber(stats?.overdue7dCount) }}
            </div>
            <div class="outlet-stat-sub">占比 {{ percentText(stats?.overdue7dRatio) }}</div>
          </el-card>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
/**
 * 自提核销统计看板（A-6 /《108》§3.4，镇/县运营用）。
 *
 * 只读：数据经 web-manager `GET /api/manager/outlet/{orgId}/stats` 转 oms 内部端点。
 * 异常登记（拒收/退回/改址/破损）不在管理端开放——那四类在 oms 侧强制校验
 * operatorOrgId == pickup_org_id，写端点只挂 web-courier。
 */
import { onMounted, reactive, ref } from "vue";
import { Refresh } from "@element-plus/icons-vue";
import OutletAPI, { type OutletStats } from "@/api/outlet";
import { formatNumber } from "@/utils/format";
import OutletOrgSelect from "@/views/outlet/components/OutletOrgSelect.vue";

defineOptions({ name: "OutletStats" });

const query = reactive<{ orgId?: string | number; dateRange: [string, string] | null }>({
  orgId: undefined,
  dateRange: null,
});

const stats = ref<OutletStats | null>(null);
const loading = ref(false);
const loadError = ref(false);

/** 周期结束日 +1 天（后端 end 为不含上界），避免选「当天」时区间为空 */
function shiftDate(date: string, days: number): string {
  const d = new Date(`${date}T00:00:00`);
  d.setDate(d.getDate() + days);
  const month = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${d.getFullYear()}-${month}-${day}`;
}

function today(): string {
  return shiftDate(new Date().toISOString().slice(0, 10), 0);
}

function percentText(ratio?: number): string {
  const value = ratio ?? 0;
  return `${(value * 100).toFixed(1)}%`;
}

function minutesText(minutes?: number): string {
  const value = minutes ?? 0;
  return `${value.toFixed(1)} 分钟`;
}

async function loadStats(): Promise<void> {
  if (query.orgId == null || query.orgId === "") {
    stats.value = null;
    return;
  }
  const [start, end] = query.dateRange ?? [];
  loading.value = true;
  loadError.value = false;
  try {
    stats.value = await OutletAPI.stats(query.orgId, {
      start: start ?? undefined,
      end: end ? shiftDate(end, 1) : undefined,
    });
  } catch {
    // 失败由请求拦截器统一提示；清空数据并置错误态
    loadError.value = true;
    stats.value = null;
  } finally {
    loading.value = false;
  }
}

function handleSearch(): void {
  loadStats();
}

function handleReset(): void {
  query.dateRange = [today(), today()];
  loadStats();
}

onMounted(() => {
  query.dateRange = [today(), today()];
});
</script>

<style scoped lang="scss">
.outlet-stats__toolbar {
  flex-wrap: wrap;
  row-gap: var(--space-3);
}

.outlet-stats__block {
  min-height: 220px;
}

.outlet-stats-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
}

.outlet-stat-card {
  border-radius: var(--radius-md);
}

.outlet-stat-label {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

.outlet-stat-value {
  margin-top: var(--space-1);
  font-family: var(--font-num);
  font-size: var(--font-hero);
  font-variant-numeric: tabular-nums;
  color: var(--text-title);
}

.outlet-stat-value.is-alert {
  color: var(--brand);
}

.outlet-stat-sub {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  color: var(--text-caption);
}

@media (max-width: 1440px) {
  .outlet-stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
