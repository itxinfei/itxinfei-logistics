<script setup lang="ts">
/**
 * 批量多车轨迹回放入口页面（C15 MON-01）
 *
 * 左栏：车辆穿梭框（最多 20 辆）+ 时间范围选择 + 查询按钮
 * 右栏：TrackBatchMap 多车轨迹组件
 */
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import TraceAPI, { type BatchReplayQuery } from "@/api/trace";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import TrackBatchMap from "@/components/TrackBatchMap.vue";
import type { LocationRecordItem } from "@/api/trace";

const MAX_VEHICLES = 20; // 服务端硬上限

const loading = ref(false);
const vehicles = ref<TruckRecord[]>([]);
const selectedIds = ref<string[]>([]); // 穿梭框右侧目标（选中的车辆）
const dateRange = ref<[string, string] | null>(null);
const trails = ref<Record<string, LocationRecordItem[]>>({});

// ============ 加载车辆全量 ============
const loadVehicles = async () => {
  try {
    // truck API 分页拉，管理端车辆通常 ≤500 辆，直接取 size=500 够用
    const res = await TruckAPI.page({ page: 1, pageSize: 500 });
    const arr = (res as any)?.items ?? (res as any)?.records ?? [];
    vehicles.value = arr as TruckRecord[];
  } catch (e: any) {
    ElMessage.error("加载车辆列表失败: " + (e?.message ?? e));
  }
};

onMounted(loadVehicles);

// ============ 穿梭框数据源 ============
const transferData = computed(() =>
  vehicles.value.map((v) => ({
    key: v.id,
    label: v.licensePlate ?? v.id,
    disabled: false,
  }))
);

const vehicleLabels = computed<Record<string, string>>(() => {
  const m: Record<string, string> = {};
  for (const v of vehicles.value) m[v.id] = v.licensePlate ?? v.id;
  return m;
});

const canQuery = computed(() =>
  selectedIds.value.length > 0
  && selectedIds.value.length <= MAX_VEHICLES
  && !!dateRange.value
);

// ============ 查询 ============
const doQuery = async () => {
  if (!dateRange.value) { ElMessage.warning("请选择时间范围"); return; }
  if (selectedIds.value.length === 0) { ElMessage.warning("请至少选一辆车"); return; }
  if (selectedIds.value.length > MAX_VEHICLES) {
    ElMessage.warning(`最多同时回放 ${MAX_VEHICLES} 辆车`);
    return;
  }

  loading.value = true;
  try {
    const q: BatchReplayQuery = {
      businessIds: selectedIds.value,
      type: "truck",
      startTime: dateRange.value[0],
      endTime: dateRange.value[1],
      pointsPerVehicle: 1000,
    };
    const res = await TraceAPI.batchReplay(q);
    trails.value = (res as unknown as Record<string, LocationRecordItem[]>) ?? {};

    const totalVehicles = Object.keys(trails.value).length;
    const totalPoints = Object.values(trails.value).reduce((a, arr) => a + arr.length, 0);
    if (totalVehicles === 0) {
      ElMessage.info("所选时间范围内无轨迹数据");
    } else {
      ElMessage.success(`已加载 ${totalVehicles} 辆车 / ${totalPoints} 个轨迹点`);
    }
  } catch (e: any) {
    ElMessage.error("查询失败: " + (e?.message ?? e));
  } finally {
    loading.value = false;
  }
};

// ============ 默认时间范围（今天 00:00 到现在） ============
const setDefaultRange = () => {
  const now = new Date();
  const start = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0);
  const fmt = (d: Date) => d.toISOString().replace("T", " ").slice(0, 19);
  dateRange.value = [fmt(start), fmt(now)];
};

onMounted(() => {
  setDefaultRange();
});

// ============ Resize 监听（给 echarts） ============
let resizeTimer: number | null = null;
const handleResize = () => {
  if (resizeTimer) clearTimeout(resizeTimer);
  resizeTimer = window.setTimeout(() => (batchMapRef.value as any)?.resize?.(), 100);
};
onMounted(() => window.addEventListener("resize", handleResize));
onBeforeUnmount(() => {
  window.removeEventListener("resize", handleResize);
  if (resizeTimer) clearTimeout(resizeTimer);
});

const batchMapRef = ref<InstanceType<typeof TrackBatchMap> | null>(null);
</script>

