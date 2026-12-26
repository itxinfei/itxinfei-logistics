<template>
  <view class="page">
    <u-navbar
      title="我的工单"
      :auto-back="true"
      :borderBottom="false"
      bgColor="var(--c-surface)"
      title-color="var(--c-text-1)"
      left-icon-color="var(--c-text-1)"
      placeholder
    />

    <view class="action-bar">
      <u-button type="error" text="提交新工单" shape="circle" size="small" @click="goCreate" />
    </view>

    <view v-if="loading && !complaints.length" class="loading-tip">
      <text>加载中…</text>
    </view>

    <!-- 网络/接口失败用统一 StatusBlock（u-empty 内置 network 插图在当前版本缺失，会把模式名渲染成大字） -->
    <StatusBlock
      v-else-if="loadError && !complaints.length"
      state="fail"
      message="工单加载失败，请稍后重试"
      @retry="load"
    />

    <view v-else-if="complaints.length" class="card">
      <view v-for="c in complaints" :key="c.id" class="complaint-item" @click="goDetail(c.id)">
        <view class="complaint-head">
          <text class="complaint-type">{{ complaintTypeLabel(c.reasonType || c.type) }}</text>
          <u-tag
            :text="complaintStatusText(c.status)"
            :type="complaintStatusTagType(c.status)"
            size="mini"
            plain
          />
        </view>
        <text class="complaint-title">{{ c.title }}</text>
        <text class="complaint-meta">工单号 {{ c.orderNo }} · {{ c.createTime || '—' }}</text>
        <text v-if="c.description" class="complaint-desc">{{ c.description }}</text>
        <text v-if="c.faultDetail" class="complaint-result">定责明细：{{ c.faultDetail }}</text>
        <text v-if="c.handleResult" class="complaint-result">处理结论：{{ c.handleResult }}</text>
        <text v-if="c.rejectReason" class="complaint-result">驳回原因：{{ c.rejectReason }}</text>
      </view>
    </view>

    <view v-else class="empty">
      <u-empty mode="order" text="还没有工单，遇到问题可提交工单" />
    </view>
  </view>
</template>

<script setup>
import { ref } from 'vue'
import { onShow } from '@dcloudio/uni-app'
import StatusBlock from '../../../components/StatusBlock.vue'
import {
  myComplaints,
  complaintTypeLabel,
  complaintStatusText,
  complaintStatusTagType,
} from '@/common/api/complaint.js'

/**
 * 我的工单（货主端 C19）。
 *
 * 只展示当前登录用户发起的工单与处理进度；受理/定责/关闭在后台完成。
 * onShow 刷新，保证发起工单后返回本页能看到最新记录。
 */

const complaints = ref([])
const loading = ref(false)
const loadError = ref(false)

async function load() {
  loading.value = true
  loadError.value = false
  try {
    const res = await myComplaints(1, 50)
    const data = res && (res.data || res)
    complaints.value = (data && data.records) || []
  } catch (e) {
    // 查询失败不能显示成「还没有工单」，否则用户会误以为工单丢了
    loadError.value = true
    complaints.value = []
  } finally {
    loading.value = false;
  }
}

function goCreate() {
  uni.navigateTo({ url: '/pages/customer/complaint/create' })
}

function goDetail(id) {
  uni.navigateTo({ url: `/pages/customer/complaint/detail?id=${id}` })
}

onShow(() => {
  load()
})
</script>

<style lang="scss" scoped>
.action-bar {
  padding: var(--s-2);
}

.loading-tip {
  padding: var(--s-5);
  text-align: center;
  font-size: var(--f-body);
  color: var(--c-text-4);
}

.complaint-item {
  padding: var(--s-2) 0;
  border-bottom: 1px solid var(--c-line);
}

.complaint-item:last-child {
  border-bottom: none;
}

.complaint-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.complaint-type {
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-medium);
}

.complaint-title {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-body);
  color: var(--c-text-1);
}

.complaint-meta {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  color: var(--c-text-4);
}

.complaint-desc,
.complaint-result {
  display: block;
  margin-top: var(--s-1);
  font-size: var(--f-tip);
  line-height: 1.6;
  color: var(--c-text-3);
}

.complaint-result {
  color: var(--c-text-1);
}

.empty {
  padding: var(--s-6) 0;
}
</style>
