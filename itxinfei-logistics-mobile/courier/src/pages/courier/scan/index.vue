<template>
  <view class="scan-page">
    <view id="scanVideoHost" class="scan-video-host"></view>
    <view class="scan-top">
      <text class="scan-title">扫码接单</text>
      <view class="scan-close" @click="close"><text>关闭</text></view>
    </view>

    <view class="scan-frame">
      <view class="corner c-tl"></view>
      <view class="corner c-tr"></view>
      <view class="corner c-bl"></view>
      <view class="corner c-br"></view>
    </view>

    <view class="scan-bottom">
      <text class="scan-hint">{{ tip }}</text>
      <!-- 识别不到时手动输入单号（原「用示例任务打开」会跳死单，已去掉） -->
      <view class="scan-manual">
        <u-input
          v-model="code"
          placeholder="识别失败？手动输入单号"
          border="surround"
          clearable
          :customStyle="{ height: 'var(--s-13)' }"
          @confirm="openManual"
        ></u-input>
        <u-button type="primary" text="打开任务" shape="circle" :customStyle="sampleStyle" @click="openManual" />
      </view>
      <view class="scan-retry" @click="retry"><text>重新打开摄像头</text></view>
      <text v-if="isDemoEnv" class="scan-note">演示环境：识别只用于打开任务详情，不会建单</text>
    </view>
  </view>
</template>

<script setup lang="ts">
// 扫码接单（H5）：调摄像头实时取景，支持时用原生 BarcodeDetector 识别条码，不支持则给手动入口
import { ref, onUnmounted } from 'vue'
import { isDemo } from '../../../demo/mock.js'

const isDemoEnv = isDemo()

const tip = ref('正在打开摄像头…')
// 手动单号入口：扫不到时可直接输，不再拿写死的示例单兜底
const code = ref('')
const sampleStyle = { width: '100%', height: 'var(--s-13)', marginTop: 'var(--s-3)', fontSize: 'var(--f-sub)' }

let videoEl: HTMLVideoElement | null = null
let stream: MediaStream | null = null
let timer: number | null = null
let detector: any = null
let busy = false
let finished = false

function stopAll() {
  if (timer !== null) {
    clearInterval(timer)
    timer = null
  }
  if (stream) {
    stream.getTracks().forEach((t) => t.stop())
    stream = null
  }
  if (videoEl && videoEl.parentNode) {
    videoEl.parentNode.removeChild(videoEl)
  }
  videoEl = null
  detector = null
}

function hit(raw: string) {
  if (finished) return
  finished = true
  stopAll()
  const id = (raw || '').trim()
  uni.showToast({ title: '已识别，正在打开任务', icon: 'none' })
  setTimeout(() => {
    uni.redirectTo({ url: '/pages/courier/task/detail?id=' + encodeURIComponent(id) })
  }, 700)
}

function startDetect() {
  const BD = (window as any).BarcodeDetector
  if (!BD) {
    tip.value = '当前浏览器不支持条码识别，可在下方手动输入单号'
    return
  }
  try {
    detector = new BD({ formats: ['code_128', 'code_39', 'ean_13', 'qr_code'] })
  } catch (e) {
    // 不支持指定格式时退回默认全格式识别；失败则走手动入口
    detector = new BD()
    uni.showToast({ title: '当前浏览器仅支持默认条码格式识别', icon: 'none' })
  }
  timer = window.setInterval(async () => {
    if (busy || finished || !videoEl || !detector) return
    if (videoEl.readyState < 2) return
    busy = true
    try {
      const codes = await detector.detect(videoEl)
      if (codes && codes.length) {
        hit(String(codes[0].rawValue || ''))
      }
    } catch (e) {
      // 单帧识别失败不终止循环，下一帧重试；连续失败不打扰用户，仅记录调试态
      tip.value = '识别中，暂未读到条码…'
      const detectErr = e
      if (detectErr) uni.showToast({ title: tip.value, icon: 'none' })
    } finally {
      busy = false
    }
  }, 350)
}

