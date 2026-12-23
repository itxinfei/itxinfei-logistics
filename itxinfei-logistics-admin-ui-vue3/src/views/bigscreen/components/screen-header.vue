<template>
  <header class="bs-header">
    <div class="bs-header__side">
      <div class="bs-header__date">{{ dateText }}</div>
      <div class="bs-header__week">
        星期{{ weekText }}<i class="bs-header__ampm">{{ ampmText }}</i>
      </div>
    </div>
    <h1 class="bs-header__title">{{ siteStore.brand.bigscreenTitle }}</h1>
    <div class="bs-header__side bs-header__side--right">
      <div class="bs-header__weather">
        <!-- 内联天气图标，避免依赖图标包 -->
        <svg class="bs-header__wicon" viewBox="0 0 1024 1024" fill="none" stroke="currentColor" stroke-width="52" stroke-linecap="round">
          <circle cx="512" cy="512" r="176" />
          <path d="M512 132v-52M512 944v-52M132 512h-52M944 512h-52M243 243l-37-37M818 818l-37-37M243 781l-37 37M818 206l-37 37" />
        </svg>
        <div class="bs-header__wtext">
          <div class="bs-header__wtemp">{{ weatherTemp }}</div>
          <div class="bs-header__wdesc">{{ weatherDesc }}</div>
        </div>
      </div>
      <div class="bs-header__time">{{ timeText }}</div>
      <router-link class="bs-header__exit" to="/dashboard">退出</router-link>
    </div>
  </header>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from "vue";
import { parseTime } from "../utils/time";
import { useSiteStore } from "@/stores/site";

defineOptions({ name: "ScreenHeader" });

// 大屏标题取后台「站点设置」，未配置回落内置默认文案
const siteStore = useSiteStore();

const dateText = ref("");
const weekText = ref("");
const ampmText = ref("");
const timeText = ref("");
// 天气为示例数据，接入天气 API 后替换（项目暂无天气端点）
const weatherTemp = ref("23°C");
const weatherDesc = ref("晴");
let timer: ReturnType<typeof setInterval> | null = null;

const refresh = () => {
  const now = new Date();
  dateText.value = `${now.getFullYear()}年${now.getMonth() + 1}月${now.getDate()}日`;
  weekText.value = "日一二三四五六"[now.getDay()];
  ampmText.value = now.getHours() < 12 ? "上午" : "下午";
  timeText.value = parseTime(now, "HH:mm:ss");
};

onMounted(() => {
  refresh();
  timer = setInterval(refresh, 1000);
});

onBeforeUnmount(() => {
  if (timer) {
    clearInterval(timer);
    timer = null;
  }
});
</script>

<style scoped lang="scss">
.bs-header {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 76px;
  padding: 0 var(--bs-s11);
  // 顶部只留一道极淡的冷光渐变，让标题区与面板区有层次，不挂装饰图
  background: linear-gradient(180deg, var(--bs-header-top) 0%, var(--bs-header-bottom) 78%, transparent 100%);

  &::after {
    position: absolute;
    right: 30px;
    bottom: 0;
    left: 30px;
    height: 1px;
    content: "";
    background: linear-gradient(90deg, transparent, var(--bs-tint-22) 20%, var(--bs-tint-22) 80%, transparent);
  }

  &__side {
    display: flex;
    flex: 1 1 0;
    flex-direction: column;
    gap: var(--bs-s1);
    justify-content: center;
    min-width: 0;

    &--right {
      flex-direction: row;
      gap: var(--bs-s10);
      align-items: center;
      justify-content: flex-end;
    }
  }

  &__date {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-21);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    color: var(--bs-text);
    letter-spacing: 0.01em;
  }

  &__week {
    display: flex;
    gap: var(--bs-s4);
    align-items: center;
    font-size: var(--bs-fs-13);
    color: var(--bs-text-dim);
    letter-spacing: 0.04em;
  }

  &__ampm {
    padding: var(--bs-s1) var(--bs-s3);
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-11);
    font-style: normal;
    line-height: 1.5;
    color: var(--bs-cyan);
    background: var(--bs-cyan-dim);
    border-radius: var(--bs-radius-sm);
  }

  &__weather {
    display: flex;
    gap: var(--bs-s4);
    align-items: center;
    color: var(--bs-cyan);
  }

  &__wicon {
    width: 26px;
    height: 26px;
    opacity: 0.85;
  }

  &__wtext {
    display: flex;
    flex-direction: column;
    line-height: 1.15;
  }

  &__wtemp {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-17);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    color: var(--bs-text);
    text-align: right;
  }

  &__wdesc {
    font-size: var(--bs-fs-11);
    color: var(--bs-text-mute);
    text-align: right;
    letter-spacing: 0.08em;
  }

  &__time {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-30);
    font-weight: 600;
    font-variant-numeric: tabular-nums;
    color: var(--bs-text);
    letter-spacing: 0.02em;
  }

  &__title {
    position: absolute;
    top: 50%;
    left: 50%;
    margin: 0;
    font-family: 'Noto Sans SC', "PingFang SC", "Microsoft YaHei", "Source Han Sans SC", sans-serif;
    font-size: var(--bs-fs-30);
    font-weight: 600;
    color: var(--bs-text-num);
    // letter-spacing 会在末字后补一格空白，补一个同宽右缩进让标题视觉居中
    text-indent: 0.18em;
    // 大字号收紧字距，否则字与字之间散架（Apple 字号-字距对应原则）
    letter-spacing: 0.18em;
    white-space: nowrap;
    transform: translate(-50%, -50%);
  }

  &__exit {
    padding: var(--bs-s2) var(--bs-s6);
    font-size: var(--bs-fs-12);
    color: var(--bs-text-dim);
    text-decoration: none;
    cursor: pointer;
    border: 1px solid var(--bs-panel-border);
    border-radius: var(--bs-radius-md);
    transition: color 0.2s, border-color 0.2s, background 0.2s;

    &:hover {
      color: var(--bs-text);
      background: var(--bs-tint-8);
      border-color: var(--bs-panel-border-strong);
    }
  }
}
</style>
