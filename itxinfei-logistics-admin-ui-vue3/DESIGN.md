# 管理端设计规范（itxinfei-logistics-admin-ui-vue3）

> 本文件是管理端页面开发的**唯一设计依据**。三级关系（2026-12-22 理顺）：**取值真源 = 仓库根 `DESIGN.md` §2.1**（本文的 `--brand:*` 是它在本端的映射，不另立新值）；**页面规则**与《docs/需求文档/14-管理端UI规范与页面模板.md》冲突时以《14》为准；**决策出处**见《03》D-10。
> 2026-11-27 由 ui-kit 生成骨架后按项目实际值填写。

## 1. Token（写页面只准用这些变量）

### 1.1 颜色（取值真源：仓库根 `DESIGN.md` §2.1；决策：《03》D-10；下表是本端 `--brand:*` 对根 `--c-primary:*` 的映射）

| 变量 | 值 | 用途 |
|---|---|---|
| `--brand` | `#CC0029` | 心飞红主色：按钮、选中、主链接 |
| `--brand-hover` / `--brand-active` | `#A80022` / `#A80022` | 悬停 / 按压 |
| `--brand-tint` | `#FFF0F2` | 浅底：标签底、选中底 |
| `--brand-bright` | `#FF0033` | ≤1% 面积点缀，禁做按钮底色 |
| `--text-title` / `--text-body` / `--text-caption` | `#1D2129` / `#4E5969` / `#626E7E` | 标题 / 正文 / 辅助 |
| `--text-placeholder` | `#C9CDD4` | 占位、禁用 |
| `--surface-page` / `--surface-card` | `#F5F6F8` / `#FFFFFF` | 页面背景 / 卡片 |
| `--line` / `--line-strong` | `#E5E6EB` / `#C9CDD4` | 分割线 / 边框 |
| `--state-success` / `--state-warning` / `--state-danger` | `#00B42A` / `#FF7D00` / `#D93025` | 完成 / 待处理 / 异常 |

状态色映射全站统一：**待处理=warning、进行中=primary、已完成=success、异常=error**（`el-tag` type，禁手写色值）。

图表色板：`--chart-1..8` = `#CC0029 #00B42A #FF7D00 #D93025 #8E44AD #13C2C2 #FFC53D #8A93A0`。

### 1.2 间距 / 字号 / 圆角 / 阴影

- 间距：`--space-1..6,8` = `4/8/12/16/20/24/32px`（页面内边距 16、卡片间距 12、区块间距 20）。
- 字号：`--font-title 20 / --font-sub 16 / --font-body 14 / --font-aux 13 / --font-tip 12`（正文不低于 12）；超大号数字单列一组 `--font-numeral-xl 112 / -lg 84 / -md 68`，只给错误页的 404/403 编码用。
- 圆角：`--radius-xs 4 / --radius-sm 8 / --radius-md 12 / --radius-lg 16 / --radius-round 999`（xs 只给 18–24px 的键帽/角标/小徽标，卡片和面板一律 8 起）。
- 阴影：`--shadow-card`（卡片）、`--shadow-float`（弹层）、`--shadow-night`（仅深色底浮层）、`--shadow-inset-accent`（AI 改动字段的 3px 左侧标记，必须整条引用，不要拆成多值），一次只用一层不叠加。
- 图标：`--icon-xl 48`（空态大图标）；其余图标尺寸跟随所在文字的字号。
- 只属于单个组件的值（如 1920×1080 大屏画布、语言图标品牌色）在组件内声明自定义属性再用 `var()` 引用，不进 `tokens.css`。

token 定义在 `src/tokens.css`，Element Plus 主题接线在 `src/theme/lib-bridge.css`（改色只改这两处之一，禁逐页改）。

> **2026-12-21 收口**：原先 `styles/theme.scss` 与 tokens.css 重复定义 `--page-bg/--content-bg/--card-radius/--card-shadow/--space-*`，且因引入顺序 theme.scss 生效，导致文档口径（页面底 `#F5F6F8`、卡片圆角 12、`--space-9=40/--space-10=48`）与实际不符。现已全部收口到 `tokens.css`：theme.scss 只保留菜单主题变量；旧名以别名形式指向 token（`--page-bg: var(--surface-page)` 等）；`element-plus-vars.scss` 的 page/danger/info 同步对齐。改页面只认 tokens.css。

## 2. 页面骨架（《14》§3/§4，强制）

