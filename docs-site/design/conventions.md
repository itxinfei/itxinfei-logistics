# 工程约定

参与本项目开发前需要遵守的约定。这些不是建议，是仓库里已经在执行的规则。

## 分支

- 主分支固定 `master`
- **禁止 `main`**，也禁止两个分支并存
- 功能开发走特性分支，合并回 `master`

## 版本基线（冻结）

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 25 | 根 `pom.xml` |
| Spring Boot | 4.0.10 | |
| Spring Cloud | 2025.1.5 | |
| Spring Cloud Alibaba | 2025.1.0.0 | |
| Node.js | **24.16.0** | 管理端 `engines` 强制 ≥ 24.16.0，版本号写全，不写 24 或 26.x |

升级上述任何一项都需要单独评审，不允许顺手升级。

## 命名

| 对象 | 规则 | 示例 |
| --- | --- | --- |
| 前端包名 | `itxinfei-<业务>-<端>` | `itxinfei-logistics-admin-ui` |
| Maven 模块 | `itxinfei-logistics-<域>` | `itxinfei-logistics-oms` |
| 中文显示名 | 以「心飞」开头 | 心飞物流 TMS |
| 邮箱 | `itxinfei@gmail.com` | 提交、配置、文档统一 |

历史代号（`pd-`、`xf*`）属于旧名，新代码不要沿用。

## 前端 UI 三条铁律

### 1. 只用 token，不写字面量

```scss
// 禁止
color: #FF0033;
padding: 18px;
border-radius: 10px;

// 正确
color: var(--brand);
padding: var(--space-4);
border-radius: var(--radius-md);
```

例外：token 定义文件本身（`tokens.*` / `variables.*` / `theme/*` / `src/style(s)/`）。

### 2. 不跟组件库打架

- TDesign 覆盖 `--td-*`，Element Plus 覆盖 `--el-*`
- 禁止新增 `:deep()` 与 `!important`
- 组件不够用就在项目内包一层，不改库源码

### 3. 先规范后页面

- 项目根必须有 `DESIGN.md`
- 没设计规范不允许直接写页面
- 同一任务只用一个显式调用的设计 skill

## 前端质量门禁

```bash
pnpm ui:check          # 检查裸值、!important、token 使用
pnpm lint              # eslint + prettier + stylelint
pnpm type-check        # vue-tsc --noEmit
```

交付前必须跑通，且新增裸值为 0。

## 后端约定

| 项 | 约定 |
| --- | --- |
| 状态变更 | 必须走 `service-state` 状态机，禁止裸 `setStatus()` |
| 并发控制 | CAS 版本号，不用悲观锁堆在业务层 |
| 跨服务调用 | 只走 `service-api` 的 Feign 契约，不跨库查表 |
| 异常 | 统一 `GlobalExceptionHandler`，业务异常用自定义 `BizException` |
| 响应 | 统一 `{code, msg, data}` 结构 |
| 日志 | 关键节点带 traceId，禁止打印密码与 token |

## 提交规范

采用 Conventional Commits + commitlint：

```text
feat(oms): 支持订单拆单
fix(work): 修复签收状态并发覆盖
docs(readme): 补充部署说明
refactor(common): 抽出统一响应体
```

- 类型：`feat` / `fix` / `docs` / `refactor` / `test` / `chore`
- 范围：模块名（`oms` / `work` / `base` / `admin` / `docs`）
- 一个提交只做一件事

## 文档

- 未经明确要求不新建 `.md` 文档，避免文档泛滥
- 规则真源集中在一处，不要在多处复制同一规则
- 对外文档与本目录（`docs-site/`）保持同步

## 安全

- 仓库里不提交真实密码、密钥、token、内网地址
- 示例配置用占位符（`<改成你的密码>`）
- 生产库数据导出必须脱敏
