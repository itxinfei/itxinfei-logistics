/**
 * 地图覆盖物取色工具（电子围栏等 canvas 覆盖物专用）
 *
 * 百度地图 Polygon/Polyline 为 canvas 渲染，`strokeColor: "var(--brand)"` 这类写法不生效，
 * 必须取到真实色值再传入。此处统一从 CSS 自定义属性读取计算值，色值唯一来源仍是 tokens.css，
 * 不在组件里写裸色值（与 dispatch/index.vue、alarm/index.vue 的 cssVar 同口径）。
 */

/** 读取根元素上某个 CSS 变量的计算值；未定义时回退调用方给的兜底色 */
export function cssVar(name: string, fallback = ""): string {
  if (typeof window === "undefined") {
    return fallback;
  }
  const value = getComputedStyle(document.documentElement).getPropertyValue(name)?.trim();
  return value || fallback;
}

/** 围栏配色板：按 --chart-1..8 循环，颜色来自设计令牌，索引超出即循环复用 */
const FENCE_PALETTE_VARS = [
  "--chart-1",
  "--chart-2",
  "--chart-3",
  "--chart-4",
  "--chart-5",
  "--chart-6",
  "--chart-7",
  "--chart-8",
];

export interface FencePaint {
  stroke: string;
  fill: string;
}

/**
 * 第 index 个围栏的填充/描边色。
 * 相邻围栏颜色不同即可区分层级；同一索引颜色稳定，避免每次刷新视觉跳变。
 */
export function fencePaint(index: number): FencePaint {
  const name = FENCE_PALETTE_VARS[index % FENCE_PALETTE_VARS.length];
  const color = cssVar(name, "");
  // 兜底：令牌缺失时用品牌红，保证覆盖物仍可见（不静默透明）
  return { stroke: color || "#CC0029", fill: color || "#CC0029" };
}

/** 常态样式：描边清晰、填充很淡，多围栏叠加时不至于糊成一片 */
export function fenceBaseStyle(index: number) {
  const paint = fencePaint(index);
  return {
    strokeColor: paint.stroke,
    fillColor: paint.fill,
    strokeWeight: 2,
    strokeOpacity: 0.9,
    fillOpacity: 0.12,
  };
}

/** 悬停态：仅加粗描边与填充（色相不变），弱设备不支持改样式的实现会静默忽略 */
export function fenceHoverStyle(index: number) {
  const paint = fencePaint(index);
  return {
    strokeColor: paint.stroke,
    fillColor: paint.fill,
    strokeWeight: 4,
    strokeOpacity: 1,
    fillOpacity: 0.28,
  };
}
