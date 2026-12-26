<template>
  <view class="page">
    <u-navbar
      title="工单详情"
      :auto-back="true"
      :borderBottom="false"
      bgColor="var(--c-surface)"
      title-color="var(--c-text-1)"
      left-icon-color="var(--c-text-1)"
      placeholder
    />

    <!-- 三态统一走 StatusBlock：加载骨架 / 失败重试 / 不存在空态，避免 u-empty 内置 network 插图缺失时把模式名渲染成大字 -->
    <StatusBlock
      :state="pageState"
      :message="errorMsg"
      empty-text="工单不存在或无权查看"
      @retry="load"
    >
      <view v-if="detail" class="card">
        <view class="card-title">处理进度</view>
        <view class="info-row">
          <text class="info-label">当前状态</text>
          <u-tag
            :text="complaintStatusText(detail.status)"
            :type="complaintStatusTagType(detail.status)"
            size="mini"
            plain
          />
        </view>
        <u-line></u-line>
        <view class="info-row">
          <text class="info-label">工单号</text>
          <text class="info-value">{{ detail.orderNo || '—' }}</text>
        </view>
        <u-line></u-line>
        <view class="info-row">
          <text class="info-label">投诉类型</text>
          <text class="info-value">{{ complaintTypeLabel(detail.reasonType || detail.type) || '—' }}</text>
        </view>
        <u-line></u-line>
        <view class="info-row">
          <text class="info-label">提交时间</text>
          <text class="info-value">{{ detail.createTime || '—' }}</text>
        </view>
        <u-line></u-line>
        <view class="info-row">
          <text class="info-label">解决时间</text>
          <text class="info-value">{{ detail.resolveTime || '—' }}</text>
        </view>

        <view class="card-title section-gap">诉求内容</view>
        <text class="info-title">{{ detail.title || '—' }}</text>
        <text class="info-desc">{{ detail.description || '—' }}</text>

        <template v-if="detail.faultDetail">
          <view class="card-title section-gap">定责明细</view>
          <text class="info-desc">{{ detail.faultDetail }}</text>
        </template>
        <template v-if="detail.handleResult">
          <view class="card-title section-gap">处理结论</view>
          <text class="info-desc">{{ detail.handleResult }}</text>
        </template>
        <template v-if="detail.rejectReason">
          <view class="card-title section-gap">驳回原因</view>
          <text class="info-desc">{{ detail.rejectReason }}</text>
        </template>
        <template v-if="detail.closeRemark">
          <view class="card-title section-gap">关闭备注</view>
          <text class="info-desc">{{ detail.closeRemark }}</text>
        </template>
      </view>
    </StatusBlock>
  </view>
</template>

<script setup>
import { ref, computed } from 'vue'
import { onLoad } from '@dcloudio/uni-app'
import StatusBlock from '../../../components/StatusBlock.vue'
import {
  complaintDetail,
  complaintTypeLabel,
  complaintStatusText,
  complaintStatusTagType,
} from '@/common/api/complaint.js'

/** 客户端工单详情（C19，《86》§SPEC-7 G-4）：仅展示本人发起工单的处理进度与结论。 */
const detailId = ref('')
const detail = ref(null)
const loading = ref(false)
const loadError = ref(false)
const errorMsg = ref('')

const pageState = computed(() =>
  loading.value && !detail.value ? 'loading'
    : loadError.value ? 'fail'
      : !detail.value ? 'empty'
        : 'success'
)

async function load() {
  // 缺参直接给可诊断文案，不发无意义请求（与对账单详情口径一致）
  if (!detailId.value) {
    loadError.value = true
    errorMsg.value = '缺少工单参数'
    return
  }
  loading.value = true
  loadError.value = false
  errorMsg.value = ''
  try {
    const res = await complaintDetail(detailId.value)
    const data = (res && (res.data || res)) || null
    // 后端对不存在/无权 id 可能返回空对象：没有主键或工单号就按「不存在」处理，
    // 避免渲染一整页全是「—」且状态被兜底成「处理中」的空壳详情
    detail.value = data && (data.id || data.orderNo) ? data : null
  } catch (e) {
    loadError.value = true
    errorMsg.value = '工单加载失败，请稍后重试'
    detail.value = null
  } finally {
    loading.value = false
  }
}

onLoad((options) => {
  detailId.value = options && options.id ? options.id : ''
  load()
})
</script>

<style lang="scss" scoped>
.card-title {
  font-size: var(--f-body);
  font-weight: var(--fw-medium);
  color: var(--c-text-1);
  margin-bottom: var(--s-2);
}

.section-gap {
  margin-top: var(--s-4);
}

.info-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: var(--s-2) 0;
}

.info-label {
  font-size: var(--f-body);
  color: var(--c-text-3);
}

.info-value {
  font-size: var(--f-body);
  color: var(--c-text-1);
}

.info-title {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-body);
  font-weight: var(--fw-medium);
  color: var(--c-text-1);
}

.info-desc {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  line-height: 1.6;
  color: var(--c-text-3);
}
</style>
