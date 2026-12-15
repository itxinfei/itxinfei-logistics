<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />
    <view class="card">
      <u-form :model="form" ref="uForm">
        <u-form-item label="交接网点" borderBottom>
          <u--input v-model="form.agency" placeholder="请输入交接网点名称" clearable />
        </u-form-item>
        <u-form-item label="交接人" borderBottom>
          <u--input v-model="form.person" placeholder="请输入交接人（选填）" clearable />
        </u-form-item>
      </u-form>
      <view class="order-no">运单号：{{ tranOrderId }}</view>
    </view>

    <ActionBar>
      <u-button
        type="primary"
        text="确认交接"
        shape="circle"
        :loading="loading"
        @click="onConfirm"
      ></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
// 交接：接 tranOrderId，选填交接网点/交接人，确认调 handover
import { ref, reactive } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import { handover } from '@/common/api/courier'
import { onLoad } from '@dcloudio/uni-app'

const tranOrderId = ref('')
const loading = ref(false)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')
const form = reactive({ agency: '', person: '' })

onLoad((options: any) => {
  tranOrderId.value = options?.tranOrderId || ''
})

async function onConfirm() {
  if (!tranOrderId.value) {
    uni.showToast({ title: '缺少运单标识', icon: 'none' })
    return
  }
  if (loading.value) return
  loading.value = true
  try {
    // 交接网点为选填，前端仅透传备注，核心接口只认 tranOrderId
    await handover(tranOrderId.value)
    uni.showToast({ title: '交接成功', icon: 'success' })
    errorMsg.value = ''
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e) {
    errorMsg.value = '交接提交失败，请重试'
  } finally {
    loading.value = false
  }
}
</script>

<style lang="scss" scoped>
.order-no {
  display: block;
  font-size: var(--f-body);
  color: var(--c-text-1);
  margin-top: var(--s-3);
  font-weight: var(--fw-semibold);
}
</style>
