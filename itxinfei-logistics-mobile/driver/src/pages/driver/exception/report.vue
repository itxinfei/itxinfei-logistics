<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />
    <!-- 自动带定位（《70》§3.2③）：上报时附带当前位置，无需手填 -->
    <view class="card loc-card">
      <view class="loc-row">
        <u-icon name="map-fill" color="var(--c-primary)" size="16"></u-icon>
        <text class="loc-text">{{ locText }}</text>
        <text v-if="locState === 'fail'" class="loc-retry" @click="captureLocation">重新定位</text>
      </view>
    </view>

    <view v-if="orderNumber || tranOrderId" class="card">
      <view class="card-title">关联运单</view>
      <view class="order-no">{{ orderNumber || tranOrderId }}</view>
    </view>

    <view class="card">
      <view class="card-title">异常类型</view>
      <!-- 修改点：司机侧仅 4 类异常 -->
      <u-radio-group v-model="form.exceptionType" placement="column">
        <u-radio
          v-for="t in types"
          :key="t.value"
          :label="t.text"
          :name="t.value"
          activeColor="var(--c-primary)"
        ></u-radio>
      </u-radio-group>
    </view>

    <!-- 保留 u-form 容器（守卫 R9），但校验统一走 onSubmit 单一路径，不叠第二套规则 -->
    <u-form :model="form" errorType="none">
      <view class="card" id="field-remark">
        <view class="card-title">异常说明（必填）</view>
        <u--textarea
          v-model="form.remark"
          placeholder="请描述异常详情"
          height="120"
        ></u--textarea>
      </view>
    </u-form>

    <!-- 修改点：附件 >=1 张（与快递员端统一的手写照片格） -->
    <view class="card">
      <view class="card-title">现场照片（至少 1 张）</view>
      <view class="photo-list">
        <view class="photo-item" v-for="(p, idx) in photos" :key="idx">
          <image :src="p.url" class="photo-img" mode="aspectFill"></image>
          <u-icon
            name="close-circle"
            class="photo-del"
            size="24"
            color="var(--c-error)"
            aria-label="删除照片"
            @click="removePhoto(idx)"
          ></u-icon>
        </view>
        <view class="photo-add" @click="onChoosePhoto">
          <u-icon name="camera" size="44" color="var(--c-text-3)"></u-icon>
          <text class="photo-add-text">添加</text>
        </view>
      </view>
    </view>

    <ActionBar>
      <u-button
        type="primary"
        text="提交上报"
        shape="circle"
        :loading="submitting"
        @click="onSubmit"
      ></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
import { ref, reactive, computed } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import {
  exceptionReport,
  attachmentUpload,
} from '@/common/api/driver'
import { DRIVER_EXCEPTION_TYPES } from '@/common/constants'
import { onLoad } from '@dcloudio/uni-app'

const types = DRIVER_EXCEPTION_TYPES
const id = ref('')
const tranOrderId = ref('')
const orderNumber = ref('')
const transportTaskId = ref('')
const photos = ref<any[]>([]) // {url, id}
const submitting = ref(false)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')

const form = reactive<{ exceptionType: string; remark: string }>({
  exceptionType: '',
  remark: '',
})

// 自动定位：wgs84（与后端存库口径一致），失败不阻塞上报
const loc = ref<{ longitude?: number; latitude?: number }>({})
const locState = ref<'pending' | 'ok' | 'fail'>('pending')
const locText = computed(() => {
  if (locState.value === 'ok') {
    return `已定位：${loc.value.latitude?.toFixed(5)}, ${loc.value.longitude?.toFixed(5)}`
  }
  return locState.value === 'pending' ? '正在获取当前位置…' : '定位失败，将不带位置上报'
})
function captureLocation() {
  locState.value = 'pending'
  uni.getLocation({
    type: 'wgs84',
    success: (res) => {
      loc.value = { longitude: res.longitude, latitude: res.latitude }
      locState.value = 'ok'
    },
    fail: () => {
      locState.value = 'fail'
    },
  })
}

function onChoosePhoto() {
  uni.chooseImage({
    count: 6,
    sourceType: ['camera', 'album'],
    success: async (res) => {
      for (const filePath of res.tempFilePaths) {
        try {
          const att = await attachmentUpload(filePath, 'driver')
          const attId = att && (att.id || att.url) ? att.id || att.url : ''
          photos.value.push({ url: filePath, id: attId })
        } catch (e) {
          errorMsg.value = '照片上传失败，请重试'
        }
      }
    },
  })
}
function removePhoto(idx: number) {
  photos.value.splice(idx, 1)
}

async function onSubmit() {
  // 单一校验路径：类型 → 说明 → 照片，逐项提示并保持同一话术
  if (!form.exceptionType) {
    uni.showToast({ title: '请选择异常类型', icon: 'none' })
    return
  }
  if (!String(form.remark || '').trim()) {
    uni.showToast({ title: '请填写异常说明', icon: 'none' })
    return
  }
  if (photos.value.length < 1) {
    uni.showToast({ title: '请至少上传 1 张照片', icon: 'none' })
    return
  }
  submitting.value = true
  try {
    // 修改点：reporterId 由 token 取，前端不传；transportTaskId 可选
    await exceptionReport({
      exceptionType: form.exceptionType,
      attachmentIds: photos.value.map((p) => p.id).filter(Boolean),
      remark: form.remark,
      transportTaskId: transportTaskId.value || undefined,
      longitude: loc.value.longitude,
      latitude: loc.value.latitude,
    })
    uni.showToast({ title: '上报成功', icon: 'success' })
    errorMsg.value = ''
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e) {
    errorMsg.value = '异常上报失败，请重试'
  } finally {
    submitting.value = false
  }
}

onLoad((opt: any) => {
  id.value = opt.id || ''
  tranOrderId.value = opt.tranOrderId || ''
  orderNumber.value = opt.orderNumber || ''
  transportTaskId.value = opt.transportTaskId || ''
  captureLocation()
})
</script>

<style lang="scss" scoped>
.loc-card {
  padding: var(--s-3) var(--s-4);
}
.loc-row {
  display: flex;
  align-items: center;
  gap: var(--s-2);
}
.loc-text {
  flex: 1;
  font-size: var(--f-aux);
  color: var(--c-text-2);
}
/* 纯文字链也要满足 44px 触控热区 */
.loc-retry {
  display: inline-flex;
  align-items: center;
  min-height: var(--sz-88);
  padding: 0 var(--s-3);
  font-size: var(--f-tip);
  color: var(--c-primary);
}
.card-title {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-3);
}
.order-no {
  font-size: var(--f-body);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  word-break: break-all;
}
.photo-list {
  display: flex;
  flex-wrap: wrap;
  gap: var(--s-3);
}
.photo-item {
  position: relative;
  width: var(--sz-160);
  height: var(--sz-160);
}
.photo-img {
  width: var(--sz-160);
  height: var(--sz-160);
  border-radius: var(--r-sm);
}
/* 删除是危险操作：命中区撑到 44px，白底圆片同步放大、图标居中 */
.photo-del {
  position: absolute;
  top: 0;
  right: 0;
  width: var(--sz-88);
  height: var(--sz-88);
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--c-surface);
  border-radius: var(--r-round);
}
.photo-add {
  width: var(--sz-160);
  height: var(--sz-160);
  border: 2rpx dashed var(--c-border);
  border-radius: var(--r-sm);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.photo-add-text {
  font-size: var(--f-tip);
  color: var(--c-text-3);
  margin-top: var(--s-1);
}
</style>
