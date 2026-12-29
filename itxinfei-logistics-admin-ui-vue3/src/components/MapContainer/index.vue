<!--
 * 地图容器组件：收敛厂商 SDK 加载 / AK 拉取 / 初始化 / 错误重试 / 卸载清理样板。
 * 页面只消费 ready 事件拿 { provider, map }，之后的一切覆盖物操作走 MapProvider 接口；
 * 业务轮询与 keepAlive 状态仍归页面（涉及业务语义）。
-->
<template>
  <div class="map-container">
    <div ref="mapRef" class="map-container__map" />
    <!-- 演示模式：不加载真实地图 SDK（无 AK），用示意底图明确告知，避免误判成"地图坏了" -->
    <DemoMapCanvas v-if="isDemoMode" />
    <div v-else-if="error" class="map-container__mask">
      <el-empty :description="error" :image-size="80">
        <el-button type="primary" size="small" @click="init">重试</el-button>
      </el-empty>
    </div>
    <div v-else-if="loading" class="map-container__mask">
      <span class="map-container__hint">地图加载中…</span>
    </div>
  </div>
</template>

<script setup lang="ts">
/* eslint-disable @typescript-eslint/no-explicit-any */
import { onBeforeUnmount, onMounted, ref } from "vue";
import MapConfigAPI from "@/api/map-config";
import { isDemo } from "@/demo";
import DemoMapCanvas from "@/demo/DemoMapCanvas.vue";
import { createMapProvider, type LngLat, type MapProvider } from "@/utils/map";

defineOptions({ name: "MapContainer" });

/** 演示模式不拉 AK、不加载 SDK，改为渲染示意底图 */
const isDemoMode = isDemo;

const props = withDefaults(
  defineProps<{
    /** 初始中心（缺省全国视角） */
    center?: LngLat;
    /** 初始级别（缺省 5） */
    zoom?: number;
    /** 是否开启滚轮缩放（缺省 true） */
    scrollWheelZoom?: boolean;
    /** 是否允许点击地图（绘制/选点场景置 true；缺省 false，避免误触平移） */
    enableMapClick?: boolean;
  }>(),
  {
    center: () => ({ lng: 104.19, lat: 35.86 }),
    zoom: 5,
    scrollWheelZoom: true,
    enableMapClick: false,
  }
);

const emit = defineEmits<{
  /** 初始化（含重试后）成功，页面自持 provider/map 引用 */
  ready: [payload: { provider: MapProvider; map: any }];
}>();

const mapRef = ref<HTMLElement>();
/** 加载中：不要在等 SDK 期间给用户一块无法判断的白板 */
const loading = ref(true);
const error = ref("");
let provider: MapProvider | null = null;
let map: any = null;
let timeoutTimer = 0;

/** SDK 脚本挂死（网络被墙/域名不可达）时不会触发 onerror，必须自己兜一个超时出口 */
const LOAD_TIMEOUT_MS = 12000;

function clearTimer() {
  if (timeoutTimer) {
    window.clearTimeout(timeoutTimer);
    timeoutTimer = 0;
  }
}

async function init() {
  error.value = "";
  loading.value = true;
  clearTimer();
  timeoutTimer = window.setTimeout(() => {
    if (loading.value) {
      loading.value = false;
      error.value = "地图加载超时：百度地图 SDK 未返回，请检查网络或 AK 是否有效";
    }
  }, LOAD_TIMEOUT_MS);
  try {
    const { ak, vendor } = await MapConfigAPI.get();
    if (!ak) {
      // AK 由后端下发（sys_config 的 baidu.map.ak），前端不写死，这里必须给出可操作的出口
      error.value = "未配置百度地图 AK：请在「系统配置」里新增 baidu.map.ak（浏览器端 AK）后重试";
      return;
    }
    provider = createMapProvider(vendor);
    await provider.load(ak);
    if (!mapRef.value) {
      return;
    }
    map = provider.createMap(mapRef.value, {
      center: props.center,
      zoom: props.zoom,
      scrollWheelZoom: props.scrollWheelZoom,
      enableMapClick: props.enableMapClick,
    });
    error.value = "";
    emit("ready", { provider, map });
  } catch (e: any) {
    error.value = e?.message || "地图初始化失败";
  } finally {
    clearTimer();
    loading.value = false;
  }
}

onMounted(() => {
  // 演示模式无 AK 可用：直接停在示意底图，不 emit ready，页面也就不会去画覆盖物
  if (isDemoMode) {
    loading.value = false;
    return;
  }
  void init();
});

onBeforeUnmount(() => {
  // GL SDK 无官方 dispose 入口，解除引用交由 GC 回收 WebGL 上下文（全站既有口径）
  clearTimer();
  map = null;
  provider = null;
});
</script>

<style scoped lang="scss">
.map-container,
.map-container__map {
  position: relative;
  width: 100%;
  height: 100%;
}

.map-container__mask {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--content-bg);
}

.map-container__hint {
  font-size: var(--font-aux);
  color: var(--text-caption);
}
</style>
