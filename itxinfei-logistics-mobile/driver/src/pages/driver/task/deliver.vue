<template>
  <view class="page">
    <ErrorBar :message="errorMsg" />
    <view class="card">
      <view class="card-title">送达信息</view>
      <view class="row">
        <text class="label">作业单号</text>
        <text class="value">{{ id || '—' }}</text>
      </view>
      <view class="row">
        <text class="label">送达经纬度</text>
        <text class="value">
          {{ lat != null && lng != null ? lat + ', ' + lng : '未获取' }}
        </text>
      </view>
      <text class="tip">经纬度由定位自动获取，禁止手填</text>
      <u-button
        type="primary"
        size="mini"
        :plain="locReady"
        :disabled="locReady"
        :loading="locLoading"
        :text="locReady ? '定位已获取' : '获取定位'"
        @click="getLocation"
      ></u-button>
      <!-- 缺参引导：无作业单 id 时不渲染签收区与底部操作，避免空单号送达 -->
      <view v-if="!ready" class="missing-guide">缺少作业任务参数，请从任务详情进入</view>
    </view>

    <!-- 签收照片 -->
    <view v-if="ready" class="card upload-card">
      <u-upload
        :fileList="fileList"
        @afterRead="onAfterRead"
        @delete="onDelete"
        :maxCount="1"
        name="file"
        multiple
      ></u-upload>
      <view class="scan-row" hover-class="row-hover" @click="onVerifyScan">
        <u-icon name="scan" color="var(--c-primary)" size="20"></u-icon>
        <text class="scan-text">{{ scanVerified ? '运单号已核对一致' : '扫码核对运单号' }}</text>
        <u-icon name="arrow-right" color="var(--c-text-4)" size="16"></u-icon>
      </view>
    </view>

    <ActionBar v-if="ready">
      <u-button
        type="success"
        text="确认送达"
        shape="circle"
        :loading="submitting"
        :disabled="!locReady || !picture || !scanVerified"
        @click="onConfirm"
      ></u-button>
      <u-button type="warning" text="异常上报" shape="circle" @click="goException"></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import ErrorBar from '@shared/ui/ErrorBar.vue'
import { cargoFinish, cargoDetail, attachmentUpload } from '@/common/api/driver'
import { onLoad } from '@dcloudio/uni-app'
import { parseScanResult, feedbackScan } from '@shared/scan/scan-code'

const id = ref('')
// 缺参态：与 task/scan 同一口径，无 id 时只给引导、不放开作业操作
const ready = computed(() => !!id.value)
const fileList = ref<any[]>([])
const picture = ref('')
const lng = ref<number | null>(null)
const lat = ref<number | null>(null)
const locReady = ref(false)
// 定位中禁止连点；成功/失败都会经 complete 收尾
const locLoading = ref(false)
const submitting = ref(false)
// 任务运单号（扫码核对基准，《70》§3.2）
const expectOrderNo = ref('')
// 扫码核对门禁：扫对才解锁提交，不一致/未扫均拦截
const scanVerified = ref(false)
// 请求层已统一提示，页面只承载内联失败文案（避免重复 toast）
const errorMsg = ref('')

// 扫码核对：扫对才解锁提交，扫错当场拦下
function onVerifyScan() {
  uni.scanCode({
    success: (res) => {
      const parsed = parseScanResult(res.result || '')
      const matched =
        parsed.kind === 'WAYBILL' &&
        !!expectOrderNo.value &&
        parsed.orderNo === String(expectOrderNo.value).trim()
      scanVerified.value = matched
      if (matched) feedbackScan('success', '运单号核对一致')
      else feedbackScan('error', '与任务运单号不一致')
    },
    fail: () => {},
  })
}

function goException() {
  uni.navigateTo({ url: '/pages/driver/exception/report?id=' + id.value })
}

