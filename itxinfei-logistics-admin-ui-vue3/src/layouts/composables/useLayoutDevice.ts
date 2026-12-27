import { useWindowSize } from "@vueuse/core";
import { useAppStore } from "@/stores";
import { DeviceEnum } from "@/enums/settings";

const WIDE_BREAKPOINT = 992;
export const MOBILE_BREAKPOINT = 768;

/**
 * 根据窗口宽度同步设备类型和侧边栏展开状态
 *
 * 三档断点：
 * - ≥992px：桌面宽屏，侧边栏展开（完整菜单）
 * - 768~992px：桌面窄屏，侧边栏收缩（仅图标）
 * - <768px：移动端，侧边栏完全隐藏
 */
export function useLayoutDevice() {
  const appStore = useAppStore();
  const { width } = useWindowSize();

  const isDesktop = computed(() => width.value >= MOBILE_BREAKPOINT);
  const isWideDesktop = computed(() => width.value >= WIDE_BREAKPOINT);

  watchEffect(() => {
    const device = isDesktop.value ? DeviceEnum.DESKTOP : DeviceEnum.MOBILE;

    appStore.toggleDevice(device);

    if (isWideDesktop.value) {
      appStore.openSidebar();
    } else {
      appStore.closeSidebar();
    }
  });

  return {
    isDesktop,
  };
}

/**
 * 业务列表页窄屏判定（<768 手机），断点与上方布局设备同步逻辑一致。
 * 用于手机端精简 el-table 列：次要列 v-if="!isMobile"，关键字段并入主列副标题，
 * 避免 7~11 列桌面宽表在 390 宽内只能横滑看前两列。
 */
export function useIsMobile() {
  const { width } = useWindowSize();
  return computed(() => width.value < MOBILE_BREAKPOINT);
}
