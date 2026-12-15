<template>
  <view class="page">
    <view class="card placeholder">
      <u-icon name="video" size="72" color="var(--c-text-4)"></u-icon>
      <text class="ph-title">{{ running ? "模拟推流中" : "车载视频推流" }}</text>
      <text class="ph-desc">
        {{
          running
            ? `模拟模式运行中，已计时 ${mmss}。未接摄像头与视频云，关闭本页即停止。`
            : "当前为模拟模式：未接视频云与车载设备，仅演示推流状态与页面流程。"
        }}
      </text>
      <u-button
        v-if="!running"
        type="primary"
        text="开始模拟推流"
        shape="circle"
        customStyle="margin-top: var(--s-6);"
        @click="start"
      ></u-button>
      <u-button
        v-else
        type="info"
        text="停止推流"
        shape="circle"
        customStyle="margin-top: var(--s-6);"
        @click="stop"
      ></u-button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, onUnmounted, ref } from "vue";

/**
 * 车载视频推流（模拟模式）
 *
 * 口径：VID-01/VID-02 云 RTC 通道不做真实对接（外部厂商能力，未采买），本页只做**状态演示**——
 * 不调用任何后端或云服务，点击即切换本地推流状态并计时，供演示、走查和后续接真实通道时复用页面骨架。
 *
 * 接真实通道时只需替换 start/stop 内部实现（取推流票据 → 启动 RTC 推流 → 停止），模板与状态机保持不变。
 */
const running = ref(false);
const seconds = ref(0);
let timer: ReturnType<typeof setInterval> | null = null;

/** 计时常量：1 秒一跳，仅用于界面展示 */
const TICK_MS = 1000;

const mmss = computed(() => {
  const m = String(Math.floor(seconds.value / 60)).padStart(2, "0");
  const s = String(seconds.value % 60).padStart(2, "0");
  return `${m}:${s}`;
});

function start() {
  running.value = true;
  seconds.value = 0;
  timer = setInterval(() => {
    seconds.value += 1;
  }, TICK_MS);
  uni.showToast({ title: "已开始模拟推流", icon: "none" });
}

function stop() {
  running.value = false;
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
}

// 页面卸载必须清定时器，否则 uni-app 返回上一页后仍在跑
onUnmounted(stop);
</script>

<style lang="scss" scoped>
.placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--s-8) var(--s-4);
}
.ph-title {
  font-size: var(--f-title);
  color: var(--c-text-1);
  font-weight: var(--fw-semibold);
  margin-top: var(--s-4);
}
.ph-desc {
  font-size: var(--f-aux);
  color: var(--c-text-3);
  margin-top: var(--s-2);
  text-align: center;
}
</style>
