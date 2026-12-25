<template>
  <div :class="['layout-tabs', tabsStyleClass]">
    <el-scrollbar
      ref="scrollbarRef"
      class="layout-tabs__scroll"
      :view-style="{ height: '100%' }"
      @wheel="handleScroll"
    >
      <div class="layout-tabs__list">
        <div
          v-for="tag in visitedViews"
          :key="tag.fullPath"
          class="layout-tabs__item"
          :class="{
            'is-active': tagsViewStore.isActive(tag),
            'is-affix': tag.affix,
          }"
          @click="openTag(tag)"
          @click.middle="handleMiddleClick(tag)"
          @contextmenu.prevent="openContextMenu(tag, $event)"
        >
          <template v-if="tag.icon">
            <el-icon v-if="isEpIcon(tag.icon)" :size="14">
              <component :is="toEpIconName(tag.icon)" />
            </el-icon>
            <span v-else class="layout-tabs__item-icon" :class="`i-svg:${tag.icon}`" />
          </template>
          <span class="layout-tabs__item-text">
            {{ translateRouteTitle(tag.title) }}
          </span>
          <span
            v-if="!tag.affix"
            class="layout-tabs__item-close"
            @click.stop="closeSelectedTag(tag)"
          >
            <div class="i-svg:close" />
          </span>
        </div>
      </div>
    </el-scrollbar>

    <div class="layout-tabs__actions">
      <button
        type="button"
        class="layout-tabs__action"
        aria-label="刷新当前"
        title="刷新当前"
        @click="refreshSelectedTag(currentTag)"
      >
        <el-icon :size="16"><Refresh /></el-icon>
      </button>
      <button
        type="button"
        class="layout-tabs__action"
        aria-label="内容全屏"
        title="内容全屏"
        @click="appStore.toggleContentFullscreen()"
      >
        <div v-if="!appStore.contentFullscreen" class="i-svg:fullscreen icon-16" />
        <div v-else class="i-svg:fullscreen-exit icon-16" />
      </button>
      <el-dropdown trigger="click" @command="handleActionCommand">
        <button type="button" class="layout-tabs__action" aria-label="页签操作" title="页签操作">
          <el-icon :size="16"><ArrowDown /></el-icon>
        </button>
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item command="refresh">
              <el-icon :size="14" class="icon-14"><Refresh /></el-icon>
              <span>刷新当前</span>
            </el-dropdown-item>
            <el-dropdown-item v-if="currentTag && !currentTag.affix" command="closeCurrent">
              <div class="i-svg:close icon-14" />
              <span>关闭当前</span>
            </el-dropdown-item>
            <el-dropdown-item divided command="closeOtherTags">
              <div class="i-svg:close_other icon-14" />
              <span>关闭其它</span>
            </el-dropdown-item>
            <el-dropdown-item command="closeLeftTags">
              <div class="i-svg:close_left icon-14" />
              <span>关闭左侧</span>
            </el-dropdown-item>
            <el-dropdown-item command="closeRightTags">
              <div class="i-svg:close_right icon-14" />
              <span>关闭右侧</span>
            </el-dropdown-item>
            <el-dropdown-item divided command="closeAllTags">
              <div class="i-svg:close_all icon-14" />
              <span>关闭所有</span>
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>

    <Teleport to="body">
      <ul v-show="contextMenu.visible" class="layout-tabs-menu" :style="contextMenuStyle">
        <li @click="refreshSelectedTag(selectedTag)">
          <el-icon :size="16" class="layout-tabs-menu__icon"><Refresh /></el-icon>
          <span>刷新</span>
        </li>
        <li
          v-if="!selectedTag?.affix"
          class="layout-tabs-menu__danger"
          @click="closeSelectedTag(selectedTag)"
        >
          <div class="i-svg:close layout-tabs-menu__icon" />
          <span>关闭</span>
        </li>
        <li class="layout-tabs-menu__divider" />
        <li @click="closeOtherTags">
          <div class="i-svg:close_other layout-tabs-menu__icon" />
          <span>关闭其它</span>
        </li>
        <li v-if="!isFirstView" @click="closeLeftTags">
          <div class="i-svg:close_left layout-tabs-menu__icon" />
          <span>关闭左侧</span>
        </li>
        <li v-if="!isLastView" @click="closeRightTags">
          <div class="i-svg:close_right layout-tabs-menu__icon" />
          <span>关闭右侧</span>
        </li>
        <li class="layout-tabs-menu__divider" />
        <li @click="closeAllTags(selectedTag)">
          <div class="i-svg:close_all layout-tabs-menu__icon" />
          <span>关闭所有</span>
        </li>
      </ul>
    </Teleport>
  </div>
