<script setup lang="ts">
/**
 * 批量多车轨迹回放入口页面（C15 MON-01）
 *
 * 左栏：车辆穿梭框（最多 20 辆）+ 时间范围选择 + 查询按钮
 * 右栏：TrackBatchMap 多车轨迹组件
 */
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import TraceAPI, {
  type BatchReplayQuery,
  type LocationRecordItem,
  type StayPointItem,
  type TrackSegment,
} from "@/api/trace";
import TruckAPI, { type TruckRecord } from "@/api/truck";
import TrackBatchMap from "@/components/TrackBatchMap.vue";

const MAX_VEHICLES = 20; // 服务端硬上限

const loading = ref(false);
const vehicles = ref<TruckRecord[]>([]);
const selectedIds = ref<string[]>([]); // 穿梭框右侧目标（选中的车辆）
const dateRange = ref<[string, string] | null>(null);
const trails = ref<Record<string, LocationRecordItem[]>>({});
/** M7：沿道路分段与停留点（逐车 /trace/route）；请求中=true，供地图显示加载态 */
const segments = ref<Record<string, TrackSegment[]>>({});
const stays = ref<Record<string, StayPointItem[]>>({});
const routeLoading = ref(false);
/** 纠偏降级车辆ID：这些车用原始点折线，需提示不可计费 */
const fallbackVehicles = ref<string[]>([]);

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
    const ids = Object.keys(trails.value);

    // M7：原始点已能回放；再逐车补「沿道路 + 停留点」。
    // 单台失败只降级该台（画原始点折线），不阻断其余车与回放。
    segments.value = {};
    stays.value = {};
    fallbackVehicles.value = [];
    if (ids.length > 0) {
      routeLoading.value = true;
      const results = await Promise.all(ids.map(async (id) => {
        try {
          const route = await TraceAPI.trackRoute({
            truckId: id,
            startTime: dateRange.value?.[0],
            endTime: dateRange.value?.[1],
          });
          return { id, route };
        } catch {
          return { id, route: null };
        }
      }));
      const segMap: Record<string, TrackSegment[]> = {};
      const stayMap: Record<string, StayPointItem[]> = {};
      for (const r of results) {
        segMap[r.id] = r.route?.routePolyline ?? [];
        stayMap[r.id] = r.route?.stayPoints ?? [];
        if (!r.route) fallbackVehicles.value.push(r.id);
      }
      segments.value = segMap;
      stays.value = stayMap;
      routeLoading.value = false;
    }

    const totalVehicles = ids.length;
    const totalPoints = Object.values(trails.value).reduce((a, arr) => a + arr.length, 0);
    if (totalVehicles === 0) {
      ElMessage.info("所选时间范围内无轨迹数据");
    } else if (fallbackVehicles.value.length > 0) {
      ElMessage.warning(
        `已加载 ${totalVehicles} 辆车 / ${totalPoints} 个轨迹点；`
        + `${fallbackVehicles.value.length} 辆沿道路纠偏失败，已降级为原始点折线`,
      );
    } else {
      ElMessage.success(`已加载 ${totalVehicles} 辆车 / ${totalPoints} 个轨迹点（含沿道路纠偏与停留点）`);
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
        <span class="batch-replay__title-main">
          <el-icon class="batch-replay__title-icon"><Van /></el-icon>
          批量轨迹回放
        </span>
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
          class="w-100"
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
          :titles="['全部车辆', '已选车辆']"
          :filterable="true"
          filter-placeholder="搜索车牌号"
          :target-order="'push'"
          :left-default-checked="[]"
          :right-default-checked="[]"
          class="w-100 batch-replay__transfer"
          :height="320"
        />
      </div>

      <!-- 查询按钮固定在侧栏底部，不随条件区滚动 -->
      <div class="batch-replay__actions">
        <el-button
          type="primary"
          class="w-100"
          :disabled="!canQuery"
          :loading="loading"
          @click="doQuery"
        >
          <el-icon v-if="!loading"><Search /></el-icon>
          查询轨迹
        </el-button>

        <div class="batch-replay__footer">
          <el-icon><InfoFilled /></el-icon>
          坐标系：BD09（百度坐标），自动适配地图
        </div>
      </div>
    </aside>

    <!-- 右栏：地图 -->
    <section class="batch-replay__map">
      <TrackBatchMap
        v-if="Object.keys(trails).length > 0 || loading"
        ref="batchMapRef"
        :trails="trails"
        :vehicle-labels="vehicleLabels"
        :segments="segments"
        :stays="stays"
        :loading="routeLoading"
      />
      <div v-else class="batch-replay__empty">
        <el-icon class="batch-replay__empty-icon"><Pointer /></el-icon>
        <p>请在左侧选择车辆和时间范围，然后点「查询轨迹」</p>
        <small>后端强制封顶：最多 20 辆车、每车最多 2000 点</small>
      </div>
    </section>
  </div>
</template>

<style scoped lang="scss">
.batch-replay {
  display: flex;
  gap: var(--space-4);
  height: calc(100vh - 56px);
  padding: var(--space-4);

  &__side {
    flex-shrink: 0;
    width: 420px;
    padding: var(--space-4);
    overflow-y: auto;
    background: var(--surface-card);
    border: 1px solid var(--line);
    border-radius: var(--radius-sm);
  }

  &__title {
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
    margin: 0 0 var(--space-4);
    font-size: var(--font-sub);
    font-weight: var(--font-weight-semibold);

    small {
      font-size: var(--font-tip);
      font-weight: var(--font-weight-regular);
      color: var(--text-caption);
    }
  }

  &__title-main {
    display: flex;
    gap: var(--space-2);
    align-items: center;
  }

  &__title-icon {
    color: var(--el-color-primary);
  }

  &__field { margin-bottom: calc(var(--space-3) + 2px); }

  &__label {
    display: flex;
    justify-content: space-between;
    margin-bottom: calc(var(--space-1) + 2px);
    font-size: var(--font-aux);
    font-weight: var(--font-weight-medium);
    color: var(--text-title);
  }

  &__count {
    font-family: ui-monospace, monospace;
    font-size: var(--font-tip);
    font-weight: var(--font-weight-semibold);
    color: var(--el-color-primary);
  }

  &__hint {
    margin-top: var(--space-1);
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  // 穿梭框两栏等分侧栏宽度，靠组件变量控制，不穿透改内部节点
  &__transfer {
    --el-transfer-panel-width: 168px;
  }

  &__actions {
    position: sticky;
    bottom: 0;
    padding-top: var(--space-3);
    background: var(--surface-card);
    border-top: 1px solid var(--line);
  }

  &__footer {
    display: flex;
    gap: var(--space-1);
    align-items: center;
    padding-top: var(--space-3);
    font-size: var(--font-tip);
    color: var(--text-caption);
  }

  &__map {
    position: relative;
    flex: 1;
    min-width: 0;
    overflow: hidden;
    background: var(--surface-card);
    border: 1px solid var(--line);
    border-radius: var(--radius-sm);
  }

  &__empty {
    position: absolute;
    inset: 0;
    display: flex;
    flex-direction: column;
    gap: var(--space-1);
    align-items: center;
    justify-content: center;
    color: var(--text-caption);
    text-align: center;
    p { margin: 0; font-size: var(--font-body); }
    small { font-size: var(--font-tip); }
  }

  &__empty-icon {
    font-size: var(--icon-xl);
    color: var(--text-placeholder);
  }
}

/* 手机窄屏：左右分栏改纵向堆叠，侧栏不再固定 420 溢出、地图不再被压成 2px；
   穿梭框两栏收窄，查询按钮取消吸底跟随页面滚动 */
@media (max-width: 767px) {
  .batch-replay {
    flex-direction: column;
    gap: var(--space-3);
    height: auto;
    min-height: calc(100vh - 56px);
    padding: var(--space-3);

    &__side {
      flex: none;
      width: 100%;
      min-width: 0;
      max-width: 100%;
      max-height: none;
      overflow: visible;
    }

    &__map {
      flex: none;
      width: 100%;
      min-width: 0;
      height: 320px;
      min-height: 320px;
    }

    &__transfer {
      max-width: 100%;
    }

    &__actions {
      position: static;
    }
  }
}
</style>
