<!--
  作者：心飞为你飞
  主页：https://gitee.com/itxinfei
  仓库：https://gitee.com/itxinfei/itxinfei-logistics.git
  描述：对账单详情页（FEAT-014）
-->
<template>
  <view class="page">
    <u-navbar title="对账单详情" :borderBottom="false" bgColor="var(--c-surface)" title-color="var(--c-text-1)" placeholder />

    <StatusBlock :state="pageState" :message="errorMsg" empty-text="对账单不存在或无权查看" @retry="load">
      <view v-if="bill" class="detail-body">
        <!-- 账单头：号、状态、账期、到期日 -->
        <view class="card head-card">
          <view class="head-top">
            <view class="bill-no">{{ bill.billNo || ('账单#' + bill.id) }}</view>
            <u-tag :text="statusMeta.text" :type="statusMeta.type" :plain="false" />
          </view>
          <view class="head-rows">
            <view class="head-row">
              <text class="t-aux">账期</text>
              <text class="t-body">{{ fmtDate(bill.periodStart) }} ~ {{ fmtDate(bill.periodEnd) }}</text>
            </view>
            <view class="head-row">
              <text class="t-aux">付款到期日</text>
              <text class="t-body">{{ fmtDate(bill.dueDate) }}</text>
            </view>
            <view class="head-row">
              <text class="t-aux">结算单数</text>
              <text class="t-body">{{ bill.orderCount ?? '-' }} 笔</text>
            </view>
          </view>
        </view>

        <!-- 应收金额与四个分项：口径 = 基础运费 + 取件 + 派送 + 增值/其他（FEAT-014） -->
        <view class="card amount-card">
          <view class="amount-main">
            <text class="t-aux">应收合计</text>
            <text class="t-display amount-num">¥{{ money(bill.totalAmount) }}</text>
          </view>
          <view class="item-rows">
            <view class="item-row">
              <text class="t-aux">基础运费</text>
              <text class="t-body num">¥{{ money(bill.freightAmount) }}</text>
            </view>
            <view class="item-row">
              <text class="t-aux">取件费</text>
              <text class="t-body num">¥{{ money(bill.pickupAmount) }}</text>
            </view>
            <view class="item-row">
              <text class="t-aux">派送费</text>
              <text class="t-body num">¥{{ money(bill.deliveryAmount) }}</text>
            </view>
            <view class="item-row last">
              <text class="t-aux">增值/其他</text>
              <text class="t-body num">¥{{ money(bill.valueAddedAmount) }}</text>
            </view>
          </view>
        </view>

        <!-- 发票服务（批 2.2）：开票金额以本账单应收合计为准；同账单已有未作废发票时后端幂等拒绝 -->
        <view class="card inv-card">
          <view class="inv-head">
            <text class="t-sub">开具发票</text>
            <u-icon name="file-text" color="var(--c-primary)" size="20" />
          </view>
          <text class="t-tip inv-tip">开票金额 ¥{{ money(bill.totalAmount) }}，财务开具后可在「我的发票」查看进度</text>
          <u-button type="primary" plain text="申请开票" shape="circle" class="inv-btn" :loading="applying" @click="openApply" />
        </view>

        <!-- 差异提示：出账后附加费被补录/调整时出现，只展示不自动改账单 -->
        <view v-if="surchargeChanged" class="card diff-card">
          <view class="diff-title">
            <u-icon name="info-circle-fill" color="var(--c-warning)" size="18" />
            <text class="t-sub">金额存在差异，正在核对</text>
          </view>
          <view class="diff-rows">
            <view class="diff-row">
              <text class="t-aux">账单快照附加费</text>
              <text class="t-body num">¥{{ money(surchargeSnapshot) }}</text>
            </view>
            <view class="diff-row">
              <text class="t-aux">当前附加费</text>
              <text class="t-body num">¥{{ money(surchargeCurrent) }}</text>
            </view>
            <view class="diff-row">
              <text class="t-aux">差额</text>
              <text class="t-body num">¥{{ money(diff) }}</text>
            </view>
            <view v-if="bill.diffReason" class="diff-reason">
              <text class="t-tip">差异原因：{{ bill.diffReason }}{{ bill.diffNote ? '（' + bill.diffNote + '）' : '' }}</text>
            </view>
          </view>
        </view>

        <!-- 争议原因：处于争议中时向客户明示 -->
        <view v-if="bill.status === 4 && bill.disputeReason" class="card dispute-card">
          <text class="t-sub">争议说明</text>
          <text class="t-body dispute-text">{{ bill.disputeReason }}</text>
        </view>

        <!-- 结算单明细：账单不建明细表，明细即归集的结算单（《79》卡 D） -->
        <view class="card settle-card">
          <view class="settle-title t-sub">结算单明细</view>
          <view v-for="s in settlements" :key="s.id" class="settle-row">
            <view class="settle-head">
              <view class="settle-no">{{ s.settlementNo || ('结算单#' + s.id) }}</view>
              <u-tag :text="settleStatusLabel(s.status)" :type="settleStatusType(s.status)" plain />
            </view>
            <view class="settle-meta t-tip">
              订单 {{ s.orderId ?? '-' }} · {{ fmtDate(s.periodStart) }} ~ {{ fmtDate(s.periodEnd) }}
            </view>
            <view class="settle-amount num">¥{{ money(s.receivableAmount) }}</view>
          </view>
          <view v-if="!settlements || !settlements.length" class="settle-empty t-tip">本账单暂无归集结算单</view>
        </view>
      </view>
    </StatusBlock>

    <!-- 底部操作栏：全站唯一底部固定层，热区与安全区由全局 .action-bar 承载 -->
    <ActionBar v-if="bill">
      <u-button
        v-if="bill.status === 0"
        type="primary"
        text="确认对账单"
        shape="circle"
        :loading="acting"
        @click="onConfirm"
      />
      <u-button
        v-if="bill.status === 0 || bill.status === 1"
        plain
        text="提出异议"
        shape="circle"
        :disabled="acting"
        @click="onObjection"
      />
      <u-button plain text="导出对账单" shape="circle" :loading="exporting" @click="onExport" />
    </ActionBar>

    <!-- 导出预览：行结构为「账单头 + 每张结算单」，差异行带原因标记 -->
    <view v-if="exportOpen" class="overlay" @click="closeExport">
      <view class="sheet" @click.stop>
        <view class="sheet-head">
          <text class="t-sub">对账单预览</text>
          <u-icon name="close" color="var(--c-text-3)" size="20" @click="closeExport" />
        </view>
        <scroll-view scroll-y class="sheet-body">
          <view v-for="(row, i) in exportRowsList" :key="i" class="exp-card">
            <view class="exp-head">
              <u-tag :text="row['行类型'] === '账单头' ? '账单头' : '结算单'" :type="row['行类型'] === '账单头' ? 'primary' : 'info'" plain size="mini" />
              <text class="t-tip exp-no">{{ row['账单号'] || '-' }}</text>
            </view>
            <view v-for="col in EXPORT_COLUMNS.filter((c) => c !== '行类型' && c !== '账单号')" :key="col" class="exp-row">
              <text class="t-tip exp-col">{{ col }}</text>
              <text class="t-body exp-val">{{ row[col] === '' || row[col] == null ? '-' : row[col] }}</text>
            </view>
          </view>
          <view v-if="!exportRowsList.length" class="settle-empty t-tip">没有可导出的行</view>
        </scroll-view>
      </view>
    </view>

    <!-- 申请开票浮层：票种 chips + 税号/邮箱；提交先经账单归属校验（BFF），防拿他人账单开票 -->
    <view v-if="applyOpen" class="overlay" @click="closeApply">
      <view class="sheet" @click.stop>
        <view class="sheet-head">
          <text class="t-sub">申请开票</text>
          <u-icon name="close" color="var(--c-text-3)" size="20" @click="closeApply" />
        </view>
        <view class="sheet-body">
          <!-- 表单必须落在 u-form 内（R9 卡口）；校验沿用提交前手写判断，errorType=none 避免组件重复提示 -->
          <u-form :model="applyForm" :rules="{}" errorType="none">
            <view class="field-label t-aux">票种</view>
            <view class="type-row">
              <view
                v-for="t in TYPE_TABS"
                :key="t.value"
                class="type-chip"
                :class="{ 'is-on': applyForm.type === t.value }"
                @click="applyForm.type = t.value"
              >{{ t.label }}</view>
            </view>
            <u-form-item label="客户税号" prop="taxNo" borderBottom>
              <u-input v-model="applyForm.taxNo" placeholder="纳税人识别号（专票建议填写）" border="none" :maxlength="30" />
            </u-form-item>
            <u-form-item label="接收邮箱" prop="mailAddress" :borderBottom="false">
              <u-input v-model="applyForm.mailAddress" placeholder="用于接收电子发票（选填）" border="none" :maxlength="60" />
            </u-form-item>
          </u-form>
        </view>
        <view class="sheet-foot">
          <u-button type="primary" text="提交申请" shape="circle" :loading="applying" @click="onApply" />
        </view>
      </view>
    </view>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import { detail, confirm as confirmBill, objection, exportRows } from '../../../common/api/statement.js';