</template>

<script setup lang="ts">
import { useRoute, useRouter, type RouteRecordRaw } from "vue-router";
import { resolve } from "path-browserify";
import { TagsViewStyle } from "@/enums";
import { translateRouteTitle } from "@/lang/utils";
import { useAppStore, usePermissionStore, useSettingsStore, useTagsViewStore } from "@/stores";
import { isExternal } from "@/utils";
import type { TagView } from "@/stores/tags-view";

interface ContextMenu {
  visible: boolean;
  x: number;
  y: number;
}

const router = useRouter();
const route = useRoute();

const appStore = useAppStore();
const permissionStore = usePermissionStore();
const settingsStore = useSettingsStore();
const tagsViewStore = useTagsViewStore();

const { visitedViews } = storeToRefs(tagsViewStore);

const selectedTag = ref<TagView | null>(null);

const contextMenu = reactive<ContextMenu>({
  visible: false,
  x: 0,
  y: 0,
});

const scrollbarRef = ref();

const currentTag = computed(() => {
  return visitedViews.value.find((tag) => tagsViewStore.isActive(tag)) || null;
});

const tabsStyleClass = computed(() => {
  switch (settingsStore.tagsViewStyle) {
    case TagsViewStyle.CARD:
      return "layout-tabs--card";
    case TagsViewStyle.LINE:
    default:
      return "layout-tabs--line";
  }
});

/**
 * 判断是否是 Element Plus 图标
 */
const isEpIcon = (icon: string) => icon.startsWith("el-icon");

/**
 * 把 el-icon-xxx 转成图标组件名
 */
const toEpIconName = (icon: string) =>
  icon.replace("el-icon-", "").replace(/(^|-)\w/g, (s) => s.slice(-1).toUpperCase());

const contextMenuStyle = computed(() => {
  const menuWidth = 160;
  const menuHeight = 220;
  const padding = 8;

  let x = contextMenu.x;
  let y = contextMenu.y;

  if (x + menuWidth > window.innerWidth) {
    x = window.innerWidth - menuWidth - padding;
  }
  if (y + menuHeight > window.innerHeight) {
    y = window.innerHeight - menuHeight - padding;
  }

  return {
    left: `${Math.max(padding, x)}px`,
    top: `${Math.max(padding, y)}px`,
  };
});

/**
 * 处理页签操作命令：刷新、关闭等
 */
const handleActionCommand = (command: string) => {
  switch (command) {
    case "refresh":
      refreshSelectedTag(currentTag.value);
      break;
    case "closeCurrent":
      closeSelectedTag(currentTag.value);
      break;
    case "closeOtherTags":
      closeOtherTagsForActive();
      break;
    case "closeLeftTags":
      closeLeftTagsForActive();
      break;
    case "closeRightTags":
      closeRightTagsForActive();
      break;
    case "closeAllTags":
      closeAllTags(currentTag.value);
      break;
  }
};

const routePathMap = computed(() => {
  const map = new Map<string, TagView>();
  visitedViews.value.forEach((tag) => {
    map.set(tag.path, tag);
  });
  return map;
});

const isFirstView = computed(() => {
  if (!selectedTag.value) return false;
  return (
    selectedTag.value.path === "/dashboard" ||
    selectedTag.value.fullPath === visitedViews.value[1]?.fullPath
  );
});

const isLastView = computed(() => {
  if (!selectedTag.value) return false;
  return selectedTag.value.fullPath === visitedViews.value[visitedViews.value.length - 1]?.fullPath;
});

/**
 * 从路由表里提取固定页签
 */
const extractAffixTags = (routes: RouteRecordRaw[], basePath = "/"): TagView[] => {
  const affixTags: TagView[] = [];

  /**
   * 递归遍历路由表
   */
  const traverse = (routeList: RouteRecordRaw[], currentBasePath: string) => {
    routeList.forEach((route) => {
      const fullPath = resolve(currentBasePath, route.path);

      if (route.meta?.affix) {
        affixTags.push({
          path: fullPath,
          fullPath,
          name: String(route.name || ""),
          title: route.meta.title || "no-name",
          icon: route.meta.icon,
          affix: true,
          keepAlive: route.meta.keepAlive || false,
        });
      }

      if (route.children?.length) {
        traverse(route.children, fullPath);
      }
    });
  };

  traverse(routes, basePath);
  return affixTags;
};