// 修改点：经纬度必须来自定位，禁止手填
function getLocation() {
  if (locReady.value || locLoading.value) return
  locLoading.value = true
  uni.getLocation({
    type: 'wgs84',
    success: (res) => {
      lng.value = res.longitude
      lat.value = res.latitude
      locReady.value = true
    },
    fail: () => {
      uni.showToast({ title: '定位失败，请重试', icon: 'none' })
      locReady.value = false
    },
    complete: () => {
      locLoading.value = false
    },
  })
}

async function onAfterRead(event: any) {
  const file = event.file
  const filePath = Array.isArray(file) ? file[0].url : file.url
  try {
    const res = await attachmentUpload(filePath, 'driver')
    picture.value = res && (res.id || res.url) ? res.id || res.url : ''
    if (Array.isArray(file)) {
      fileList.value.push(...file.map((f: any) => ({ ...f, status: 'success', message: '' })))
    } else {
      fileList.value.push({ ...file, status: 'success', message: '' })
    }
    uni.showToast({ title: '上传成功', icon: 'success' })
    errorMsg.value = ''
  } catch (e) {
    errorMsg.value = '上传失败，请重试'
  }
}
function onDelete() {
  fileList.value = []
  picture.value = ''
}

async function onConfirm() {
  if (!id.value) {
    uni.showToast({ title: '缺少作业单 id', icon: 'none' })
    return
  }
  if (!locReady.value || lng.value == null || lat.value == null) {
    uni.showToast({ title: '请先获取定位', icon: 'none' })
    return
  }
  if (!picture.value) {
    uni.showToast({ title: '请先上传签收照片', icon: 'none' })
    return
  }
  if (!scanVerified.value) {
    feedbackScan('error', '请先扫码核对运单号，或走异常上报')
    return
  }
  submitting.value = true
  try {
    // 修改点：不传 status，仅传 id + 经纬度 + 签收照片
    await cargoFinish({
      id: id.value,
      deliverLatitude: lat.value,
      deliverLongitude: lng.value,
      deliverPicture: picture.value,
    })
    uni.showToast({ title: '送达成功', icon: 'success' })
    errorMsg.value = ''
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e) {
    errorMsg.value = '送达提交失败，请重试'
  } finally {
    submitting.value = false
  }
}

onLoad((opt: any) => {
  id.value = opt.taskTransportId || opt.id || ''
  // 取任务运单号作核对基准（失败不阻塞送达流程）
  if (id.value) {
    cargoDetail(id.value)
      .then((t: any) => {
        expectOrderNo.value = (t && t.tranOrderNum) || ''
      })
      .catch(() => {
        // 不阻断送达流程，但必须给可见反馈，不能静默吞掉
        errorMsg.value = '运单号核对信息加载失败，请留意手动核对'
      })
  }
})
</script>

<style lang="scss" scoped>
.card-title {
  font-size: var(--f-sub);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-bottom: var(--s-3);
}
.row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: var(--s-2) 0;
}
.label {
  font-size: var(--f-body);
  color: var(--c-text-3);
}
.value {
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.tip {
  font-size: var(--f-aux);
  color: var(--c-text-3);
  margin-top: var(--s-2);
  display: block;
}
/* 缺参引导与 task/scan 同口径：居中、弱色、留白充足 */
.missing-guide {
  margin-top: var(--s-4);
  padding: var(--s-6) var(--s-4);
  text-align: center;
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.upload-card {
  padding: var(--s-4);
}
/* 扫码是核心入口，命中区不得只有文字行高 */
.scan-row {
  display: flex;
  align-items: center;
  gap: var(--s-2);
  min-height: var(--sz-88);
  margin-top: var(--s-3);
  padding-block: var(--s-2);
  border-top: 1rpx solid var(--c-border);
}
.scan-text {
  flex: 1;
  font-size: var(--f-body);
  color: var(--c-text-1);
}
.row-hover {
  background-color: var(--c-primary-light);
}
</style>
