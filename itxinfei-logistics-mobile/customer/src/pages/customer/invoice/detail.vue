<!--
  作者：心飞为你飞
  主页：https://gitee.com/itxinfei
  仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
  描述：发票详情页（批 2.2 客户对账门户，只读）
-->
<template>
  <view class="page">
    <u-navbar title="发票详情" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <StatusBlock :state="pageState" :message="errorMsg" empty-text="发票不存在或无权查看" @retry="load">
      <view v-if="inv" class="detail-body">
        <!-- 发票头：号、状态 -->
        <view class="card head-card">
          <view class="head-top">
            <view class="inv-no">{{ inv.invoiceNo || ('发票#' + inv.id) }}</view>
            <u-tag :text="statusMeta.text" :type="statusMeta.type" :plain="false" />
          </view>
          <view class="amount-main">
            <text class="t-aux">开票金额</text>
            <text class="t-display amount-num" :class="{ 'is-red': inv.invoiceKind === 2 }">¥{{ money(inv.amount) }}</text>
          </view>
          <view class="hint t-tip">发票由财务开具后同步，信息有误请联系客服</view>
        </view>

        <!-- 明细行：全部只读，红冲/作废原因按长文本换行展示 -->
        <view class="card info-card">
          <view class="info-row">
            <text class="t-aux">票种</text>
            <text class="t-body">{{ typeLabel }}<template v-if="inv.invoiceKind === 2"> · 红字发票</template></text>
          </view>
          <view class="info-row">
            <text class="t-aux">关联账单</text>
            <text class="t-body link" @click="goBill">{{ billText }}</text>
          </view>
          <view v-if="inv.taxNo" class="info-row">
            <text class="t-aux">客户税号</text>
            <text class="t-body">{{ inv.taxNo }}</text>
          </view>
          <view v-if="inv.mailAddress" class="info-row">
            <text class="t-aux">接收邮箱</text>
            <text class="t-body">{{ inv.mailAddress }}</text>
          </view>
          <view v-if="inv.invoiceTime" class="info-row">
            <text class="t-aux">开具时间</text>
            <text class="t-body">{{ fmtTime(inv.invoiceTime) }}</text>
          </view>
          <view class="info-row last">
            <text class="t-aux">申请时间</text>
            <text class="t-body">{{ fmtTime(inv.createTime) }}</text>
          </view>
          <view v-if="inv.status === 5 && inv.voidReason" class="reason-block">
            <text class="t-aux">作废原因</text>
            <text class="t-body reason-text">{{ inv.voidReason }}</text>
          </view>
          <view v-if="inv.invoiceKind === 2 && inv.redReason" class="reason-block is-warn">
            <text class="t-aux">红冲原因</text>
            <text class="t-body reason-text">{{ inv.redReason }}</text>
          </view>
        </view>
      </view>
    </StatusBlock>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { detail } from '../../../common/api/invoice.js';
import { useUserStore } from '../../../stores/user.js';
import { createInFlight, requestSafe, RequestState } from '../../../common/request/safe.js';
import StatusBlock from '../../../components/StatusBlock.vue';

const userStore = useUserStore();
const invoiceId = ref('');
const inv = ref(null);
const loading = ref(false);
const error = ref(false);
const errorMsg = ref('');
const inFlight = createInFlight();

// 与后端 Invoice 常量一致
const STATUS_META = {
  1: { text: '待申请', type: 'warning' },
  2: { text: '已申请', type: 'primary' },
  3: { text: '已开具', type: 'success' },
  4: { text: '已邮寄', type: 'success' },
  5: { text: '已作废', type: 'info' },
  6: { text: '已红冲', type: 'error' },
};
const statusMeta = computed(() => STATUS_META[(inv.value && inv.value.status)] || { text: '未知', type: 'info' });
const typeLabel = computed(() => (Number(inv.value && inv.value.type) === 2 ? '增值税专票' : '增值税普票'));
const billText = computed(() => (inv.value && inv.value.billId ? ('账单#' + inv.value.billId) : '-'));

const pageState = computed(() =>
  loading.value && !inv.value ? 'loading'
    : error.value ? 'fail'
      : !inv.value ? 'empty' : 'success'
);

const money = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n.toFixed(2) : '-';
};
const fmtTime = (v) => (v ? String(v).replace('T', ' ').slice(0, 16) : '-');

const load = async () => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/customer/login/index' });
    return;
  }
  loading.value = true;
  error.value = false;
  errorMsg.value = '';
  const result = await inFlight('invoice-detail', () =>
    requestSafe(detail(invoiceId.value), { fallback: '发票加载失败，请检查网络后重试' })
  );
  if (result.state === RequestState.FAIL) {
    error.value = true;
    errorMsg.value = result.message;
  } else {
    // 归属校验在服务端完成：越权返回 403 文案，走 fail 态展示
    inv.value = result.data || null;
  }
  loading.value = false;
};

const goBill = () => {
  if (!inv.value || !inv.value.billId) return;
  uni.navigateTo({ url: `/pages/customer/statement/detail?id=${inv.value.billId}` });
};

onLoad((query) => {
  invoiceId.value = query && query.id ? query.id : '';
  if (!invoiceId.value) {
    error.value = true;
    errorMsg.value = '缺少发票参数';
    return;
  }
  load();
});
</script>

<style lang="scss" scoped>
.detail-body {
  padding: 0;
}
.head-card {
  padding: var(--s-4);
}
.head-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.inv-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.head-top .u-tag { flex-shrink: 0; }
.amount-main {
  margin-top: var(--s-4);
  padding-top: var(--s-4);
  border-top: 1rpx solid var(--c-border);
  display: flex;
  flex-direction: column;
}
.amount-num {
  margin-top: var(--s-2);
  font-variant-numeric: tabular-nums;
}
/* 红字发票金额为负，用危险色明示，避免与正常蓝票混淆 */
.amount-num.is-red {
  color: var(--c-error);
}
.hint {
  margin-top: var(--s-3);
}

.info-card {
  padding: var(--s-4);
}
.info-row {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--s-3);
  padding: var(--s-2) 0;
}
.info-row.last {
  padding-bottom: 0;
}
.link {
  color: var(--c-primary);
}
.reason-block {
  margin-top: var(--s-3);
  padding: var(--s-3);
  background: var(--c-fill-1);
  border-radius: var(--r-md);
  display: flex;
  flex-direction: column;
}
.reason-block.is-warn {
  background: var(--c-warning-light);
}
.reason-text {
  margin-top: var(--s-2);
  word-break: break-all;
}
</style>