async function boot() {
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    tip.value = '当前浏览器不支持摄像头调用，可在下方手动输入单号'
    return
  }
  try {
    // 权限弹窗无人响应时 getUserMedia 会一直挂着，加超时给明确提示
    const camRequest = navigator.mediaDevices.getUserMedia({
      video: { facingMode: { ideal: 'environment' }, width: { ideal: 1280 } },
      audio: false,
    })
    const camTimeout = new Promise<never>((_, reject) => {
      setTimeout(() => reject(new Error('TIMEOUT')), 6000)
    })
    stream = await Promise.race([camRequest, camTimeout])
  } catch (e: any) {
    const name = e && e.name ? String(e.name) : ''
    tip.value = '摄像头打不开，可在下方手动输入单号'
    if (name === 'TIMEOUT') {
      tip.value = '等候摄像头授权超时：点地址栏的摄像头图标允许，或点下方重新打开'
    } else if (name === 'NotAllowedError' || name === 'SecurityError') {
      tip.value = '没拿到摄像头权限，请在浏览器地址栏允许后重试'
    } else if (name === 'NotFoundError' || name === 'OverconstrainedError') {
      tip.value = '这台设备没有可用摄像头，可在下方手动输入单号'
    }
    uni.showToast({ title: tip.value, icon: 'none' })
    return
  }

  videoEl = document.createElement('video')
  videoEl.autoplay = true
  videoEl.muted = true
  videoEl.setAttribute('playsinline', 'true')
  videoEl.style.cssText =
    'position:absolute;inset:0;width:100%;height:100%;object-fit:cover;background:var(--c-text-1)'
  videoEl.srcObject = stream
  const host = document.querySelector('#scanVideoHost')
  ;(host || document.body).appendChild(videoEl)
  try {
    await videoEl.play()
  } catch (e) {
    // 自动播放被拦时由用户手势触发播放；保留提示，避免黑屏无反馈
    tip.value = '点按画面后开始扫码，或在下方手动输入单号'
    uni.showToast({ title: tip.value, icon: 'none' })
  }
  tip.value = '把运单条码放进框内，识别后自动打开任务'
  startDetect()
}

function retry() {
  stopAll()
  finished = false
  tip.value = '正在打开摄像头…'
  boot()
}

function openManual() {
  const raw = code.value.trim()
  if (!raw) {
    uni.showToast({ title: '请输入单号', icon: 'none' })
    return
  }
  hit(raw)
}

function close() {
  finished = true
  stopAll()
  uni.navigateBack()
}

boot()

onUnmounted(() => {
  stopAll()
})
</script>

<style scoped>
.scan-page {
  position: fixed;
  inset: 0;
  background: var(--c-text-1);
  display: flex;
  flex-direction: column;
  z-index: var(--z-modal);
}

.scan-video-host {
  position: absolute;
  inset: 0;
  z-index: 0;
  overflow: hidden;
}

.scan-top {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: space-between;
  /* 全屏相机页顶部避让刘海 / 状态栏 */
  padding: calc(var(--s-4) + env(safe-area-inset-top)) var(--s-4) var(--s-4);
  background: var(--c-mask);
}

.scan-title {
  color: var(--c-primary-on);
  font-size: var(--f-sub);
  font-weight: var(--fw-semibold);
}

/* 关闭/重开都是高频操作，命中区统一 44px */
.scan-close {
  display: flex;
  align-items: center;
  justify-content: center;
  min-width: var(--sz-88);
  min-height: var(--sz-88);
  border-radius: var(--r-round);
  background: var(--c-reverse-16);
}

.scan-close text {
  color: var(--c-primary-on);
  font-size: var(--f-tip);
}

.scan-frame {
  position: relative;
  z-index: 2;
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.scan-frame::after {
  content: '';
  width: 76%;
  max-width: var(--sz-620);
  height: var(--sz-240);
  border-radius: var(--r-md);
  background: var(--c-reverse-06);
}

.corner {
  position: absolute;
  width: var(--sz-56);
  height: var(--sz-56);
  border: var(--border-thick) solid var(--c-primary);
  z-index: 2;
}

.scan-frame .c-tl {
  left: 12%;
  top: calc(50% - var(--sz-150));
  border-right: none;
  border-bottom: none;
  border-top-left-radius: var(--sz-12);
}

.scan-frame .c-tr {
  right: 12%;
  top: calc(50% - var(--sz-150));
  border-left: none;
  border-bottom: none;
  border-top-right-radius: var(--sz-12);
}

.scan-frame .c-bl {
  left: 12%;
  bottom: calc(50% - var(--sz-150));
  border-right: none;
  border-top: none;
  border-bottom-left-radius: var(--sz-12);
}

.scan-frame .c-br {
  right: 12%;
  bottom: calc(50% - var(--sz-150));
  border-left: none;
  border-top: none;
  border-bottom-right-radius: var(--sz-12);
}

.scan-bottom {
  position: relative;
  z-index: 2;
  /* 底部避让 Home Indicator */
  padding: var(--s-5) var(--s-5) calc(var(--s-7) + env(safe-area-inset-bottom));
  background: var(--c-mask);
  display: flex;
  flex-direction: column;
  gap: var(--s-3);
}

.scan-manual {
  display: flex;
  flex-direction: column;
  gap: var(--s-3);
}

.scan-hint {
  color: var(--c-primary-on);
  font-size: var(--f-tip);
  line-height: var(--lh-body);
  text-align: center;
}

.scan-retry {
  align-self: center;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: var(--sz-88);
  padding: 0 var(--s-5);
  border: 1rpx solid var(--c-reverse-40);
  border-radius: var(--r-round);
}

.scan-retry text {
  color: var(--c-primary-on);
  font-size: var(--f-tip);
}

.scan-note {
  color: var(--c-reverse-70);
  font-size: var(--f-tip);
  line-height: var(--lh-body);
  text-align: center;
}
</style>
