<template>
  <section class="bs-panel">
    <header v-if="title" class="bs-panel__header">
      <h2 class="bs-panel__title">{{ title }}</h2>
      <span class="bs-panel__rule" />
      <slot name="extra" />
    </header>
    <div class="bs-panel__body">
      <slot />
    </div>
  </section>
</template>

<script setup lang="ts">
defineOptions({ name: "PanelFrame" });

defineProps<{
  /** 面板标题，不传则无标题区 */
  title?: string;
}>();
</script>

<style scoped lang="scss">
/**
 * 面板 = 一块浮在背景上的深色材质：
 * 上沿一道比周围亮一点的 1px 高光（光打在材质边缘），底部一圈柔和投影分离层级。
 * 不用四角装饰线、不用扫描光带——装饰越少，数据越像数据。
 */
.bs-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  height: 100%;
  min-height: 0;
  padding: var(--bs-s7) var(--bs-s8) var(--bs-s6);
  background: var(--bs-panel-bg);
  border: 1px solid var(--bs-panel-border);
  border-radius: var(--bs-radius-lg);
  box-shadow: var(--bs-shadow-panel);

  &__header {
    display: flex;
    gap: var(--bs-s5);
    align-items: center;
    margin-bottom: var(--bs-s5);
  }

  &__title {
    flex: none;
    margin: 0;
    font-size: var(--bs-fs-15);
    font-weight: 600;
    color: var(--bs-panel-title);
    letter-spacing: 0.04em;
    white-space: nowrap;
  }

  /* 标题右侧发丝线：分隔但不抢注意力，长度自适应 */
  &__rule {
    flex: 1;
    min-width: 12px;
    height: 1px;
    background: linear-gradient(90deg, var(--bs-panel-border-strong), transparent);
  }

  &__body {
    position: relative;
    flex: 1;
    min-height: 0;
  }
}
</style>
