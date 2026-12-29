<template>
  <el-dialog
    v-model="visible"
    :title="title"
    width="640px"
    append-to-body
    destroy-on-close
    class="fence-draw-dialog"
  >
    <div v-if="modelValue" class="fence-draw">
      <div class="fence-draw__toolbar">
        <span class="fence-draw__hint">{{ hintText }}</span>
        <div class="fence-draw__actions">
          <el-button size="small" :disabled="vertices.length < 3" @click="toggleEdit">
            {{ editing ? "完成微调" : "微调顶点" }}
          </el-button>
          <el-button size="small" type="danger" plain :disabled="!vertices.length" @click="clear">
            清除重画
          </el-button>
        </div>
      </div>

      <div class="fence-draw__map">
        <MapContainer
          :center="initialCenter"
          :zoom="12"
          :enable-map-click="true"
          @ready="onMapReady"
        />
        <div v-if="isDemoMode" class="fence-draw__mask">
          演示模式未加载地图：配置百度地图 AK 后可绘制围栏（当前可填好坐标后先关闭弹窗）
        </div>
      </div>

      <div class="fence-draw__status">
        <span>已录 {{ vertices.length }} 个顶点（至少 3 个，顺序连接成多边形）</span>
        <span v-if="editing" class="fence-draw__editing">微调中：拖动顶点实时生效</span>
      </div>
    </div>

    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" :disabled="vertices.length < 3" @click="confirm">确定</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
/* eslint-disable @typescript-eslint/no-explicit-any */
import { computed, ref, watch } from "vue";
import { ElMessage } from "element-plus";
import MapContainer from "@/components/MapContainer/index.vue";
import { isDemo } from "@/demo";
import type { LngLat, MapProvider } from "@/utils/map";

defineOptions({ name: "FenceDrawDialog" });

const props = withDefaults(
  defineProps<{
    modelValue: boolean;
    /** 初始顶点（WGS84，编辑态传入；新增为空） */
    points?: LngLat[];
    title?: string;
  }>(),
  {
    points: () => [],
    title: "绘制围栏",
  },
);

const emit = defineEmits<{
  "update:modelValue": [value: boolean];
  confirm: [points: LngLat[]];
}>();

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit("update:modelValue", value),
});

/** 演示模式不加载真实 SDK，地图区域仅作占位提示 */
const isDemoMode = isDemo;

/** 初始中心：有顶点取质心，否则全国视角（与 MapContainer 缺省一致） */
const initialCenter = computed<LngLat>(() => {
  const pts = props.points ?? [];
  if (!pts.length) {
    return { lng: 104.19, lat: 35.86 };
  }
  const sum = pts.reduce((acc, p) => ({ lng: acc.lng + p.lng, lat: acc.lat + p.lat }), {
    lng: 0,
    lat: 0,
  });
  return { lng: sum.lng / pts.length, lat: sum.lat / pts.length };
});

const vertices = ref<LngLat[]>([]);
const editing = ref(false);

let provider: MapProvider | null = null;
let map: any = null;
let polygon: any = null;
let clickHandler: ((event: any) => void) | null = null;
let lineUpdateHandler: ((event: any) => void) | null = null;

const hintText = computed(() => {
  if (editing.value) {
    return "微调模式：直接拖动顶点调整形状，点击「完成微调」返回选点模式";
  }
  return "在地图上点击加点（建议沿区域边界顺时针/逆时针依次单击）";
});

watch(
  () => props.modelValue,
  (opened) => {
    if (opened) {
      vertices.value = (props.points ?? []).map((p) => ({ ...p }));
      editing.value = false;
      return;
    }
    cleanup();
  },
  { immediate: true },
);

function onMapReady(payload: { provider: MapProvider; map: any }) {
  provider = payload.provider;
  map = payload.map;
  if (vertices.value.length) {
    fitToPoints();
  }
  if (vertices.value.length >= 3) {
    drawPolygon();
  }
  clickHandler = (event: any) => {
    if (editing.value || !provider) {
      return;
    }
    const raw = event?.point ?? event?.lnglat;
    if (!raw) {
      return;
    }
    const next = provider.fromVendorCoord(Number(raw.lng), Number(raw.lat));
    vertices.value = [...vertices.value, next];
    syncPolygon();
  };
  provider.onMapEvent(map, "click", clickHandler);
}

