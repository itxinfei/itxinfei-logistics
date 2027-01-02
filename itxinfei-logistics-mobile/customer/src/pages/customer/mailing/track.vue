<template>
  <view class="page track-page">
    <u-navbar
      :title="'实时轨迹'"
      :auto-back="true"
      :borderBottom="false"
      bgColor="var(--c-surface)"
      title-color="var(--c-text-1)"
      left-icon-color="var(--c-text-1)"
    />
    <view v-if="errorMsg" class="card t-aux track-error" role="status">
      <text>{{ errorMsg }}</text>
      <!-- 首次硬失败且无任何旧轨迹时，给出手动重试入口（轮询软失败不展示） -->
      <u-button v-if="!hasTrack" size="mini" :plain="true" text="重试" @click="load" />
    </view>

    <view v-if="loading" class="state-wrap">
      <u-loading-page :loading="true" :bgColor="'var(--c-bg)'" />
    </view>
    <view v-else-if="!hasTrack" class="state-wrap">
      <u-empty mode="map" text="暂无轨迹数据" />
      <view class="track-tip">订单调度后将展示实时轨迹</view>
    </view>
    <template v-else>
      <!-- 演示环境无地图 key：用静态路线示意图替代原生地图，其余交互保持一致 -->
      <image v-if="demoMap" class="track-map" :src="demoMapSrc" mode="widthFix" />
      <!-- 地图（H5 端 uni-app 原生 map；坐标已转 GCJ-02） -->
      <map
        v-else
        class="track-map"
        :latitude="center.lat"
        :longitude="center.lng"
        :markers="markers"
        :polyline="polyline"
        :show-location="true"
        scale="14"
      />
      <view class="track-panel">
        <view class="panel-row">
          <text class="panel-label">最新位置</text>
          <text class="panel-value">{{ latestMsg }}</text>
        </view>
        <view class="panel-row">
          <text class="panel-label">订单状态</text>
          <text class="panel-value">{{ statusText }}</text>
        </view>
      </view>

      <!-- 物流轨迹时间线：倒序展示全部节点；字段做多来源兜底，兼容真实后端与演示 mock -->
      <view v-if="timeline.length" class="card track-timeline">
        <text class="timeline-title">轨迹详情</text>
        <view class="tl-list">
          <view
            v-for="(node, idx) in timeline"
            :key="(node.time || '') + '-' + idx"
            class="tl-item"
            :class="{ 'is-latest': idx === 0 }"
          >
            <view class="tl-axis">
              <view class="tl-dot"></view>
              <view v-if="idx < timeline.length - 1" class="tl-line"></view>
            </view>
            <view class="tl-body">
              <view class="tl-head">
                <text class="tl-msg">{{ node.msg }}</text>
                <text v-if="node.time" class="tl-time">{{ node.time }}</text>
              </view>
              <text v-if="node.location" class="tl-location">{{ node.location }}</text>
            </view>
          </view>
        </view>
      </view>
    </template>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onLoad, onShow, onHide, onUnload } from '@dcloudio/uni-app';
import { traceFull } from '../../../common/api/index.js';
import { safeToGcj02 } from '../../../common/utils/coord.js';
import { statusInfo } from '../../../common/utils/order.js';
import { MAP_SUCCESS, MAP_PRIMARY, MAP_LINE, MAP_STAY, SVG_FILL, SVG_TRACK, SVG_DOT, SVG_INK, SVG_SUB, SVG_SUCCESS } from '../../../common/theme.js';
import { isDemo } from '../../../demo/mock.js';

// 演示站不加载第三方地图（无 key、无外网依赖）：用本地静态路线示意图替代
const demoMap = isDemo();
const demoMapSrc = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" width="750" height="460" viewBox="0 0 750 460">'
  + '<rect width="750" height="460" fill="' + SVG_FILL + '"/>'
  + '<path d="M 96 352 C 250 312, 320 222, 430 200 S 600 160, 654 128" stroke="' + SVG_TRACK + '" stroke-width="6" fill="none"/>'
  + '<path d="M 96 352 C 250 312, 320 222, 430 200" stroke="' + MAP_PRIMARY + '" stroke-width="6" fill="none" stroke-linecap="round"/>'
  + '<circle cx="96" cy="352" r="11" fill="' + SVG_SUCCESS + '"/>'
  + '<circle cx="654" cy="128" r="11" fill="' + MAP_PRIMARY + '"/>'
  + '<circle cx="322" cy="222" r="6" fill="' + SVG_DOT + '"/>'
  + '<circle cx="430" cy="200" r="6" fill="' + SVG_DOT + '"/>'
  + '<circle cx="588" cy="166" r="6" fill="' + SVG_DOT + '"/>'
  + '<text x="114" y="360" font-size="20" fill="' + SVG_INK + '" font-family="Noto Sans SC, PingFang SC, Microsoft YaHei, sans-serif">武汉 洪山区珞喻路网点</text>'
  + '<text x="524" y="112" font-size="20" fill="' + SVG_INK + '" font-family="Noto Sans SC, PingFang SC, Microsoft YaHei, sans-serif">长沙 岳麓区</text>'
  + '<text x="334" y="212" font-size="17" fill="' + SVG_SUB + '" font-family="Noto Sans SC, PingFang SC, Microsoft YaHei, sans-serif">赤壁</text>'
  + '<text x="442" y="192" font-size="17" fill="' + SVG_SUB + '" font-family="Noto Sans SC, PingFang SC, Microsoft YaHei, sans-serif">岳阳</text>'
  + '<text x="28" y="44" font-size="17" fill="' + SVG_DOT + '" font-family="Noto Sans SC, PingFang SC, Microsoft YaHei, sans-serif">路线示意</text>'
  + '</svg>'
);

