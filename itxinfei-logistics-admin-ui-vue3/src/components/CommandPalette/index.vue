<template>
  <div>
    <div
      class="command-palette-trigger"
      role="button"
      tabindex="0"
      aria-label="打开搜索面板"
      @click="open"
      @keydown.enter.prevent="open"
      @keydown.space.prevent="open"
    >
      <div class="command-palette-trigger__left">
        <div class="i-svg:search" />
        <span class="command-palette-trigger__text">搜索菜单</span>
      </div>
      <kbd class="command-palette-trigger__kbd">Ctrl K</kbd>
    </div>

    <el-dialog
      v-model="visible"
      width="720px"
      :close-on-click-modal="true"
      :show-close="false"
      @close="close"
    >
      <div class="command-palette-dialog">
        <el-input
          ref="inputRef"
          v-model="keyword"
          class="command-palette-input"
          placeholder="搜索菜单"
          @input="onSearch"
          @keydown="handleInputKeydown"
        >
          <template #prefix>
            <div class="i-svg:search" />
          </template>
          <template #suffix>
            <div class="command-palette-input__suffix">
              <div
                class="i-svg:close"
                role="button"
                tabindex="0"
                aria-label="关闭"
                @click="close"
              />
            </div>
          </template>
        </el-input>

        <div class="command-palette-results">
          <div v-if="displayList.length === 0" class="command-palette-empty">没有搜索历史</div>

          <ul v-else class="command-palette-list">
            <li
              v-for="(item, idx) in displayList"
              :key="item.path + idx"
              :class="['command-palette-item', { 'is-active': activeIndex === idx }]"
              @mouseenter="activeIndex = idx"
              @click="onGo(item)"
            >
              <div class="command-palette-item__title">{{ item.title }}</div>
              <div class="command-palette-item__path">{{ item.path }}</div>
            </li>
          </ul>
        </div>

        <div class="command-palette-hints">
          <div class="command-palette-hint">
            <div class="command-palette-hint__key"><div class="i-svg:up" /></div>
            <div class="command-palette-hint__key"><div class="i-svg:down" /></div>
            <span class="command-palette-hint__text">切换</span>
          </div>
          <div class="command-palette-hint">
            <div class="command-palette-hint__key"><div class="i-svg:enter" /></div>
            <span class="command-palette-hint__text">选择</span>
          </div>
          <div class="command-palette-hint">
            <div class="command-palette-hint__key"><div class="i-svg:esc" /></div>
            <span class="command-palette-hint__text">关闭</span>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useCommandPalette } from "./useCommandPalette";

const {
  visible,
  keyword,
  results,
  history,
  activeIndex,
  inputRef,
  open,
  close,
  onSearch,
  onSelect,
  onNavigate,
  onGo,
} = useCommandPalette();

const displayList = computed(() => (results.value.length ? results.value : history.value));

/**
 * 处理输入框键盘操作：上下选择、回车跳转
 */
const handleInputKeydown: (evt: KeyboardEvent | Event) => void = (evt) => {
  if (!(evt instanceof KeyboardEvent)) return;
  const e = evt;
  const key = e.key.toLowerCase();

  if (key === "escape") {
    e.preventDefault();
    close();
    return;
  }

  if (key === "arrowup") {
    e.preventDefault();
    onNavigate("up");
    return;
  }

  if (key === "arrowdown") {
    e.preventDefault();
    onNavigate("down");
    return;
  }

  if (key === "enter") {
    e.preventDefault();
    if (displayList.value.length === 0) return;
    if (activeIndex.value < 0) activeIndex.value = 0;
    onSelect();
  }
};
</script>

<style scoped>
.command-palette-trigger {
  display: flex;
  gap: var(--space-2);
  align-items: center;
  justify-content: space-between;
  width: 150px;
  height: 28px;
  padding: 0 var(--space-2);
  user-select: none;
  background: var(--el-fill-color-extra-light);
  border: 1px solid var(--el-border-color-light);
  border-radius: var(--radius-sm);
  transition:
    background-color 0.16s,
    border-color 0.16s;
}

.command-palette-trigger__left {
  display: flex;
  gap: var(--space-1);
  align-items: center;
  min-width: 0;
}

/* 图标字体默认 color: inherit，本条权重（组件类 + 属性选择器）已足够，不需要 !important（本文件 style 块是纯 CSS，注释只能用星号块） */
.command-palette-trigger__left :deep([class^="i-svg:"]) {
  flex-shrink: 0;
  width: 14px;
  height: 14px;
  color: var(--el-text-color-secondary);
}

.command-palette-trigger__text {
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

.command-palette-trigger__kbd {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 18px;
  padding: 0 var(--space-1);
  font-size: var(--font-tip);
  line-height: 1;
  color: var(--el-text-color-placeholder);
  white-space: nowrap;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: var(--radius-xs);
}

.command-palette-trigger:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.command-palette-trigger:hover {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color);
}

.command-palette-dialog {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  /* 弹层挂在顶栏工具条项里，会继承那边给图标按钮写的 text-align: center，结果列表整片居中，这里显式拉回左对齐 */
  text-align: left;
}

.command-palette-input :deep(.el-input__wrapper) {
  border-radius: var(--radius-md);
}

.command-palette-input__suffix {
  display: inline-flex;
  gap: var(--space-2);
  align-items: center;
}

.command-palette-input__suffix :deep([class^="i-svg:"]) {
  font-size: var(--font-sub);
  color: var(--el-text-color-secondary);
}

.command-palette-input__suffix :deep([class^="i-svg:"]):hover {
  color: var(--el-color-primary);
}

.command-palette-results {
  max-height: 48vh;
  overflow: auto;
}

.command-palette-empty {
  padding: var(--space-6) 0;
  color: var(--el-text-color-secondary);
  text-align: center;
}

.command-palette-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: 0;
  margin: 0;
  list-style: none;
}

.command-palette-item {
  padding: var(--space-2) var(--space-3);
  cursor: pointer;
  border-radius: var(--radius-sm);
}

.command-palette-item:hover {
  background: var(--el-fill-color-light);
}

.command-palette-item.is-active {
  background: var(--el-color-primary-light-9);
}

.command-palette-item__title {
  font-size: var(--font-body);
  color: var(--el-text-color-primary);
}

.command-palette-item__path {
  margin-top: var(--space-1);
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}

.command-palette-hints {
  display: flex;
  gap: var(--space-3);
  align-items: center;
  padding-top: var(--space-2);
  border-top: 1px solid var(--el-border-color-lighter);
}

.command-palette-hint {
  display: inline-flex;
  gap: var(--space-1);
  align-items: center;
}

.command-palette-hint__key {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 24px;
  padding: 0 var(--space-2);
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-sm);
}

.command-palette-hint__key :deep([class^="i-svg:"]) {
  font-size: var(--font-body);
  color: var(--el-text-color-secondary);
}

.command-palette-hint__text {
  font-size: var(--font-tip);
  color: var(--el-text-color-secondary);
}
</style>
