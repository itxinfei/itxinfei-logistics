<template>
  <view class="page">
    <u-navbar title="附近自提点" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <!-- 半径筛选：与后端 /nearby 口径一致（半径 km，最多 20 条） -->
    <view class="filter-bar">
      <AppTabBar label="查找半径" :items="radiusItems" :current="radius" @change="switchRadius" />
      <u-button
        type="primary"
        plain
        size="mini"
        :text="locating ? '定位中…' : '重新定位'"
        :loading="locating"
        @click="locate"
      />
    </view>

    <StatusBlock :state="listState" :message="errorMsg" empty-text="附近暂无可用自提点，试试扩大查找半径" @retry="reload">
      <view class="outlet-list">
        <view v-for="item in list" :key="item.id" class="card outlet-card">
          <view class="outlet-head">
            <view class="outlet-name">{{ item.name }}</view>
            <view class="outlet-distance">{{ fmtDistance(item.distanceKm) }}</view>
          </view>
          <view class="outlet-info">
            <view class="info-row">
              <text class="info-label">地址</text>
              <text class="info-value">{{ item.address || '-' }}</text>
            </view>
            <view class="info-row">
              <text class="info-label">营业时间</text>
              <text class="info-value">{{ item.businessHours || '-' }}</text>
            </view>
            <view class="info-row">
              <text class="info-label">服务半径</text>
              <text class="info-value">{{ fmtDistance(item.serviceRadiusKm) }}</text>
            </view>
            <view v-if="item.contactName || item.contractNumber" class="info-row">
              <text class="info-label">联系电话</text>
              <text class="info-value">{{ item.contactName ? item.contactName + ' ' : '' }}{{ item.contractNumber || '' }}</text>
            </view>
          </view>
        </view>
        <u-loadmore v-if="list.length" status="nomore" loadmore-text="最多展示 20 条" />
      </view>
    </StatusBlock>
  </view>
</template>

<script setup>
import { ref } from 'vue';
import { onShow, onPullDownRefresh } from '@dcloudio/uni-app';
import { nearby } from '../../../common/api/outlet.js';
import { requestSafe, RequestState, debounce } from '../../../common/request/safe.js';
import StatusBlock from '../../../components/StatusBlock.vue';
import AppTabBar from '../../../components/AppTabBar.vue';

/** 半径档位：与后端缺省 5km 对齐，最多 20 条 */
const radiusItems = [
  { key: 1, text: '1 km' },
  { key: 3, text: '3 km' },
  { key: 5, text: '5 km' },
  { key: 10, text: '10 km' },
  { key: 20, text: '20 km' },
];

const radius = ref(5);
const locating = ref(false);
const listState = ref(RequestState.FAIL);
const errorMsg = ref('');
const list = ref([]);

/** 定位失败降级坐标（武汉市中心）：H5 端常拿不到定位，给可用兜底而不是死页 */
const FALLBACK_COORDS = { latitude: 30.5928, longitude: 114.3055 };
let coords = { ...FALLBACK_COORDS };

// 切换半径会立即触发 reload，防抖避免连点重复请求（R10）
const switchRadius = debounce((key) => {
  if (radius.value === key) return;
  radius.value = key;
  reload();
}, 300);

function locate() {
  locating.value = true;
  uni.getLocation({
    type: 'wgs84',
    success: (res) => {
      coords = { latitude: res.latitude, longitude: res.longitude };
      locating.value = false;
      reload();
    },
    fail: () => {
      // 定位失败：沿用上次坐标（首访为默认城市中心），静默降级并提示
      locating.value = false;
      uni.showToast({ title: '定位失败，已按默认位置查找', icon: 'none', duration: 2500 });
      reload();
    },
  });
}

async function reload() {
  listState.value = RequestState.SUCCESS;
  const result = await requestSafe(() =>
    nearby({ latitude: coords.latitude, longitude: coords.longitude, radiusKm: radius.value })
  );
  if (result.state === RequestState.FAIL) {
    list.value = [];
    listState.value = RequestState.FAIL;
    errorMsg.value = result.message || '加载失败，请重试';
    return;
  }
  list.value = Array.isArray(result.data) ? result.data : [];
  listState.value = list.value.length ? RequestState.SUCCESS : RequestState.EMPTY;
}

function fmtDistance(km) {
  if (km == null) return '-';
  const n = Number(km);
  return Number.isNaN(n) ? String(km) : n.toFixed(1) + ' km';
}

onShow(() => {
  locate();
});
onPullDownRefresh(() => {
  reload().finally(() => uni.stopPullDownRefresh());
});
</script>

<style lang="scss" scoped>
.page {
  min-height: 100vh;
  background: var(--c-bg);
  padding-bottom: var(--space-4);
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  background: var(--c-surface);
}

.outlet-list {
  padding: var(--space-3);
}

.outlet-card {
  margin-bottom: var(--space-3);
  padding: var(--space-3);
}

.outlet-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
}

.outlet-name {
  font-size: var(--font-md);
  font-weight: var(--font-weight-semibold);
  color: var(--c-text-1);
}

.outlet-distance {
  flex-shrink: 0;
  font-size: var(--font-tip);
  color: var(--c-primary);
}

.outlet-info {
  margin-top: var(--space-2);
}

.info-row {
  display: flex;
  gap: var(--space-2);
  padding: var(--space-1) 0;
}

.info-label {
  flex-shrink: 0;
  width: 8em;
  font-size: var(--font-sm);
  color: var(--c-text-3);
}

.info-value {
  flex: 1 1 0;
  min-width: 0;
  font-size: var(--font-sm);
  color: var(--c-text-1);
  word-break: break-all;
}
</style>
