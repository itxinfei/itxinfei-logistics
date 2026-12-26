<!--
 * 演示模式示意底图。
 * 演示站没有真实地图 AK 可用，直接加载 SDK 只会报「未配置 AK」，让人误判成功能坏了；
 * 这里用淡网格 + 样例路径画一块可辨识的示意层，把"这是样例数据"写明白。
-->
<template>
  <div class="demo-map-canvas">
    <svg class="demo-map-canvas__route" viewBox="0 0 400 240" preserveAspectRatio="none" aria-hidden="true">
      <polyline points="42,192 112,152 182,166 252,96 332,58" />
      <circle cx="42" cy="192" r="4" />
      <circle cx="112" cy="152" r="3" />
      <circle cx="182" cy="166" r="3" />
      <circle cx="252" cy="96" r="3" />
      <circle cx="332" cy="58" r="4" />
    </svg>
    <div class="demo-map-canvas__text">
      <span class="demo-map-canvas__title">演示底图</span>
      <span class="demo-map-canvas__desc">演示环境未接入真实地图，网点与轨迹为样例数据</span>
    </div>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "DemoMapCanvas" });
</script>

<style scoped lang="scss">
.demo-map-canvas {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background-color: var(--surface-page);
  background-image: linear-gradient(var(--line) 1px, transparent 1px),
    linear-gradient(90deg, var(--line) 1px, transparent 1px);
  background-size: 40px 40px;
}

.demo-map-canvas__route {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.demo-map-canvas__route polyline {
  fill: none;
  stroke: var(--line-strong);
  stroke-width: 2;
  stroke-dasharray: 6 6;
  vector-effect: non-scaling-stroke;
}

.demo-map-canvas__route circle {
  fill: var(--brand);
  opacity: 0.5;
}

.demo-map-canvas__text {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  text-align: center;
  background: var(--surface-card);
  border: 1px solid var(--line);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-card);
}

.demo-map-canvas__title {
  font-size: var(--font-sub);
  font-weight: var(--font-weight-semibold);
  color: var(--text-title);
}

.demo-map-canvas__desc {
  font-size: var(--font-tip);
  color: var(--text-caption);
}

@media (max-width: 640px) {
  .demo-map-canvas__text {
    padding: var(--space-2) var(--space-3);
  }

  .demo-map-canvas__desc {
    font-size: var(--font-tip);
    max-width: 210px;
  }
}
</style>