/** 视野收敛到已录顶点（点数不足 3 也照做，方便接着点） */
function fitToPoints() {
  if (!provider || !map) {
    return;
  }
  provider.fitViewport(
    map,
    vertices.value.map((p) => provider!.toVendorCoord(p.lng, p.lat)),
  );
}

function drawPolygon() {
  if (!provider || !map) {
    return;
  }
  polygon = provider.drawPolygon(map, vertices.value);
}

/** 顶点数变化时同步面覆盖物：>=3 画面，否则移除面（保留已录顶点便于继续点） */
function syncPolygon() {
  if (!provider || !map) {
    return;
  }
  if (vertices.value.length >= 3) {
    if (polygon) {
      provider.setPolygonPath(polygon, vertices.value);
    } else {
      drawPolygon();
    }
    return;
  }
  if (polygon) {
    stopEdit();
    provider.removeOverlay(map, polygon);
    polygon = null;
  }
}

function toggleEdit() {
  if (vertices.value.length < 3) {
    ElMessage.warning("至少需要 3 个顶点才能微调");
    return;
  }
  if (editing.value) {
    stopEdit();
    return;
  }
  if (!polygon) {
    drawPolygon();
  }
  if (!polygon) {
    return;
  }
  editing.value = true;
  if (typeof polygon.enableEditing === "function") {
    polygon.enableEditing();
  }
  lineUpdateHandler = () => {
    if (!polygon || !provider) {
      return;
    }
    const path = typeof polygon.getPath === "function" ? polygon.getPath() : null;
    if (!Array.isArray(path)) {
      return;
    }
    vertices.value = path.map((pt: any) =>
      provider!.fromVendorCoord(Number(pt.lng), Number(pt.lat)),
    );
  };
  if (typeof polygon.addEventListener === "function") {
    polygon.addEventListener("lineupdate", lineUpdateHandler);
  }
}

function stopEdit() {
  editing.value = false;
  if (polygon && typeof polygon.disableEditing === "function") {
    polygon.disableEditing();
  }
  if (polygon && lineUpdateHandler && typeof polygon.removeEventListener === "function") {
    polygon.removeEventListener("lineupdate", lineUpdateHandler);
  }
  lineUpdateHandler = null;
}

function clear() {
  vertices.value = [];
  if (provider && map && polygon) {
    provider.removeOverlay(map, polygon);
  }
  stopEdit();
  polygon = null;
}

function confirm() {
  if (vertices.value.length < 3) {
    ElMessage.warning("至少需要 3 个顶点");
    return;
  }
  emit("confirm", vertices.value.map((p) => ({ ...p })));
  visible.value = false;
}

/** 关闭时释放地图引用与事件，避免下次打开残留旧覆盖物 */
function cleanup() {
  stopEdit();
  if (provider && map && clickHandler) {
    provider.offMapEvent(map, "click", clickHandler);
  }
  if (provider && map && polygon) {
    provider.removeOverlay(map, polygon);
  }
  clickHandler = null;
  polygon = null;
  map = null;
  provider = null;
  vertices.value = [];
  editing.value = false;
}
</script>

<style scoped lang="scss">
.fence-draw {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.fence-draw__toolbar,
.fence-draw__status {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
}

.fence-draw__hint,
.fence-draw__status {
  font-size: var(--font-aux);
  color: var(--text-caption);
}

.fence-draw__editing {
  color: var(--el-color-primary);
}

.fence-draw__map {
  position: relative;
  height: 360px;
  overflow: hidden;
  border: 1px solid var(--card-border);
  border-radius: var(--radius-md);
}

.fence-draw__mask {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-4);
  font-size: var(--font-aux);
  color: var(--text-caption);
  text-align: center;
  background: var(--content-bg);
}
</style>
