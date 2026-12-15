<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />
    <view class="card">
      <view class="order-no">运单号：{{ orderNumber }}</view>
      <u-gap height="16"></u-gap>
      <u-form :model="form" ref="uForm">
        <u-form-item label="身份证号" borderBottom>
          <u--input v-model="form.code" placeholder="请输入收件人身份证号" maxlength="18" clearable />
        </u-form-item>
      </u-form>
    </view>

    <!-- 核验结果：仅回显通过/不通过，不展示/缓存身份证号 -->
    <view class="card result-card" v-if="verified">
      <u-icon
        :name="pass ? 'checkmark-circle' : 'close-circle'"
        :color="pass ? 'var(--c-success)' : 'var(--c-error)'"
        size="48"
      ></u-icon>
      <text class="result-text" :class="pass ? 'pass' : 'fail'">
        {{ pass ? '核验通过' : '核验不通过' }}
      </text>
    </view>

    <ActionBar>
      <u-button
        type="primary"
        text="核验"
        shape="circle"
        :loading="loading"
        @click="onVerify"
      ></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
// 身份证核验：接 orderNumber，输入身份证号 code，调 verifyIdCard，仅回显通过/不通过
// 红线：禁止本地缓存或日志打印身份证号，故不输出、不存储原始身份证号
import { ref, reactive } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import { verifyIdCard } from '@/common/api/courier'
import { onLoad } from '@dcloudio/uni-app'

const orderNumber = ref('')
const loading = ref(false)
const verified = ref(false)
const pass = ref(false)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')
const form = reactive({ code: '' })

onLoad((options: any) => {
  orderNumber.value = options?.orderNumber || ''
})

async function onVerify() {
  if (!orderNumber.value || !form.code) {
    uni.showToast({ title: '请填写运单号与身份证号', icon: 'none' })
    return
  }
  if (loading.value) return
  loading.value = true
  try {
    const res = await verifyIdCard({ orderNumber: orderNumber.value, code: form.code })
    // 仅根据返回判定通过与否，不记录身份证号原文
    pass.value = !!(res && (res.pass || res.success || res.verified))
    verified.value = true
    errorMsg.value = ''
  } catch (e) {
    // 服务错误不得伪装成「核验不通过」业务结论；仅给内联错误，由 ErrorBar 承载
    errorMsg.value = '核验服务异常，请稍后重试'
    verified.value = false
  } finally {
    loading.value = false
  }
}
</script>

<style lang="scss" scoped>
.order-no {
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
}
.result-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--s-8) var(--s-4);
}
.result-text {
  font-size: var(--f-sub);
  margin-top: var(--s-2);
  font-weight: var(--fw-semibold);
}
.result-text.pass {
  color: var(--c-success);
}
.result-text.fail {
  color: var(--c-error);
}
</style>