- 布局只用 Element Plus 组件：`page-container > el-card.page-content`，筛选与主操作合并为 `.page-toolbar`，表格 `.page-table-wrapper`，分页 `.page-pagination`；区块间距走全局 `--page-gap`（10px），禁页面内硬编码 px。
- **卡内块数与块间距（2026-12-21 收口，禁改回固定行数）**：`.page-content .el-card__body` 是一列纵向 flex，块数量不限（查询表单 / `el-alert` 提示条 / 工具条 / 汇总行 / 表格 / 分页 想放几个放几个），块间距只由容器 `gap` 给。
  - 页面内**不再给块写 `margin-top` / `margin-bottom`**：容器会把直接子块外边距归零（`> [class]` 抬权重，不用 `!important`），写了也是 0。
  - 历史坑：曾经是 `grid-template-rows: auto max-content auto`（只容得下 3 块），第 4 块掉进隐式行且没有间距 —— 表现为「导出区跑到分页下面」「提示条贴着表格」「合单工具条埋在表格底下」，全站 13 个页面踩过。定位口径：块顺序自上而下＝查询 → 工具条 → 表格 → 分页，工具条不许出现在表格下方。
  - 表格行多时由外层 `layout-content` 整页滚动，不裁表格；`page-table-wrapper` 不被压缩（`flex: 0 0 auto`）。
- 列表页五态齐全：加载（`v-loading`）、空（`el-empty`）、错误（`el-empty` + 重试）、超长文本（`show-overflow-tooltip`）、超多数据（分页）。表格空态统一 `page.scss` 口径（插图 64px、上下 24px），页面不要再写 `:image-size`。
- **筛选区字段宽度（2026-12-21 收口）**：宽度只写 `.field-w{N}`（100/112/120/130/140/150/160/170/180/200/220/240/260/320），定义在 `page.scss` 一处、值取 `tokens.css` 的 `--field-w-*`，**页面 `<style scoped>` 里不要再重复定义这套类**。
  - 历史坑：这套类原先散在 40 多个页面的 scoped 样式里，每页只定义自己用到的几个值；页面写了没定义的值（承运商应付写 `field-w180` 而本页只定义 150）就静默失效，字段回退到组件默认宽度，同一行出现 215 / 44 / 120 三种宽度。
  - **例外：`type="daterange"` 的日期范围选择器不吃宽度类**（Element 固定 350px，两段日期要这个宽度），不要给它写 `field-w*`，写了不生效反而误导。
- 反馈统一：`ElMessage`（成功/失败）、`ElMessageBox.confirm`（危险操作确认）、`el-pagination`（page/pageSize 驼峰）。
- 列对齐（2026-12-16 全站统一，禁改回）：**所有 `el-table-column` 一律写 `align="center"`**，文本、枚举、数字、金额、操作列同一条规则，不按列类型分叉。表头跟随 `align` 自动居中，不再单独写 `header-align`。
  - **禁写 `align="left"` / `align="right"`**，也不靠全局 CSS 兜底：`page.scss` 与 `element-plus-overrides.scss` 均未设 `text-align`，漏写 `align` 的列会退化成 Element 默认左对齐，与相邻列错位。
  - 例外仅 `type="selection" / "index" / "expand"` 列，可不写 align。
  - 操作列写 `align="center"`，**不默认加 `fixed="right"`**（1280 宽下横向滚动会把操作列甩出去）。
  - 存量基线：全站 77 个含表页面、660 个数据列已于 2026-12-16 按此口径改造完毕（377 列改动），新增页面照此写。
- 请求统一走 `src/utils/request`（头字段 `token`，`code!==0` 判失败），禁裸 fetch。
- 菜单路由由后端动态下发（D-42）：新页面必须在 `sys_menu` 登记路由与按钮权限码并绑角色。

## 3. 禁止清单

渐变文字、紫蓝渐变按钮、毛玻璃、emoji 当图标、假状态徽章与闪烁小圆点、卡片套卡片超两层、左侧彩色竖条强调、所有元素同一圆角、编造数据冒充真实、模板内联 `style="...""`、`:deep()` 穿透压组件、`!important`。

## 4. 存量说明

既有页面仍引用 `src/styles/theme.scss`（`--page-bg`/`--page-gap`/`--card-radius`）与 `element-plus-vars.scss`，属历史口径，本次只在新增/改造页面执行本规范，不做全量回迁（存量审计得分 66/100，只改当前屏）。