import { apply as applyInvoice } from '../../../common/api/invoice.js';
import { useUserStore } from '../../../stores/user.js';
import { createInFlight, requestSafe, RequestState } from '../../../common/request/safe.js';
import StatusBlock from '../../../components/StatusBlock.vue';
import ActionBar from '../../../components/ActionBar.vue';

const userStore = useUserStore();
const billId = ref('');
const bill = ref(null);
const settlements = ref([]);
const diff = ref(null);
const surchargeSnapshot = ref(null);
const surchargeCurrent = ref(null);
const surchargeChanged = ref(false);
const loading = ref(false);
const error = ref(false);
const errorMsg = ref('');
const acting = ref(false);
const exporting = ref(false);
const exportOpen = ref(false);
const exportRowsList = ref([]);
// 申请开票（批 2.2）：票种口径与 Invoice.TYPE_* 一致（1普票 2专票）
const TYPE_TABS = [
  { value: 1, label: '增值税普票' },
  { value: 2, label: '增值税专票' },
];
const applyOpen = ref(false);
const applying = ref(false);
const applyForm = ref({ type: 1, taxNo: '', mailAddress: '' });
const inFlight = createInFlight();

// 与后端 StatementController#export 的列白名单保持一致，顺序即导出顺序
const EXPORT_COLUMNS = [
  '行类型', '账单号', '结算单号', '订单id', '账期起', '账期止',
  '基础运费(元)', '取件费(元)', '派送费(元)', '增值/其他(元)', '应收合计(元)',
  '状态', '差异(元)', '差异原因', '差异说明',
];

