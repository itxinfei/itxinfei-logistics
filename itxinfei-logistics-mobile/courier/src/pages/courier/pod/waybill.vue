<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />

    <!-- 加载态 -->
    <view v-if="loading" class="state-box">
      <text class="state-text">面单加载中…</text>
    </view>

    <!-- 空态：订单暂无面单（异步生成中 / 事件丢失） -->
    <view v-else-if="!record" class="state-box">
      <text class="state-title">暂无电子面单</text>
      <text class="state-text">该订单尚未生成面单，可能仍在异步生成中，请稍后重试；若持续缺失请联系调度在管理端补打。</text>
    </view>

    <template v-else>
      <view class="card meta-card">
        <view class="meta-row">
          <text class="meta-k">订单号</text>
          <text class="meta-v">{{ record.orderNo || '—' }}</text>
        </view>
        <view class="meta-row">
          <text class="meta-k">状态</text>
          <text class="meta-v">{{ statusText }}</text>
        </view>
        <view class="meta-row">
          <text class="meta-k">已打印</text>
          <text class="meta-v">{{ printCountText }}</text>
        </view>
      </view>

      <!-- H5：直接渲染面单 HTML（含 @page/字体样式，供浏览器打印） -->
      <!-- #ifdef H5 -->
      <view class="sheet">
        <div class="waybill-html" v-html="record.htmlContent"></div>
      </view>
      <!-- #endif -->
      <!-- 非 H5：面单版面含打印专用 CSS，客户端内不保证还原，引导走 PDF -->
      <!-- #ifndef H5 -->
      <view class="card">
        <text class="state-text">当前客户端不支持直接预览面单版面，点「打印面单」记录打印次数，或用管理端下载 PDF。</text>
      </view>
      <!-- #endif -->
    </template>

    <ActionBar v-if="record">
      <u-button type="primary" text="打印面单" shape="circle" :loading="printing" @click="onPrint"></u-button>
      <u-button plain text="完成" shape="circle" @click="onDone"></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
// 电子面单（A-5 /《104》）：签收成功后由 sign.vue 跳转进入，查看/打印本人面单
import { ref } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import { waybillDetail, waybillPrint } from '@/common/api/courier'

const orderId = ref('')
const loading = ref(true)
const printing = ref(false)
// 请求层已统一提示，页面只承载内联失败文案
const errorMsg = ref('')
const record = ref<any>(null)

const STATUS_TEXT: Record<number, string> = {
  0: '未打印',
  1: '已打印',
}
const statusText = () => STATUS_TEXT[Number(record.value?.status)] || '未知'
const printCountText = () =>
  record.value?.printCount ? record.value.printCount + ' 次' : '尚未打印'

onLoad((options: any) => {
  orderId.value = String(options?.orderId || '')
  if (!orderId.value) {
    loading.value = false
    errorMsg.value = '缺少订单ID，无法查询面单'
    return
  }
  load()
})

async function load() {
  loading.value = true
  errorMsg.value = ''
  try {
    // request 封装已解壳：直接拿到 data（无面单时为 null）
    record.value = await waybillDetail(orderId.value)
  } catch (e: any) {
    // 请求层已 toast，这里只保留内联文案，避免重复提示
    errorMsg.value = e?.message || '面单加载失败'
  } finally {
    loading.value = false
  }
}

async function onPrint() {
  if (printing.value) return
  printing.value = true
  try {
    const updated = await waybillPrint(orderId.value)
    if (updated) record.value = updated
    uni.showToast({ title: '已记录打印', icon: 'success' })
    // H5 直接调浏览器打印；其余端以「记录打印次数 + 管理端下载 PDF」兜底（MVP 不做蓝牙直连）
    // #ifdef H5
    window.print()
    // #endif
  } catch (e: any) {
    errorMsg.value = e?.message || '打印失败，请重试'
  } finally {
    printing.value = false
  }
}

function onDone() {
  uni.reLaunch({ url: '/pages/courier/task/list' })
}
</script>

<style lang="scss" scoped>
.state-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--s-3);
  padding: var(--s-8) var(--s-4);
  text-align: center;
}
.state-title {
  font-size: var(--f-body);
  font-weight: var(--fw-semibold);
  color: var(--c-text-1);
}
.state-text {
  font-size: var(--f-aux);
  color: var(--c-text-3);
  line-height: 1.6;
}
.meta-card {
  margin-bottom: var(--s-3);
}
.meta-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--s-3);
  min-height: var(--sz-88);
}
.meta-k {
  font-size: var(--f-sub);
  color: var(--c-text-3);
  flex-shrink: 0;
}
.meta-v {
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  text-align: right;
  word-break: break-all;
}
.sheet {
  background: var(--c-surface);
  border-radius: var(--r-md);
  overflow: hidden;
}
</style>
