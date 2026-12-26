<template>
  <view class="page">
    <view class="card">
      <view class="card-title">提货信息</view>
      <view class="row">
        <text class="label">作业单号</text>
        <text class="value">{{ id || '—' }}</text>
      </view>
      <text class="tip">请上传提货照片作为提货凭证</text>
      <!-- 缺参引导：无作业单 id 时不渲染上传与底部操作，避免司机对着空单号作业 -->
      <view v-if="!ready" class="missing-guide">缺少作业任务参数，请从任务详情进入</view>
    </view>

    <view v-if="errorText" class="gate-error">{{ errorText }}</view>

    <!-- 修改点：拍照上传，禁 base64 直塞业务请求体 -->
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
        type="primary"
        text="确认提货"
        shape="circle"
        :loading="submitting"
        @click="onConfirm"
      ></u-button>
      <u-button type="warning" text="异常上报" shape="circle" @click="goException"></u-button>
    </ActionBar>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import ActionBar from '@/components/ActionBar.vue'
import { cargoPickUp, cargoDetail, attachmentUpload } from '@/common/api/driver'
import { LOAD_PLAN_STATUS, loadPlanByTask } from '@/common/api/loadPlan'
import { onLoad } from '@dcloudio/uni-app'
import { parseScanResult, feedbackScan } from '@shared/scan/scan-code'

// 修改点：作业单 id（容错：taskTransportId 实为 DriverJobId）
const id = ref('')
// 缺参态：与 task/scan 同一口径，无 id 时只给引导、不放开作业操作
const ready = computed(() => !!id.value)
const fileList = ref<any[]>([])
const picture = ref('')
const submitting = ref(false)
// 任务运单号（扫码核对基准，《70》§3.2②）
const expectOrderNo = ref('')
// 扫码核对门禁：扫对才允许提交，不一致/未扫均拦截
const scanVerified = ref(false)
// 发运门禁（C8《77》§8.7）：配载方案必须已封签；后端同样强校验，此处仅前置提示
const sealed = ref(false)
// 门禁查询失败的可说明文案（request 已统一 toast 具体原因，这里保留页面内提示）
const errorText = ref('')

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

async function onAfterRead(event: any) {
  const file = event.file
  const filePath = Array.isArray(file) ? file[0].url : file.url
  try {
    const res = await attachmentUpload(filePath, 'driver')
    // 修改点：取附件 id 作为提货照片标识
    const attId = res && (res.id || res.url) ? res.id || res.url : ''
    picture.value = attId
    if (Array.isArray(file)) {
      fileList.value.push(...file.map((f: any) => ({ ...f, status: 'success', message: '' })))
    } else {
      fileList.value.push({ ...file, status: 'success', message: '' })
    }
    uni.showToast({ title: '上传成功', icon: 'success' })
  } catch (e) {
    errorText.value = '上传失败，请重试'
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
  if (!picture.value) {
    uni.showToast({ title: '请先上传提货照片', icon: 'none' })
    return
  }
  if (!scanVerified.value) {
    feedbackScan('error', '请先扫码核对运单号，或走异常上报')
    return
  }
  if (!sealed.value) {
    uni.showToast({ title: '请先完成装车核验并封签后再发运', icon: 'none' })
    return
  }
  submitting.value = true
  try {
    // 修改点：不传 status，仅传 id + 提货照片
    await cargoPickUp({ id: id.value, cargoPickUpPicture: picture.value })
    uni.showToast({ title: '提货成功', icon: 'success' })
    errorText.value = ''
    setTimeout(() => uni.navigateBack(), 600)
  } catch (e) {
    errorText.value = '提货提交失败，请重试'
  } finally {
    submitting.value = false
  }
}

onLoad((opt: any) => {
  id.value = opt.taskTransportId || opt.id || ''
  // 取任务运单号作核对基准（失败不阻塞提货流程）；同步检查配载封签门禁
  if (id.value) {
    cargoDetail(id.value)
      .then(async (t: any) => {
        expectOrderNo.value = (t && t.tranOrderNum) || ''
        const taskId = t && t.transportTaskId
        if (!taskId) {
          sealed.value = false
          return
        }
        try {
          const plan = (await loadPlanByTask(String(taskId))) || null
          sealed.value = !!plan && plan.status === LOAD_PLAN_STATUS.SEALED
        } catch (e) {
          // 门禁查询失败按未封签处理，由后端最终拦截
          sealed.value = false
          errorText.value = '发运门禁校验失败，请稍后重试'
        }
      })
      .catch(() => {
        // 不阻断提货流程，但必须给可见反馈，不能静默吞掉
        sealed.value = false
        errorText.value = '运单号核对信息加载失败，请留意手动核对；发运门禁可能未生效'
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
}
/* 缺参引导与 task/scan 同口径：居中、弱色、留白充足 */
.missing-guide {
  margin-top: var(--s-4);
  padding: var(--s-6) var(--s-4);
  text-align: center;
  font-size: var(--f-aux);
  color: var(--c-text-3);
}
.gate-error {
  padding: var(--s-3);
  background: var(--c-primary-light);
  border-radius: var(--r-md);
  font-size: var(--f-aux);
  color: var(--c-error);
  margin-bottom: var(--s-3);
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