const id = ref('');
const loading = ref(false);
// 轮询失败保留旧轨迹并给出常驻可见提示，不每 10 秒弹一次窗
const errorMsg = ref('');
const orderStatus = ref(null);
// 状态文案以后端 orderStatusLabel 为唯一真源，本地枚举仅作老数据兜底（避免两套口径）
const orderStatusLabel = ref('');
// 全链路节点：订单业务节点 + 停留点 + GPS 点，后端已按时间升序
const nodes = ref([]);
const latestMsg = ref('暂无轨迹数据');

/** 轨迹轮询间隔（与司机端/快递员端 10s 口径一致） */
const POLL_INTERVAL = 10000;
/** 地图停留点 marker 上限（与管理端单车 200 同口径；超出仍完整进时间线） */
const MAX_STAY_MARKERS = 200;

/** 节点类型 → 展示文案（后端只给 label，GPS 点 label 为空时用此兜底） */
const NODE_TYPE_TEXT = {
  ORDER_CREATED: '已下单',
  OUTLET_ARRIVED: '已到自提点',
  DELIVERED: '已核销签收',
  CANCELLED: '已取消',
  STAY: '停留',
  GPS_POINT: '位置更新',
};

const nodeText = (node) => node.label || NODE_TYPE_TEXT[node.type] || node.type || '';

let pollTimer = null;

const stopPolling = () => {
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = null;
  }
};

const startPolling = () => {
  stopPolling();
  pollTimer = setInterval(() => load({ silent: true }), POLL_INTERVAL);
};

const hasTrack = computed(() => nodes.value.length > 0);

// 时间线倒序（最新在上）；只做映射副本，不改动 nodes 原数组——地图 markers/polyline 仍按正序坐标
const timeline = computed(() => {
  const list = Array.isArray(nodes.value) ? nodes.value : [];
  return list
    .map((n) => ({
      type: n.type,
      time: n.time || '',
      msg: nodeText(n),
      location: n.subLabel || '',
    }))
    .reverse();
});

// 有坐标节点（GPS 点 + 停留点；业务节点坐标为空）→ 地图点（GCJ-02）
const points = computed(() => {
  if (!hasTrack.value) return [];
  return nodes.value
    .filter((n) => n.lng != null && n.lat != null)
    .map((n) => safeToGcj02(n.lng, n.lat))
    .filter((p) => p !== null);
});

// 状态文案唯一真源＝后端 orderStatusLabel；本地枚举只兜底老数据/异常缺字段
const statusText = computed(() => orderStatusLabel.value || statusInfo(orderStatus.value).label);

const center = computed(() => {
  const p = points.value[points.value.length - 1] || { lng: 114.3055, lat: 30.5928 };
  return p;
});

const markers = computed(() => {
  if (!hasTrack.value) return [];
  const arr = [];
  const ps = points.value;
  if (ps.length > 0) {
    // 起点（默认标记 + label）
    arr.push({
      id: 1,
      latitude: ps[0].lat,
      longitude: ps[0].lng,
      width: 20,
      height: 20,
      label: { content: '起点', color: MAP_SUCCESS, fontSize: 12, anchorX: -8, anchorY: -28 },
    });
    // 最新点（品牌图标 + 品牌红标签）
    const last = ps[ps.length - 1];
    arr.push({
      id: 2,
      latitude: last.lat,
      longitude: last.lng,
      iconPath: '/static/logo-mark-transparent.png',
      width: 28,
      height: 28,
      label: { content: '当前位置', color: MAP_PRIMARY, fontSize: 12, anchorX: -20, anchorY: -34 },
    });
  }
  // 停留点 marker（§SPEC-3.7 规则3）：标签直接展示「类型 + 时长」，与管理端同口径
  // 注：uni map marker 的 fontSize/anchor 只接受 px 数值，无法走 CSS 变量，属原生 API 限制
  const stays = nodes.value
    .filter((n) => n.type === 'STAY' && n.lng != null && n.lat != null)
    .slice(0, MAX_STAY_MARKERS);
  stays.forEach((n, i) => {
    const text = String(nodeText(n)).replace(/^停留[·・]?/, '') || '停留';
    arr.push({
      id: 100 + i,
      latitude: n.lat,
      longitude: n.lng,
      width: 16,
      height: 16,
      label: { content: text, color: MAP_STAY, fontSize: 11, anchorX: -12, anchorY: -24 },
    });
  });
  return arr;
});

