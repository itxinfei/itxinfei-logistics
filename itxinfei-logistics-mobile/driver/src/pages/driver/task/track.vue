<template>
  <view class="page track-page">
    <view class="map-wrap" :class="{ 'map-wrap--demo': isDemo }">
      <view v-if="isDemo" class="map map-demo">
        <text class="map-demo-t">地图底图未启用</text>
        <text class="map-demo-s">坐标与轨迹点见下方信息</text>
      </view>
      <map
        v-else
        class="map"
        :latitude="center.latitude"
        :longitude="center.longitude"
        :markers="markers"
        :polyline="polylines"
        :scale="12"
        show-location
      ></map>
    </view>

    <ErrorBar v-if="errorMsg && !canRetry" :message="errorMsg" />
    <!-- 失败给可见动作：重试重新拉最新位置，不再只有文字 -->
    <view v-if="errorMsg && canRetry" class="retry-bar">
      <text class="retry-text">{{ errorMsg }}</text>
      <u-button type="primary" size="mini" text="重试" @click="retry"></u-button>
    </view>

    <view class="card control-card">
      <u-button
        type="primary"
        size="mini"
        :text="polling ? '停止刷新' : '实时刷新'"
        :plain="polling"
        @click="togglePolling"
      ></u-button>
      <u-button
        type="warning"
        size="mini"
        text="轨迹回放"
        plain
        @click="onReplay"
      ></u-button>
    </view>

    <view class="card">
      <view class="card-title">当前位置</view>
      <!-- 轨迹接口实际返回 longitude/latitude，与 pickLngLat 兼容口径一致；都缺时保持等待态 -->
      <text class="loc-text" v-if="latest && (latest.address || latest.longitude)"> {{
        latest.address || (latest.longitude + ',' + latest.latitude)
      }}</text>
      <text class="loc-text" v-else>等待定位…</text>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onUnmounted } from 'vue'
import { traceLatest, traceReplay } from '@/common/api/driver'
import { LOCATION_REPORT_INTERVAL_MS } from '@/common/config'
import { wgs84ToGcj02 } from '@/common/utils/coord'
import { MAP_LINE } from '@/common/theme.js'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import { onLoad } from '@dcloudio/uni-app'

const truckId = ref('')
// 演示构建不挂载 map 组件：没有地图 key 时 uni 会打 "Map key not configured." 红字
const isDemo = (import.meta.env && import.meta.env.VITE_DEMO) === 'true'
const latest = ref<any>(null)
// 有 truckId 才谈得上重试；无车辆信息属于入口错误，重试无意义
const canRetry = computed(() => !!truckId.value)
const polling = ref(false)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')
let timer: any = null

// 地图中心（GCJ-02）
const center = reactive({ latitude: 39.909, longitude: 116.397 })
const markers = ref<any[]>([])
const polylines = ref<any[]>([])

// 从轨迹点取 WGS84 经纬度（容错 lat/lng 与 latitude/longitude）
function pickLngLat(p: any): [number, number] | null {
  if (!p) return null
  const lng = p.lng ?? p.longitude
  const lat = p.lat ?? p.latitude
  if (lng == null || lat == null) return null
  return [lng, lat]
}

// 修改点：WGS84 -> GCJ-02，地图展示用火星坐标
function toGcj02(p: any): { latitude: number; longitude: number } | null {
  const lw = pickLngLat(p)
  if (!lw) return null
  const gcj = wgs84ToGcj02(lw[0], lw[1])
  return { longitude: gcj.lng, latitude: gcj.lat }
}

async function refreshLatest() {
  if (!truckId.value) {
    latest.value = null
    errorMsg.value = '未获取到车辆信息，请从任务列表重新进入'
    return
  }
  try {
    const res = await traceLatest(truckId.value, 'truck')
    latest.value = res
    errorMsg.value = ''
    const g = toGcj02(res)
    if (g) {
      center.latitude = g.latitude
      center.longitude = g.longitude
      markers.value = [
        {
          id: 1,
          latitude: g.latitude,
          longitude: g.longitude,
          title: '车辆',
          iconPath: '/static/logo-96.png',
          width: 24,
          height: 24,
        },
      ]
    }
  } catch (e) {
    latest.value = null
    errorMsg.value = '定位刷新失败，稍后重试'
  }
}

async function onReplay() {
  if (!truckId.value) return
  try {
    const res = await traceReplay(truckId.value, 'truck')
    const arr = Array.isArray(res) ? res : res?.points || res?.items || []
    const pts: any[] = []
    for (const p of arr) {
      const g = toGcj02(p)
      if (g) pts.push(g)
    }
    polylines.value = [
      {
        points: pts,
        color: MAP_LINE,
        width: 6,
        dottedLine: false,
      },
    ]
    if (pts.length > 0) {
      center.latitude = pts[pts.length - 1].latitude
      center.longitude = pts[pts.length - 1].longitude
    }
    uni.showToast({ title: '已加载回放轨迹', icon: 'none' })
    errorMsg.value = ''
  } catch (e) {
    errorMsg.value = '回放失败，请重试'
  }
}

// 重试：清掉旧错误重新拉一次，成功后会清空错误文案
function retry() {
  errorMsg.value = ''
  refreshLatest()
}

function togglePolling() {
  polling.value = !polling.value
  if (polling.value) {
    refreshLatest()
    timer = setInterval(refreshLatest, LOCATION_REPORT_INTERVAL_MS)
  } else if (timer) {
    clearInterval(timer)
    timer = null
  }
}

onLoad((opt: any) => {
  // 演示站常从首页直接进本页，没有 truckId 参数时给一个兜底车牌，避免整页"等待定位…"
  truckId.value = opt.truckId || (isDemo ? '鄂A·XF001' : '')
  refreshLatest()
  // 有车才开实时刷新；无车时保持错误态等用户返回列表重新进入
  if (truckId.value) {
    polling.value = true
    timer = setInterval(refreshLatest, LOCATION_REPORT_INTERVAL_MS)
  }
})
onUnmounted(() => {
  if (timer) clearInterval(timer)
})
</script>

<style lang="scss" scoped>
.track-page {
  padding: 0;
}
.map-wrap {
  width: 100%;
  height: 60vh;
}
.map-wrap--demo {
  height: auto;
}
.map {
  width: 100%;
  height: 100%;
}
.map-demo {
  height: var(--sz-200);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--s-2);
  background: var(--c-fill-1);
  border-bottom: 1rpx solid var(--c-border);
}
.map-demo-t {
  font-size: var(--f-sub);
  color: var(--c-text-2);
}
.map-demo-s {
  font-size: var(--f-tip);
  color: var(--c-text-3);
}
.control-card {
  display: flex;
  justify-content: space-around;
  margin: var(--s-3) var(--s-4);
}
.card-title {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-2);
}
.loc-text {
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.retry-bar {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  padding: var(--s-3) var(--s-4);
  background: var(--c-error-light);
  color: var(--c-error);
  font-size: var(--f-tip);
}
.retry-text {
  flex: 1;
  min-width: 0;
}
</style>