<template>
  <div class="batch-replay">
    <!-- 左栏：查询条件 -->
    <aside class="batch-replay__side">
      <h2 class="batch-replay__title">
        🚚 批量轨迹回放
        <small>最多 {{ MAX_VEHICLES }} 辆车 / 每车最多 2000 点</small>
      </h2>

      <!-- 时间范围 -->
      <div class="batch-replay__field">
        <label class="batch-replay__label">时间范围</label>
        <el-date-picker
          v-model="dateRange"
          type="datetimerange"
          range-separator="至"
          start-placeholder="开始"
          end-placeholder="结束"
          value-format="YYYY-MM-DD HH:mm:ss"
          format="YYYY-MM-DD HH:mm"
          style="width: 100%"
        />
        <div class="batch-replay__hint">默认今日 00:00 起</div>
      </div>

      <!-- 车辆穿梭框 -->
      <div class="batch-replay__field">
        <label class="batch-replay__label">
          选择车辆
          <span class="batch-replay__count">{{ selectedIds.length }} / {{ MAX_VEHICLES }}</span>
        </label>
        <el-transfer
          v-model="selectedIds"
          :data="transferData"
          titles="全部车辆"
          target-titles="已选车辆"
          :filterable="true"
          filter-placeholder="搜索车牌号"
          :target-order="'push'"
          :left-default-checked="[]"
          :right-default-checked="[]"
          style="width: 100%"
          :height="320"
        />
      </div>

      <!-- 查询按钮 -->
      <button
        class="batch-replay__btn"
        :disabled="!canQuery || loading"
        :class="{ 'is-primary': canQuery }"
        @click="doQuery"
      >
        {{ loading ? "查询中..." : "🔍 查询轨迹" }}
      </button>

      <div class="batch-replay__footer">
        💡 坐标系：BD09（百度坐标），自动适配地图
      </div>
    </aside>

    <!-- 右栏：地图 -->
    <section class="batch-replay__map">
      <TrackBatchMap
        v-if="Object.keys(trails).length > 0 || loading"
        ref="batchMapRef"
        :trails="trails"
        :vehicle-labels="vehicleLabels"
      />
      <div v-else class="batch-replay__empty">
        <p>👈 请在左侧选择车辆和时间范围，然后点"查询轨迹"</p>
        <small>后端强制封顶：最多 20 辆车、每车最多 2000 点</small>
      </div>
    </section>
  </div>
</template>

<style scoped lang="scss">
.batch-replay {
  display: flex;
  gap: 16px;
  height: calc(100vh - 56px);
  padding: 16px;

  &__side {
    flex-shrink: 0;
    width: 360px;
    padding: 16px;
    overflow-y: auto;
    background: #fff;
    border: 1px solid #eef0f3;
    border-radius: 8px;
  }

  &__title {
    margin: 0 0 16px;
    font-size: 16px;
    font-weight: var(--font-weight-semibold);
    small {
      display: block;
      margin-top: 4px;
      font-size: 12px;
      font-weight: var(--font-weight-regular);
      color: #86909c;
    }
  }

  &__field { margin-bottom: 14px; }

  &__label {
    display: flex;
    justify-content: space-between;
    margin-bottom: 6px;
    font-size: 13px;
    font-weight: var(--font-weight-medium);
    color: #333;
  }

  &__count {
    font-family: ui-monospace, monospace;
    font-size: 12px;
    font-weight: var(--font-weight-semibold);
    color: #14b8a6;
  }

  &__hint {
    margin-top: 4px;
    font-size: 12px;
    color: #86909c;
  }

  &__btn {
    width: 100%;
    padding: 10px 16px;
    font-size: 14px;
    font-weight: var(--font-weight-semibold);
    color: #333;
    cursor: pointer;
    background: #f7f8fa;
    border: 1px solid #d0d3d8;
    border-radius: 6px;
    transition: all 0.15s;

    &.is-primary {
      color: #fff;
      background: #14b8a6;
      border-color: #14b8a6;
      &:hover { background: #0fa095; }
    }

    &:disabled { cursor: not-allowed; opacity: 0.5; }
  }

  &__footer {
    padding-top: 12px;
    margin-top: 16px;
    font-size: 12px;
    color: #86909c;
    border-top: 1px dashed #eef0f3;
  }

  &__map {
    position: relative;
    flex: 1;
    min-width: 0;
    overflow: hidden;
    background: #fff;
    border: 1px solid #eef0f3;
    border-radius: 8px;
  }

  &__empty {
    position: absolute;
    inset: 0;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    color: #86909c;
    text-align: center;
    p { margin: 0 0 8px; font-size: 15px; }
    small { font-size: 12px; }
  }
}

/* el-transfer 自定义窄宽度 */
:deep(.el-transfer-panel) { width: 140px !important; }
:deep(.el-transfer-panel__body) { height: 260px !important; }
</style>