const polyline = computed(() => {
  if (points.value.length < 2) return [];
  return [
    {
      points: points.value,
      color: MAP_LINE,
      width: 4,
      dottedLine: false,
    },
  ];
});

const load = async ({ silent = false } = {}) => {
  // 入口缺 orderId（如门户页跳转未带参）时直接提示，不发起请求
  if (!id.value) {
    errorMsg.value = '缺少订单信息，请从订单详情进入';
    nodes.value = [];
    return;
  }
  if (!silent) loading.value = true;
  try {
    const data = await traceFull(id.value);
    const list = (data && Array.isArray(data.nodes)) ? data.nodes : [];
    nodes.value = list;
    orderStatus.value = data ? data.orderStatus : null;
    orderStatusLabel.value = (data && data.orderStatusLabel) || '';
    const last = list.length ? list[list.length - 1] : null;
    latestMsg.value = last
      ? `${nodeText(last)}${last.time ? ` · ${last.time}` : ''}`
      : '暂无轨迹数据';
  } catch (e) {
    errorMsg.value = silent ? "轨迹刷新失败，显示的是上次结果" : "轨迹加载失败，请稍后重试";
    // 首次失败清空展示空态；轮询失败静默保留旧数据
    if (!silent) nodes.value = [];
  } finally {
    if (!silent) loading.value = false;
  }
};

onLoad((options) => {
  id.value = options.id || '';
  load();
  startPolling();
});

// 页面隐藏/卸载停轮询，回前台恢复（后台轮询白白消耗流量与电量）
onHide(stopPolling);
onUnload(stopPolling);
onShow(() => {
  if (id.value) startPolling();
});
</script>

<style lang="scss" scoped>
.track-page { padding: 0; }
.state-wrap { padding-top: var(--sz-120); }
.track-error {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--s-3);
}
.track-tip {
  text-align: center;
  color: var(--c-text-3);
  font-size: var(--f-tip);
  margin-top: var(--s-4);
}
.track-map {
  width: 100%;
  height: 70vh;
}
.track-panel {
  margin: var(--s-4) var(--s-6) var(--s-8);
  padding: var(--s-6);
  background: var(--c-surface);
  border-radius: var(--r-md);
  box-shadow: var(--shadow-card);
}
.panel-row {
  display: flex;
  justify-content: space-between;
  padding: var(--s-2) 0;
  font-size: var(--f-body);
}
.panel-label { color: var(--c-text-3); }
.panel-value { color: var(--c-text-1); }
/* 轨迹时间线卡片：与上方概览卡同一边距节奏 */
.track-timeline {
  margin: 0 var(--s-6) var(--s-8);
  padding: var(--s-6);
}
.timeline-title {
  display: block;
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
  margin-bottom: var(--s-4);
}
.tl-list { display: flex; flex-direction: column; }
.tl-item { display: flex; align-items: stretch; }
.tl-axis {
  display: flex;
  flex-direction: column;
  align-items: center;
  width: var(--s-5);
  flex-shrink: 0;
}
.tl-dot {
  width: var(--s-3);
  height: var(--s-3);
  border-radius: var(--r-round);
  background: var(--c-text-4);
  margin-top: var(--s-1);
  flex-shrink: 0;
}
.tl-line {
  flex: 1;
  width: 2rpx;
  min-height: var(--s-6);
  background: var(--c-border);
  margin: var(--s-1) 0;
}
.tl-body {
  flex: 1 1 0;
  min-width: 0;
  padding: 0 0 var(--s-5) var(--s-3);
}
.tl-item:last-child .tl-body { padding-bottom: 0; }
.tl-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: var(--s-3);
}
.tl-msg { font-size: var(--f-body); color: var(--c-text-2); }
.tl-time {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
}
.tl-location {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.tl-item.is-latest .tl-dot {
  background: var(--c-primary);
  box-shadow: 0 0 0 var(--s-1) var(--c-primary-light);
}
.tl-item.is-latest .tl-msg {
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
</style>