const STATUS_META = {
  0: { text: '待确认', type: 'warning' },
  1: { text: '已确认', type: 'primary' },
  2: { text: '已核销', type: 'success' },
  4: { text: '争议中', type: 'error' },
};
const SETTLE_STATUS = {
  0: { text: '待对账', type: 'warning' },
  1: { text: '已对账', type: 'primary' },
  2: { text: '已结算', type: 'success' },
};

const statusMeta = computed(() => STATUS_META[bill.value && bill.value.status] || { text: '未知', type: 'info' });
const settleStatusLabel = (s) => (SETTLE_STATUS[s] || { text: '未知' }).text;
const settleStatusType = (s) => (SETTLE_STATUS[s] || { type: 'info' }).type;

const pageState = computed(() =>
  loading.value && !bill.value ? 'loading'
    : error.value ? 'fail'
      : !bill.value ? 'empty' : 'success'
);

// 金额展示统一两位小数；缺失显示 '-'，不把缺数伪装成 0.00
const money = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n.toFixed(2) : '-';
};
const fmtDate = (v) => (v ? String(v).slice(0, 10) : '-');

const load = async () => {
  if (!userStore.isLogin) {
    uni.reLaunch({ url: '/pages/customer/login/index' });
    return;
  }
  loading.value = true;
  error.value = false;
  errorMsg.value = '';
  const result = await inFlight('statement-detail', () =>
    requestSafe(detail(billId.value), { fallback: '对账单加载失败，请检查网络后重试' })
  );
  if (result.state === RequestState.FAIL) {
    error.value = true;
    errorMsg.value = result.message;
  } else {
    // 详情返回体即 reconcile VO：{ bill, settlements, 分项, diff... }
    bill.value = (result.data && result.data.bill) || null;
    settlements.value = (result.data && result.data.settlements) || [];
    diff.value = result.data ? result.data.diff : null;
    surchargeSnapshot.value = result.data ? result.data.surchargeSnapshot : null;
    surchargeCurrent.value = result.data ? result.data.surchargeCurrent : null;
    surchargeChanged.value = !!(result.data && result.data.surchargeChanged);
  }
  loading.value = false;
};