/**
 * 初始化固定页签
 */
const initAffixTags = () => {
  const affixTags = extractAffixTags(permissionStore.routes);

  affixTags.forEach((tag) => {
    if (tag.name) {
      tagsViewStore.addVisitedView(tag);
    }
  });
};

/**
 * 把当前路由加入页签列表
 */
const addCurrentTag = () => {
  if (!route.meta?.title) return;
  if (isExternal(route.path) || isExternal(route.fullPath)) return;

  tagsViewStore.addView({
    name: route.name as string,
    title: route.meta.title,
    path: route.path,
    fullPath: route.fullPath,
    icon: route.meta.icon,
    affix: route.meta.affix || false,
    keepAlive: route.meta.keepAlive || false,
    query: route.query,
  });
};

/**
 * 打开页签，外链走新窗口
 */
const openTag = (tag: TagView) => {
  if (isExternal(tag.fullPath)) {
    window.open(tag.fullPath, "_blank", "noopener,noreferrer");
    return;
  }

  router.push({
    path: tag.fullPath,
    query: tag.query,
  });
};

/**
 * 同步当前页签的标题与图标
 */
const updateCurrentTag = () => {
  nextTick(() => {
    const currentTag = routePathMap.value.get(route.path);

    if (currentTag && currentTag.fullPath !== route.fullPath) {
      tagsViewStore.updateVisitedView({
        name: route.name as string,
        title: route.meta?.title || "",
        path: route.path,
        fullPath: route.fullPath,
        icon: route.meta?.icon,
        affix: route.meta?.affix || false,
        keepAlive: route.meta?.keepAlive || false,
        query: route.query,
      });
    }
  });
};

/**
 * 中键关闭页签
 */
const handleMiddleClick = (tag: TagView) => {
  if (!tag.affix) {
    closeSelectedTag(tag);
  }
};

/**
 * 打开页签右键菜单
 */
const openContextMenu = (tag: TagView, event: MouseEvent) => {
  contextMenu.x = event.clientX;
  contextMenu.y = event.clientY;
  contextMenu.visible = true;
  selectedTag.value = tag;
};

/**
 * 关闭页签右键菜单
 */
const closeContextMenu = () => {
  contextMenu.visible = false;
};

/**
 * 滚动页签条时顺带关掉右键菜单
 */
const handleScroll = (event: WheelEvent) => {
  closeContextMenu();

  const scrollWrapper = scrollbarRef.value?.wrapRef;
  if (!scrollWrapper) return;

  const hasHorizontalScroll = scrollWrapper.scrollWidth > scrollWrapper.clientWidth;
  if (!hasHorizontalScroll) return;

  const legacyEvent = event as WheelEvent & { wheelDelta?: number };
  const deltaY = event.deltaY || -(legacyEvent.wheelDelta ?? 0);
  const newScrollLeft = scrollWrapper.scrollLeft + deltaY;

  scrollbarRef.value.setScrollLeft(newScrollLeft);
};

/**
 * 刷新选中页签：清掉缓存让页面重建
 */
const refreshSelectedTag = (tag: TagView | null) => {
  if (!tag) return;

  tagsViewStore.delCachedView(tag);
  nextTick(() => {
    router.replace("/redirect" + tag.fullPath);
  });
};

/**
 * 关闭选中页签
 */
const closeSelectedTag = (tag: TagView | null) => {
  if (!tag) return;

  tagsViewStore.delView(tag).then((result) => {
    if (tagsViewStore.isActive(tag)) {
      tagsViewStore.toLastView(result.visitedViews, tag);
    }
  });
};

/**
 * 关闭指定方向的标签
 */
function closeDirectionalTags(
  source: Ref<TagView | null>,
  batchFn: (tag: TagView) => Promise<{ visitedViews: TagView[] }>
) {
  const tag = source.value;
  if (!tag) return;

  batchFn(tag).then(({ visitedViews }) => {
    const stillVisible = visitedViews.some((v) => v.path === route.path);
    if (!stillVisible) {
      tagsViewStore.toLastView(visitedViews);
    }
  });
}

/**
 * 关闭当前激活标签之外的其它标签
 */
const closeOtherTagsForActive = () => {
  if (!currentTag.value) return;
  tagsViewStore.delOtherViews(currentTag.value).then(() => {
    updateCurrentTag();
  });
};

/**
 * 关闭当前页签左侧的页签
 */
const closeLeftTagsForActive = () => closeDirectionalTags(currentTag, tagsViewStore.delLeftViews);
/**
 * 关闭当前页签右侧的页签
 */
