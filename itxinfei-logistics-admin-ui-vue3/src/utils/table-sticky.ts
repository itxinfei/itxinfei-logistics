/**
 * 宽表横向滚动状态接线（配合 styles/page.scss 的响应式表格规则）。
 *
 * 背景：768–1279 平板档侧栏占宽后，列宽总和常超出容器，el-table 内部横滚会把最右操作列甩出视野；
 * ≤767 手机端原先还套了一层 `.page-table-wrapper` 外层滚动，和 el-table 内部滚动形成双层滚动，
 * sticky 末列会被内部 overflow 容器挡住、吸附不到视口右缘（page.scss 已取消手机外层滚动，统一到 EP wrap）。
 *
 * 给每个 `.el-table` 根节点打三个状态属性，CSS 据此决定冻结列与右缘提示：
 * - data-scrollable：内容确实超出、可以横滚（CSS 才启用末列冻结 / 右缘渐隐）
 * - data-scrolled：用户已向右滚动超过阈值（手机端滚动后才吸附末列，避免宽操作列初始占掉半屏）
 * - data-end：已滚到最右端（隐藏右缘渐隐 / 箭头）
 *
 * 桌面 ≥1280 列宽预算内不横滚（data-scrollable=false），本模块不产生任何样式副作用。
 */

const SCROLLABLE_ATTR = "data-scrollable";
const SCROLLED_ATTR = "data-scrolled";
const END_ATTR = "data-end";
const SCROLL_THRESHOLD = 4;
const BODY_WRAP_SELECTOR = ".el-table__body-wrapper .el-scrollbar__wrap";

function setBooleanAttr(table: HTMLElement, name: string, value: boolean): void {
  const next = value ? "true" : "false";
  // 仅在状态翻转时写属性，避免高频 scroll / ResizeObserver 反复触发样式重算
  if (table.getAttribute(name) !== next) {
    table.setAttribute(name, next);
  }
}

function syncTable(table: HTMLElement): void {
  const wrap = table.querySelector<HTMLElement>(BODY_WRAP_SELECTOR);
  if (!wrap) return;
  const scrollable = wrap.scrollWidth > wrap.clientWidth + SCROLL_THRESHOLD;
  const scrolled = wrap.scrollLeft > SCROLL_THRESHOLD;
  const end = scrollable && wrap.scrollLeft + wrap.clientWidth >= wrap.scrollWidth - SCROLL_THRESHOLD;
  setBooleanAttr(table, SCROLLABLE_ATTR, scrollable);
  setBooleanAttr(table, SCROLLED_ATTR, scrolled);
  setBooleanAttr(table, END_ATTR, end);
}

function resolveTable(target: EventTarget | null): HTMLElement | null {
  if (!(target instanceof HTMLElement)) return null;
  const wrap = target.closest?.(BODY_WRAP_SELECTOR) as HTMLElement | null;
  if (!wrap) return null;
  return wrap.closest(".el-table") as HTMLElement | null;
}

function syncAllTables(): void {
  document.querySelectorAll<HTMLElement>(".el-table").forEach(syncTable);
}

if (typeof document !== "undefined") {
  // scroll 事件不冒泡，用捕获阶段接收 el-table 内部滚动容器的滚动
  document.addEventListener(
    "scroll",
    (event) => {
      const table = resolveTable(event.target);
      if (table) syncTable(table);
    },
    true,
  );

  // 分页 / 查询 / 排序后表格可能复位横向位置但不触发 scroll，点击后兜底同步一次状态
  document.addEventListener(
    "click",
    () => {
      window.setTimeout(syncAllTables, 300);
    },
    true,
  );

  window.addEventListener("resize", () => {
    window.requestAnimationFrame(syncAllTables);
  });

  // 异步数据渲染、弹窗内表格挂载后尺寸才确定，用 ResizeObserver 跟随表格根尺寸重算
  const resizeObserver =
    typeof ResizeObserver !== "undefined"
      ? new ResizeObserver((entries) => {
          for (const entry of entries) {
            const table = entry.target;
            if (table instanceof HTMLElement && table.classList.contains("el-table")) syncTable(table);
          }
        })
      : null;

  const observeAllTables = (): void => {
    document.querySelectorAll<HTMLElement>(".el-table").forEach((table) => {
      resizeObserver?.observe(table);
      syncTable(table);
    });
  };

  observeAllTables();
  window.setTimeout(observeAllTables, 600);
  window.setTimeout(syncAllTables, 1600);

  // 路由切换 / 异步渲染会挂载全新的 .el-table（hash 导航不一定触发 click/resize），
  // 监听新增表格根，rAF 去抖后补 observe + 同步，保证进入页面首屏就有冻结列 / 右缘提示
  if (typeof MutationObserver !== "undefined") {
    let moQueued = false;
    const mutationObserver = new MutationObserver((mutations) => {
      if (moQueued) return;
      const hasNewTable = mutations.some((m) =>
        Array.from(m.addedNodes).some((node) => {
          if (!(node instanceof HTMLElement)) return false;
          return node.classList?.contains("el-table") || !!node.querySelector?.(".el-table");
        }),
      );
      if (!hasNewTable) return;
      moQueued = true;
      window.requestAnimationFrame(() => {
        moQueued = false;
        observeAllTables();
      });
    });
    mutationObserver.observe(document.body, { childList: true, subtree: true });
  }
}