const onConfirm = () => {
  uni.showModal({
    title: '确认对账单',
    content: `确认后账单状态变为已确认，应收合计 ¥${money(bill.value && bill.value.totalAmount)}。`,
    confirmText: '确认',
    cancelText: '再想想',
    success: async (res) => {
      if (!res.confirm) return;
      acting.value = true;
      try {
        await confirmBill(billId.value);
        uni.showToast({ title: '已确认对账单', icon: 'none' });
        await load();
      } catch (e) {
        // guard-allow R1: 失败文案已由请求层（request 封装）统一 toast，这里不重复提示
      } finally {
        acting.value = false;
      }
    },
  });
};

// 异议原因必填：用原生可输入弹窗承接，避免再引一套输入弹层
const onObjection = () => {
  uni.showModal({
    title: '提出异议',
    editable: true,
    placeholderText: '请填写异议原因（必填）',
    confirmText: '提交',
    cancelText: '取消',
    success: async (res) => {
      if (!res.confirm) return;
      const reason = (res.content || '').trim();
      if (!reason) {
        uni.showToast({ title: '请填写异议原因', icon: 'none' });
        return;
      }
      acting.value = true;
      try {
        await objection(billId.value, reason);
        uni.showToast({ title: '异议已提交，等待财务核对', icon: 'none' });
        await load();
      } catch (e) {
        // guard-allow R1: 失败文案已由请求层（request 封装）统一 toast，这里不重复提示
      } finally {
        acting.value = false;
      }
    },
  });
};

const onExport = async () => {
  exporting.value = true;
  try {
    const rows = await exportRows(billId.value);
    exportRowsList.value = Array.isArray(rows) ? rows : [];
    exportOpen.value = true;
  } catch (e) {
    // guard-allow R1: 失败文案已由请求层（request 封装）统一 toast，这里不重复提示
  } finally {
    exporting.value = false;
  }
};
const closeExport = () => {
  exportOpen.value = false;
};

// 开票表单每次打开重置，避免上次税号/邮箱残留串单
const openApply = () => {
  applyForm.value = { type: 1, taxNo: '', mailAddress: '' };
  applyOpen.value = true;
};
const closeApply = () => {
  if (applying.value) return;
  applyOpen.value = false;
};
const onApply = async () => {
  const mail = (applyForm.value.mailAddress || '').trim();
  // 邮箱选填，但填了就必须像邮箱（后端不校验格式，这里先拦一道）
  if (mail && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(mail)) {
    uni.showToast({ title: '请填写正确的接收邮箱', icon: 'none' });
    return;
  }
  applying.value = true;
  try {
    await applyInvoice({
      billId: billId.value,
      type: applyForm.value.type,
      taxNo: (applyForm.value.taxNo || '').trim() || undefined,
      mailAddress: mail || undefined,
    });
    applyOpen.value = false;
    uni.showToast({ title: '开票申请已提交', icon: 'none' });
    // 引导到「我的发票」看进度（新单状态=待申请）；延迟避开 toast 与跳转动画重叠
    setTimeout(() => {
      uni.navigateTo({ url: '/pages/customer/invoice/list' });
    }, 600);
  } catch (e) {
    // guard-allow R1: 失败文案已由请求层（request 封装）统一 toast，这里不重复提示
  } finally {
    applying.value = false;
  }
};