const closeRightTagsForActive = () => closeDirectionalTags(currentTag, tagsViewStore.delRightViews);
/**
 * 关闭右键选中页签左侧的页签
 */
const closeLeftTags = () => closeDirectionalTags(selectedTag, tagsViewStore.delLeftViews);
/**
 * 关闭右键选中页签右侧的页签
 */
const closeRightTags = () => closeDirectionalTags(selectedTag, tagsViewStore.delRightViews);

/**
 * 关闭除选中外的其他页签
 */
const closeOtherTags = () => {
  if (!selectedTag.value) return;
  router.push(selectedTag.value);
  tagsViewStore.delOtherViews(selectedTag.value).then(() => {
    updateCurrentTag();
  });
};

/**
 * 关闭全部页签
 */
const closeAllTags = (tag: TagView | null) => {
  tagsViewStore.delAllViews().then((result) => {
    tagsViewStore.toLastView(result.visitedViews, tag || undefined);
  });
};

/**
 * 右键菜单的显示与点击外部自动关闭
 */
const useContextMenuManager = () => {
  /**
   * 点击空白处关闭右键菜单
   */
  const handleOutsideClick = () => {
    closeContextMenu();
  };

  watchEffect(() => {
    if (contextMenu.visible) {
      document.addEventListener("click", handleOutsideClick);
    } else {
      document.removeEventListener("click", handleOutsideClick);
    }
  });

  onBeforeUnmount(() => {
    document.removeEventListener("click", handleOutsideClick);
  });
};

watch(
  route,
  () => {
    addCurrentTag();
    updateCurrentTag();
  },
  { immediate: true }
);

onMounted(() => {
  initAffixTags();
});

useContextMenuManager();
</script>

<style lang="scss" scoped>
.layout-tabs {
  position: relative;
  z-index: 10;
  display: flex;
  align-items: center;
  width: 100%;
  height: $tags-view-height;
  padding: 0 var(--space-3);
  background-color: var(--content-bg);
  border-bottom: 1px solid var(--card-border);
}

/*
 * 窄屏（≤767px）：页签区靠 el-scrollbar 横向滑动，不换行挤压；
 * 右侧操作区收紧间距，避免在 390px 下把页签文字挤没。
 */
@media (max-width: 767px) {
  .layout-tabs {
    padding: 0 var(--space-2);

    .layout-tabs__actions {
      flex-shrink: 0;
      gap: var(--space-1);
    }
  }
}

.layout-tabs__scroll {
  flex: 1;
  min-width: 0;
  height: 100%;

  :deep(.el-scrollbar__wrap) {
    overflow-y: hidden;
  }
}

.layout-tabs__list {
  display: flex;
  gap: var(--space-1);
  align-items: center;
  height: 100%;
}

.layout-tabs__item {
  position: relative;
  display: inline-flex;
  flex-shrink: 0;
  gap: var(--space-1);
  align-items: center;
  height: 26px;
  padding: 0 var(--space-3);
  font-size: var(--font-aux);
  color: var(--el-text-color-regular);
  cursor: pointer;
  user-select: none;
  background: var(--surface-page);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-xs);
  transition:
    color 0.15s ease,
    background-color 0.15s ease,
    border-color 0.15s ease;

  &-icon {
    flex-shrink: 0;
    width: 14px;
    height: 14px;
    opacity: 0.5;
    transition: opacity 0.15s ease;
  }

  &-text {
    white-space: nowrap;
  }

  &-close {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 16px;
    height: 16px;
    margin-left: var(--space-1);
    font-size: 0;
    border-radius: var(--radius-xs);
    opacity: 0;
    transition:
      opacity 0.12s ease,
      background-color 0.12s ease;

    :deep(div) {
      width: 12px;
      height: 12px;
    }

    &:hover {
      background-color: rgb(0 0 0 / 10%);
    }
  }

  &:hover {
    color: var(--el-text-color-primary);
    background-color: var(--content-bg);
    border-color: var(--el-border-color);

    .layout-tabs__item-close {
      opacity: 1;
    }

    .layout-tabs__item-icon {
      opacity: 0.7;
    }
  }

  &.is-active {
    font-weight: 500;
    color: var(--el-color-primary);
    background-color: var(--content-bg);
    border-color: var(--el-color-primary-light-5);

    .layout-tabs__item-icon {
      color: var(--el-color-primary);
      opacity: 1;
    }

    .layout-tabs__item-close {
      opacity: 0.6;

      &:hover {
        background-color: var(--el-color-primary-light-7);
        opacity: 1;
      }
    }
  }

  &.is-affix {
    .layout-tabs__item-text {
      font-weight: 500;
    }
  }
}

