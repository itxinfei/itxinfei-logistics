<template>
  <view class="page">
    <u-navbar
      title="电子面单"
      :auto-back="true"
      :borderBottom="false"
      bgColor="var(--c-surface)"
      title-color="var(--c-text-1)"
      left-icon-color="var(--c-text-1)"
      placeholder
    />

    <!-- 三态统一走 StatusBlock：加载骨架 / 失败重试 / 无面单空态 -->
    <StatusBlock
      :state="pageState"
      :message="errorMsg"
      empty-text="暂无电子面单"
      @retry="load"
    >
      <template v-if="record">
        <view class="card">
          <view class="info-row">
            <text class="info-label">订单号</text>
            <text class="info-value">{{ record.orderNo || '—' }}</text>
          </view>
          <view class="info-row">
            <text class="info-label">打印状态</text>
            <u-tag
              :text="waybillStatusText(record.status)"
              :type="waybillStatusTagType(record.status)"
              size="mini"
              plain
            />
          </view>
          <view class="info-row">
            <text class="info-label">已打印</text>
            <text class="info-value">{{ printCountText }}</text>
          </view>
        </view>

        <!-- H5：iframe 承载面单 HTML，模板自带 @page/字体样式，且不污染客户端全局样式 -->
        <!-- #ifdef H5 -->
        <view class="card sheet">
          <iframe
            v-if="record.htmlContent"
            class="sheet-frame"
            :srcdoc="record.htmlContent"
            title="电子面单"
          ></iframe>
          <text v-else class="info-desc">该记录暂无可预览的面单内容，请稍后刷新或联系发货方。</text>
        </view>
        <!-- #endif -->
        <!-- 非 H5：面单版面含打印专用 CSS（毫米尺寸），客户端内不保证还原，给明确指引 -->
        <!-- #ifndef H5 -->
        <view class="card">
          <text class="info-desc">
            当前客户端不直接渲染面单版面。可在浏览器打开本页面查看，或请发货方提供 PDF 文件。
          </text>
        </view>
        <!-- #endif -->

        <view class="tip">
          <text class="tip-text">面单内容按合规要求脱敏展示（姓名 / 电话 / 地址），仅用于核对与留存。</text>
        </view>
      </template>
    </StatusBlock>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import StatusBlock from '../../../components/StatusBlock.vue'
import {
  waybillDetail,
  waybillStatusText,
  waybillStatusTagType,
} from '@/common/api/waybill.js'

/** 客户端电子面单（A-5 WD-04）：只读查看本人订单的脱敏面单，不提供打印入口。 */
const orderId = ref('')
const record = ref(null)
const loading = ref(true)
const loadError = ref(false)
const errorMsg = ref('')

const pageState = computed(() =>
  loading.value && !record.value ? 'loading'
    : loadError.value ? 'fail'
      : !record.value ? 'empty'
        : 'success'
)

const printCountText = computed(() => {
  const c = record.value && record.value.printCount
  return c ? `${c} 次` : '尚未打印'
})

async function load() {
  if (!orderId.value) {
    loading.value = false
    loadError.value = true
    errorMsg.value = '缺少订单参数'
    return
  }
  loading.value = true
  loadError.value = false
  errorMsg.value = ''
  try {
    const data = await waybillDetail(orderId.value)
    // 后端对无面单返回 null；空对象也按「暂无」处理，避免渲染一整页全是「—」的空壳
    record.value = data && (data.id || data.orderNo) ? data : null
  } catch (e) {
    loadError.value = true
    errorMsg.value = (e && e.msg) || '面单加载失败，请稍后重试'
    record.value = null
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  orderId.value = String((options && options.orderId) || '')
  load()
})
</script>

<style lang="scss" scoped>
.sheet {
  padding: var(--s-2);
}

/* 热敏面单为毫米尺寸版面，给足高度并按纸张比例呈现 */
.sheet-frame {
  display: block;
  width: 100%;
  height: var(--sz-480);
  border: 0;
}

.tip {
  padding: var(--s-3) 0;
}

.tip-text {
  font-size: var(--f-tip);
  line-height: 1.6;
  color: var(--c-text-3);
}
</style>