onLoad((query) => {
  billId.value = query && query.id ? query.id : '';
  if (!billId.value) {
    error.value = true;
    errorMsg.value = '缺少账单参数';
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
.bill-no {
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
.head-rows {
  margin-top: var(--s-4);
  padding-top: var(--s-4);
  border-top: 1rpx solid var(--c-border);
}
.head-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-2) 0;
}

.amount-card {
  padding: var(--s-4);
}
.amount-main {
  display: flex;
  flex-direction: column;
}
.amount-num {
  margin-top: var(--s-2);
  font-variant-numeric: tabular-nums;
}
.item-rows {
  margin-top: var(--s-4);
  padding-top: var(--s-4);
  border-top: 1rpx solid var(--c-border);
}
.item-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-2) 0;
}
.item-row.last {
  padding-bottom: 0;
}
.num {
  font-variant-numeric: tabular-nums;
}

/* 发票服务卡：与相邻卡片同内边距，标题行右侧只用主色图标点缀，不铺底 */
.inv-card {
  padding: var(--s-4);
}
.inv-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.inv-tip {
  display: block;
  margin-top: var(--s-2);
}
.inv-btn { margin-top: var(--s-4); }

/* 差异卡：浅警示底，承载「正在核对」语义，不用品牌红铺底 */
.diff-card {
  padding: var(--s-4);
  background: var(--c-warning-light);
  border-color: var(--c-border);
}
.diff-title {
  display: flex;
  align-items: center;
  gap: var(--s-2);
}
.diff-rows {
  margin-top: var(--s-3);
}
.diff-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-2) 0;
}
.diff-reason {
  margin-top: var(--s-2);
}

.dispute-card {
  padding: var(--s-4);
  display: flex;
  flex-direction: column;
}
.dispute-text {
  margin-top: var(--s-2);
}

.settle-card {
  padding: var(--s-4);
}
.settle-title {
  margin-bottom: var(--s-3);
}
.settle-row {
  padding: var(--s-3) 0;
  border-bottom: 1rpx solid var(--c-border);
}
.settle-row:last-child { border-bottom: none; }
.settle-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.settle-no {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.settle-meta {
  margin-top: var(--s-2);
}
.settle-amount {
  margin-top: var(--s-2);
  text-align: right;
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.settle-empty {
  padding: var(--s-5) 0;
  text-align: center;
}

/* 导出预览浮层：自绘而非组件库弹层，圆角/阴影/遮罩全部走令牌 */
.overlay {
  position: fixed;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  z-index: var(--z-modal);
  background: var(--c-mask);
  display: flex;
  align-items: flex-end;
}
.sheet {
  width: 100%;
  max-height: var(--sz-840);
  background: var(--c-surface);
  border-radius: var(--r-lg) var(--r-lg) 0 0;
  box-shadow: var(--shadow-float);
  display: flex;
  flex-direction: column;
  padding-bottom: env(safe-area-inset-bottom);
}
.sheet-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-4);
  border-bottom: 1rpx solid var(--c-border);
}
.sheet-body {
  padding: var(--s-3) var(--s-4);
}
.exp-card {
  background: var(--c-fill-1);
  border-radius: var(--r-md);
  padding: var(--s-3);
  margin-bottom: var(--s-3);
}
.exp-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: var(--s-2);
}
.exp-row {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: var(--s-3);
  padding: var(--s-1) 0;
}
.exp-col {
  flex-shrink: 0;
}
.exp-val {
  text-align: right;
  word-break: break-all;
}

/* 开票浮层：字段标签、票种 chips（热区由内边距撑到 44px 以上）、底部提交安全区 */
.field-label {
  margin-top: var(--s-4);
}
.sheet-body .field-label:first-child { margin-top: 0; }
.type-row {
  display: flex;
  gap: var(--s-3);
  margin-top: var(--s-2);
}
.type-chip {
  padding: var(--s-3) var(--s-5);
  border-radius: var(--r-full);
  border: 1rpx solid var(--c-border);
  font-size: var(--f-body);
  color: var(--c-text-2);
}
.type-chip.is-on {
  color: var(--c-primary);
  border-color: var(--c-primary);
  background: var(--c-primary-light);
}
.sheet-foot {
  padding: var(--s-4);
  padding-bottom: calc(var(--s-4) + env(safe-area-inset-bottom));
  border-top: 1rpx solid var(--c-border);
}
</style>