.layout-tabs--line {
  .layout-tabs__list {
    gap: var(--space-2);
  }

  .layout-tabs__item {
    height: 100%;
    padding: 0 var(--space-2);
    color: var(--el-text-color-secondary);
    background: transparent;
    border: 0;
    border-radius: 0;

    &::after {
      position: absolute;
      right: 6px;
      bottom: 0;
      left: 6px;
      height: 2px;
      content: "";
      background: var(--el-color-primary);
      transform: scaleX(0);
      transform-origin: center;
      transition: transform 0.16s ease;
    }

    &:hover {
      color: var(--el-text-color-primary);
      background: var(--el-fill-color-lighter);
      border-color: transparent;
      border-radius: var(--radius-xs) var(--radius-xs) 0 0;
    }

    &.is-active {
      color: var(--el-color-primary);
      background: transparent;
      border-color: transparent;

      &::after {
        transform: scaleX(1);
      }
    }
  }
}

.layout-tabs--card {
  .layout-tabs__list {
    gap: var(--space-2);
  }

  .layout-tabs__item {
    height: 28px;
    padding: 0 var(--space-2);
    color: var(--el-text-color-secondary);
    background: transparent;
    border-color: transparent;
    border-radius: var(--radius-xs);

    &:hover {
      color: var(--el-text-color-primary);
      background: var(--el-fill-color-lighter);
      border-color: transparent;
    }

    &.is-active {
      color: var(--el-color-primary);
      background: var(--el-color-primary-light-9);
      border-color: var(--el-color-primary-light-6);
    }
  }
}

.layout-tabs__actions {
  display: flex;
  flex-shrink: 0;
  gap: var(--space-1);
  align-items: center;
  height: 100%;
  padding-left: var(--space-2);

  .layout-tabs__action {
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 30px;
    height: 30px;
    padding: 0;
    font: inherit;
    color: var(--el-text-color-regular);
    appearance: none;
    cursor: pointer;
    background: transparent;
    border: 0;
    border-radius: var(--radius-sm);
    transition:
      color 0.15s ease,
      background-color 0.15s ease;

    &:hover {
      color: var(--el-color-primary);
      background-color: color-mix(in srgb, var(--el-color-primary) 10%, transparent);
    }

    &:focus-visible {
      outline: 2px solid var(--el-color-primary-light-5);
      outline-offset: 1px;
    }

    :deep(.el-icon) {
      color: currentColor;
      --color: currentColor;
    }

    .icon-16 {
      color: currentColor;
      background-color: currentColor;
    }
  }
}

.icon-16 {
  width: 16px;
  height: 16px;
}

.icon-14 {
  flex-shrink: 0;
  width: 14px;
  height: 14px;
  margin-right: var(--space-1);
  opacity: 0.55;

  &.el-icon {
    width: 14px;
    height: 14px;
  }
}

.layout-tabs-menu {
  position: fixed;
  z-index: 3000;
  min-width: 150px;
  padding: var(--space-1);
  margin: 0;
  font-size: var(--font-aux);
  color: var(--el-text-color-primary);
  list-style-type: none;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--radius-md);
  box-shadow: var(--el-box-shadow);

  li {
    display: flex;
    gap: var(--space-2);
    align-items: center;
    padding: var(--space-2);
    margin: 0;
    cursor: pointer;
    border-radius: var(--radius-sm);
    transition: background-color 0.15s ease;

    &:hover {
      background: var(--el-fill-color-light);
    }
  }

  &__icon {
    flex-shrink: 0;
    width: 16px;
    height: 16px;
    opacity: 0.55;
  }

  &__danger {
    &:hover {
      color: var(--el-color-danger);
      background-color: var(--el-color-danger-light-9);

      .layout-tabs-menu__icon {
        opacity: 1;
      }
    }
  }

  // & &__divider 提高选择器权重（.layout-tabs-menu .layout-tabs-menu__divider），
  // 压过上方 `.layout-tabs-menu li` 基础规则，从而不再需要 !important。
  & &__divider {
    height: 1px;
    padding: 0;
    margin-block: 5px;
    margin-inline: 8px;
    pointer-events: none;
    cursor: default;
    background-color: var(--el-border-color-lighter);

    &:hover {
      background-color: var(--el-border-color-lighter);
    }
  }
}
</style>
