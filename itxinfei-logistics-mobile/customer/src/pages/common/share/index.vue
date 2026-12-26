<template>
  <view class="share-page">
    <!-- 加载中：只在第一次打开时出现，重试会复用同一状态块，避免闪空 -->
    <view v-if="loading" class="share-state">
      <u-loading-icon mode="circle" size="28" />
      <text class="share-state__text">正在打开运单…</text>
    </view>

    <!-- 失效：过期/撤销/次数用完/不存在都会落到这里，文案由后端给出 -->
    <view v-else-if="errorMsg" class="share-state">
      <u-icon name="error-circle" size="34" color="var(--c-error)" />
      <text class="share-state__title">{{ errorMsg }}</text>
      <text class="share-state__text">如仍需查看，请联系寄件方重新生成分享链接。</text>
      <u-button type="primary" shape="circle" text="重新加载" @click="load" />
    </view>

    <!-- 只读视图：字段由后端脱敏，前端不再二次加工，避免两处口径不一致 -->
    <template v-else>
      <view class="share-head">
        <text class="share-head__no">{{ view.orderNo }}</text>
        <text class="share-head__status">{{ view.statusText }}</text>
      </view>

      <view class="share-card">
        <view class="share-row">
          <text class="share-row__label">寄件人</text>
          <text class="share-row__value">{{ view.senderName || '-' }}</text>
        </view>
        <view class="share-row">
          <text class="share-row__label">寄件电话</text>
          <text class="share-row__value">{{ view.senderPhone || '-' }}</text>
        </view>
        <view class="share-row">
          <text class="share-row__label">寄件地址</text>
          <text class="share-row__value">{{ view.senderAddress || '-' }}</text>
        </view>
      </view>

      <view class="share-card">
        <view class="share-row">
          <text class="share-row__label">收件人</text>
          <text class="share-row__value">{{ view.receiverName || '-' }}</text>
        </view>
        <view class="share-row">
          <text class="share-row__label">收件电话</text>
          <text class="share-row__value">{{ view.receiverPhone || '-' }}</text>
        </view>
        <view class="share-row">
          <text class="share-row__label">收件地址</text>
          <text class="share-row__value">{{ view.receiverAddress || '-' }}</text>
        </view>
      </view>

      <view class="share-card">
        <view class="share-row">
          <text class="share-row__label">预计送达</text>
          <text class="share-row__value">{{ view.estimatedArrivalTime || '-' }}</text>
        </view>
        <view class="share-row">
          <text class="share-row__label">揽收时间</text>
          <text class="share-row__value">{{ view.startTime || '-' }}</text>
        </view>
        <view class="share-row">
          <text class="share-row__label">签收时间</text>
          <text class="share-row__value">{{ view.endTime || '-' }}</text>
        </view>
      </view>

      <view class="share-foot">
        <text class="share-foot__text">
          本页为脱敏只读视图，链接有效期至 {{ view.expireTime || '-' }}。姓名、电话与详细地址已做隐藏处理。
        </text>
      </view>
    </template>
  </view>
</template>

<script setup>
/* 运单只读分享页（《79》卡 H-5 / FR-109 CST-02）
 *
 * 谁在用：收件人/收货人点开客服发来的链接，未登录直接查看。
 * 走的是网关匿名白名单 /api/share/public/{token}（不走 web-customer BFF），
 * 因此这里直接用 request 的相对 url，token 从页面参数取。
 * 注意：这个页面不读登录态、不写登录态，401 处理也不会触发（匿名接口不会返回 401）。
 */
import { ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { request } from '../../../common/request/index.js';

const token = ref('');
const loading = ref(true);
const errorMsg = ref('');
const view = ref({});

async function load() {
  if (!token.value) {
    loading.value = false;
    errorMsg.value = '分享链接缺少令牌';
    return;
  }
  loading.value = true;
  errorMsg.value = '';
  try {
    const data = await request({ url: `/share/public/${token.value}`, method: 'GET' });
    view.value = data || {};
    loading.value = false;
  } catch (e) {
    loading.value = false;
    // 后端对失效原因给了明确 400 文案（已过期/已撤销/次数用完），优先展示它
    errorMsg.value = (e && e.msg) || '分享链接无效';
  }
}

onLoad((options) => {
  token.value = (options && options.token) || '';
  load();
});
</script>

<style lang="scss" scoped>
.share-page {
  min-height: 100vh;
  padding: var(--s-6) var(--s-6) var(--s-10);
  background: var(--c-bg);
  display: flex;
  flex-direction: column;
  gap: var(--s-5);
}

.share-state {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--s-4);
  padding: var(--sz-88) var(--s-6);
  text-align: center;
}

.share-state__title {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}

.share-state__text {
  font-size: var(--f-aux);
  color: var(--c-text-3);
  line-height: var(--lh-body);
}

.share-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: var(--s-6);
  border-radius: var(--r-md);
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
}

.share-head__no {
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}

.share-head__status {
  font-size: var(--f-aux);
  color: var(--c-primary);
}

.share-card {
  padding: var(--s-2) var(--s-6);
  border-radius: var(--r-md);
  background: var(--c-surface);
  border: 1rpx solid var(--c-border);
}

.share-row {
  display: flex;
  gap: var(--s-4);
  padding: var(--s-5) 0;
  border-bottom: 1rpx solid var(--c-fill-1);
}

.share-row:last-child {
  border-bottom: none;
}

.share-row__label {
  flex: 0 0 var(--sz-140);
  font-size: var(--f-aux);
  color: var(--c-text-3);
}

.share-row__value {
  flex: 1 1 0;
  min-width: 0;
  font-size: var(--f-aux);
  color: var(--c-text-1);
  word-break: break-all;
}

.share-foot {
  padding: var(--s-2) var(--s-2) 0;
}

.share-foot__text {
  font-size: var(--f-tip);
  color: var(--c-text-2);
  line-height: var(--lh-body);
}
</style>
