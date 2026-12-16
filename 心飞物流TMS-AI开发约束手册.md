# 心飞物流TMS · AI 开发约束手册

| 项 | 内容 |
|---|---|
| 版本 | v1.0 |
| 生效日期 | 2026-12-16 |
| 适用仓库 | `itxinfei-logistics`（GitHub/Gitea，默认分支 `master`） |
| 适用对象 | 需求产品经理、架构师、后端开发、测试 四个 AI Agent，以及人工 Review |
| 文档性质 | **AI 行为约束层**：只规定"谁能动什么、动之前必须确认什么、动完必须交什么"，不复制真源内容 |
| 不适用范围 | 部署侧运维手册、建库与种子脚本（按仓库口径不在本仓库分发） |

---

## 0. 使用说明

### 0.1 约束标记（grep 锚点）

全文每条硬约束都以标记开头，便于检索与 CI/脚本卡口。

| 标记 | 含义 | AI 必须做的动作 |
|---|---|---|
| `[MUST]` | 强制要求 | 未做到即视为任务未完成，不得报告"已完成" |
| `[MUST-NOT]` | 明令禁止 | 已发生则立即停止、回滚该改动，并在回复首行声明 |
| `[ASK]` | 必须先问人 | 停下，用提问模板（§8.2）确认，不得自行假设后继续 |
| `[READ-ONLY]` | 只读任务模式 | 只允许读取文件与只读 git，禁止任何写盘与构建 |
| `[GATE]` | 门禁 | 交付前必须跑通，并贴出命令与结果 |
| `[EVIDENCE]` | 证据 | 必须给出可复核的命令、输出、截图或 CI 链接 |

检索示例：

```bash
grep -n "\[MUST-NOT\]" 心飞物流TMS-AI开发约束手册.md
grep -n "\[ASK\]"       心飞物流TMS-AI开发约束手册.md
grep -n "^| R-"         心飞物流TMS-AI开发约束手册.md   # 红线清单
grep -n "^| S-"         心飞物流TMS-AI开发约束手册.md   # 必须问人的情形
```

### 0.2 效力顺序与冲突处理

| 优先级 | 来源 | 说明 |
|---|---|---|
| 1 | 用户当轮明确指令 | 与安全/法律冲突时拒绝并说明 |
| 2 | 仓库真源文件 | `DESIGN.md`（设计令牌）、`itxinfei-logistics-service-state`（状态机）、根 `pom.xml`（版本）、`.nvmrc`（Node）、`CONTRIBUTING.md`（提交与模块归属）、`.gitea/workflows/*`（门禁事实） |
| 3 | 本手册 | 仅约束 AI 行为，不覆盖真源 |
| 4 | 单个 Agent 的角色提示词 | 与本手册冲突时以本手册为准 |

- `[MUST]` 本手册与真源文件冲突时，以真源为准，并**必须**把冲突登记进 §9.2，不得静默择一执行。
- `[MUST]` 两份真源文件互相冲突时，**必须** `[ASK]`，不得按"哪个方便"选。
- `[MUST-NOT]` 以"手册没写"为由跳过 `CONTRIBUTING.md` 或 CI 门禁。

### 0.3 本手册管什么 / 不管什么

| 管 | 不管 |
|---|---|
| AI Agent 的可写范围、只读边界 | 人类开发者的绩效考核 |
| 红线文件的改动前置条件 | 真源文件的具体色值、状态码（只引用路径） |
| 构建/测试/证据的最低要求 | 部署机器的运维操作细节 |
| 需求未锁定时的行为 | 商业授权与合同条款（见 `COMMERCIAL-AGREEMENT.md`） |

---

## 1. 角色与权限边界

### 1.1 角色权限矩阵

| 角色 | 可写路径 | 只读范围 | 绝对禁止 | 默认交付物 |
|---|---|---|---|---|
| 需求产品经理 | `docs/需求文档/**`、`docs/wiki/**` | 全部代码与配置 | `**/src/**`、`pom.xml`、`package.json`、`.gitea/**`、`deploy/**` | 需求锁定卡、验收标准、变更记录 |
| 架构师 | `docs/**` 下的架构/影响面文档；经授权的一次性 ADR | 全部代码与配置 | 业务 `src/**`、`service-api` 代码、`service-state` 代码、`DESIGN.md` | 模块影响面分析、契约变更提案、红线判定 |
| 后端开发 | 被分配模块的 `src/main/**`、`src/test/**`、该模块 `pom.xml` | 其他全部模块 | `DESIGN.md`、`service-state` 实现、`service-api` 契约、前端 `src/**`（除非同一需求明确包含前端） | 代码 + 单测 + 自测证据 |
| 测试 | `src/test/**`、`docs/测试报告/**` | 全部业务实现 | `src/main/**`（禁止为让测试变绿改实现）、`pom.xml` 依赖版本、状态机定义 | 测试用例、执行报告、缺陷单 |

- `[MUST]` 每个 Agent 的写入必须落在上表"可写路径"内；越界即视为违规，需回滚。
- `[MUST]` 架构师与需求产品经理默认处于 `[READ-ONLY]`；只有"写文档/写提案"被明确点名时才解除。
- `[MUST-NOT]` 测试角色修改 `src/main/**` 来迁就用例；发现实现缺陷只能出缺陷单。
- `[MUST-NOT]` 任何角色以"顺手修一下"为由触碰非本需求文件。

### 1.2 只读任务的判定

任务描述出现下列任一语义，即判定为 `[READ-ONLY]`，无需再问：

| 触发词 | 示例 |
|---|---|
| 核查 / 调研 / 盘点 / 评估 | "核查 service-api 有哪些 Feign 契约" |
| 影响面 / 涉及哪些模块 / 能不能 | "评估改状态机的影响面" |
| 是否 / 为什么 / 现状 / 有没有 | "是否存在跨模块写表" |
| 输出结论 / 只分析 / 先看 | "先看下网关怎么注入租户" |

- `[MUST]` 只读任务结束必须输出一句"未修改工作区"，并附 `git status --short` 为空的证据。
- `[MUST-NOT]` 只读任务中运行 `mvn`、`pnpm install/build`、`npm`、`docker`、任何数据库客户端写语句——这些都会产生写盘或副作用。
- `[MUST-NOT]` 只读任务中执行 `git checkout` / `git switch` / `git stash` / `git fetch` 改变工作区或引用状态的操作。

### 1.3 命令白名单 / 黑名单

| 类别 | 允许 | 禁止 |
|---|---|---|
| Git（只读） | `git status`、`git log`、`git show`、`git diff`、`git rev-parse`、`git ls-files`、`git branch --list` | `git add/commit/push/fetch/pull/checkout/switch/reset/clean/stash/restore/tag/rebase/merge/cherry-pick` |
| 文件 | `Read`、`Grep`、`Glob`、`LS` | 任何写文件（只读任务） |
| 构建 | 读取已有 `target/`、`dist/` 产物与 CI 日志 | 触发新构建（写盘） |
| 数据库 | 读取已存在的测试报告/文档 | `UPDATE/DELETE/INSERT/ALTER/DROP`、`mysqldump` 回灌 |

- `[MUST]` 读历史版本一律用 `git show <ref>:<path>`，不得用 `git checkout <ref>` 切工作区。
- `[MUST]` 任务结束时仓库**必须**处于有效本地分支，禁止遗留 detached HEAD、未完成 merge/rebase/bisect。

---

## 2. 红线文件与模块

### 2.1 红线清单

| ID | 红线对象 | 事实位置（已核实） | 为什么是红线 | 改动前置条件 |
|---|---|---|---|---|
| R-01 | 设计令牌真源 | 根 [DESIGN.md](file:///workspace/itxinfei-logistics-edugtk9m/DESIGN.md)；管理端 `itxinfei-logistics-admin-ui-vue3/src/tokens.css`；移动端 `itxinfei-logistics-mobile/shared/styles/tokens.scss` | 全站颜色/字号/间距/圆角/阴影唯一定义，各端只能映射 | 先改 `DESIGN.md` → 同步各端令牌 → `pnpm ui:check` / `pnpm check:ui` 通过 → 桌面+手机截图；新增色值一律 `[ASK]` |
| R-02 | 订单状态机唯一真源 | [StateTransitionValidator.java](file:///workspace/itxinfei-logistics-edugtk9m/itxinfei-logistics-service-state/src/main/java/com/itxinfei/logistics/state/StateTransitionValidator.java#L18-L25) | 8 个状态域：订单（`OrderStatusTransitions`）+ 7 张流转图（运单状态 / 运单调度状态 / 运输任务 / 取派件任务 / 配载方案 / 异常理赔 / 运费审批）；oms、work 共用 | 变更单（旧图→新图、全部 `setStatus` 调用点、正反例用例）→ `[ASK]` → 跑 `StateTransitionValidatorTest` |
| R-03 | Feign 契约 | `itxinfei-logistics-service-api/**`（含 `ConfigFeign` 与 fallback） | 4 个端 BFF + 各微服务共用的跨服务契约 | 下游调用方清单 + 兼容策略（只增不改；新增字段可空、新增方法给默认实现）→ 全量 `mvn clean install` → `[ASK]` |
| R-04 | 网关鉴权注入 | [ForwardSameTokenFilter.java](file:///workspace/itxinfei-logistics-edugtk9m/itxinfei-logistics-gateway/src/main/java/com/itxinfei/logistics/gateway/filter/ForwardSameTokenFilter.java#L28-L58) | 先剥离客户端伪造的 `tenantId`/`userid`，再按 token-session 重注；注入 `Same-Token` 堵直连子服务 | 安全评审 + 401/403/伪造租户三组用例 → `[ASK]` |
| R-05 | 模块归属 | `CONTRIBUTING.md` §3 第 30 行 | 禁止跨模块写业务，避免职责腐化 | 确认目标表/接口的归属模块（§2.2）；跨模块只能走 `service-api` |
| R-06 | `itxinfei-logistics-monolith` 已停用 | 根 `pom.xml` 第 36 行仍聚合 `<module>itxinfei-logistics-monolith</module>` | 停用但未摘除，改动会污染构建与部署口径 | `[MUST-NOT]` 任何改动；先 `[ASK]` 确认口径 |
| R-07 | 共享库 | `itxinfei-logistics-common`、`itxinfei-logistics-service-api`、根 `pom.xml` | CI 命中即触发后端全量收敛部署 | 按全量回归对待：`mvn clean install` + 全量 `mvn test` + `[ASK]` |
| R-08 | 部署编排 | `deploy/**`、`.gitea/workflows/**`、`.github/workflows/**` | 影响发布与门禁本身 | `[MUST-NOT]` AI 自行修改；`[ASK]` 并说明"为什么不改门禁也能通过" |
| R-09 | 动态配置语义 | [DynamicConfigService.java](file:///workspace/itxinfei-logistics-edugtk9m/itxinfei-logistics-common/src/main/java/com/itxinfei/logistics/common/config/dynamic/DynamicConfigService.java#L17-L37) | 读取优先级与 30s 缓存是全站生效语义 | 改优先级/TTL/租户口径 `[ASK]`；新增键按 §5.5 登记 |
| R-10 | 认证头字段 | `CONTRIBUTING.md` §3 第 27 行：请求头为 `token`（非 `Authorization`） | 四端与网关、子服务串成一条链 | `[MUST-NOT]` 新增 `Authorization` 并行口径 |

- `[MUST]` 触及 R-01～R-10 任一文件，回复中必须显式写出红线条目编号与已满足的前置条件。
- `[MUST-NOT]` 以"只改一行/只改注释"为由跳过前置条件——红线按文件判定，不按改动行数判定。

### 2.2 模块归属与表归属（由 `@TableName` 实测）

| 模块 | 职责 | 拥有表前缀 / 表 | 禁止 |
|---|---|---|---|
| `gateway` | 路由、限流、Same-Token 与 `tenantId`/`userid` 注入 | 无表 | 写业务逻辑、访问数据库 |
| `auth` | 登录、会话、租户、菜单、字典、站点、组织、公告 | `sys_*`（`sys_user/role/menu/tenant/app/config/dept/dict_*/notice*/notify_record/operation_log/org/station/license_usage`）、`dict_area` | 订单/运单业务 |
| `base` | 基础资料：承运商、车辆、线路、货物类型、司机证照 | `base_*` | 订单/任务状态推进 |
| `oms` | 订单、计费、结算、开票、理赔、POD、EMS 分拣 | `oms_*`、`ems_*`、`customer_credit`、`payment_order` | 运单执行与轨迹采集 |
| `work` | 作业：运单、运输任务、取派件任务、配载、司机结算 | `work_*` | 调度算法、订单计费 |
| `dispatch` | 调度：线路缓存、订单分类、调度任务、异常派单、事件发件箱 | `disp_*`、`event_outbox`、`sys_message_template`、`sys_operation_log` | 直接改订单金额 |
| `user` | 会员与地址簿 | `member_*` | 员工账号（属 `auth` 的 `sys_user`） |
| `netty` | GPS 轨迹接入、告警、归档 | `iot_*` | 业务单据主表 |
| `file-server` | 附件 | `attachment` | 业务表 |
| `web-manager` / `web-customer` / `web-courier` / `web-driver` | 四端 BFF 聚合 | 无自有表 | **禁止直连数据库写业务表** |
| `service-api` | Feign 契约与 DTO | 无表 | 业务实现 |
| `service-state` | 状态机唯一真源 | 无表 | 持久化、HTTP 入口 |
| `optimizer` / `aggregation` | 算法与聚合 | 本次未发现 `@TableName` 映射 | 写他人表 |

- `[MUST]` 写表前先在上表确认归属；表不在归属模块内即视为跨模块写业务表。
- `[MUST-NOT]` 在 BFF（`web-*`）里新增 Mapper 或 SQL 直写业务表。
- `[MUST]` `sys_operation_log` 被 `auth` 与 `dispatch` 双模块映射，属已知共享写路径；改其结构或写入时机必须 `[ASK]`。
- `[MUST]` `event_outbox` 归 `dispatch`；其他模块只能通过 `common` 的 `EventPublisher` 发布，禁止直写该表。

### 2.3 共享库的"放大效应"

| 改动位置 | CI 判定 | 实际后果 |
|---|---|---|
| 单个业务模块 | 只部署该服务 | 影响可控 |
| `itxinfei-logistics-common` / `service-api` / 任意 `pom.xml` | `build-check.yml` 判定 `lib=1` → `SERVICES=ALL` | 14 个后端服务全量滚动 |
| `deploy/**`、`.gitea/**` | `other=1` → 后端全量 + 前端四端全量 | 全站发布 |

- `[MUST]` 动共享库前，把验证标准提升到"全量 `mvn clean install` + 全量 `mvn test`"。
- `[MUST-NOT]` 在共享库里塞只服务单一模块的临时逻辑。

### 2.4 已停用 / 存疑模块

| 对象 | 事实 | 约束 |
|---|---|---|
| `itxinfei-logistics-monolith` | 仍在根 `pom.xml` 聚合，但团队口径已停用 | `[MUST-NOT]` 改动；`[ASK]` 是否从聚合中摘除 |
| 模块计数口径 | 根 `pom.xml` 聚合 16 个 `<module>`（含 monolith）；团队口径为 15 个模块 | `[MUST]` 写文档时注明"15 个（不含 monolith）"，避免统计打架 |

---

## 3. 允许与禁止操作

### 3.1 Git 操作

| ID | 硬约束 | 复核方式 |
|---|---|---|
| G-01 | `[MUST-NOT]` 使用 `git add -A`、`git add .`、`git add --all` | 提交前 `git diff --cached --name-only` 逐行核对 |
| G-02 | `[MUST]` 只按点名文件 `git add <path1> <path2>`，一次提交只做一件事 | `git status --short` 中不得出现非本需求文件 |
| G-03 | `[MUST-NOT]` 提交无关文件：格式化全量、`dist/`、`target/`、`node_modules/`、截图、临时脚本、`.env` | `git diff --cached --stat` |
| G-04 | `[MUST-NOT]` 未经用户明确授权执行 `git commit`、`git push`、`git tag` | 授权需逐次给出，上轮授权不延续 |
| G-05 | `[MUST-NOT]` `git push --force` / `--force-with-lease` 到 `master` | 任何情况 |
| G-06 | `[MUST-NOT]` `git reset --hard`、`git clean -fd` 清掉他人未提交改动 | 需要撤销时用 `git revert` 或逐文件 `git checkout -- <path>` |
| G-07 | `[MUST]` 提交信息遵守 `type(scope): 描述`，`type` ∈ feat/fix/docs/refactor/test/chore，`scope` 用模块名，中文描述 | `CONTRIBUTING.md` §2 |
| G-08 | `[MUST-NOT]` 绕过 hooks（`--no-verify`）或跳过 commitlint | 钩子报错必须修根因 |
| G-09 | `[MUST-NOT]` 把仓库留在 detached HEAD / 未完成 merge / rebase 状态 | `git symbolic-ref -q HEAD` 有输出 |

### 3.2 数据、dump 与 PII

| ID | 硬约束 | 依据 |
|---|---|---|
| G-10 | `[MUST-NOT]` 把整份 `mysqldump` 直接回灌；dump 默认含 `DROP TABLE IF EXISTS`，回灌即清表 | 《69-全系统端到端测试执行报告》§事故复盘（第 173–183 行）已发生一次清空 `oms_order`、`work_pickup_dispatch_task`、`work_task_transport` |
| G-11 | `[MUST]` 备份必须用 `--no-create-info` 或手工提取 `INSERT` 段；回灌前先 `grep -c "DROP TABLE\|CREATE TABLE"` 确认 | 同上 |
| G-12 | `[MUST]` 改数据前先 `SELECT` 留存目标行原值，写进交付证据 | 同事故"改数据前先留存目标行并记录原值" |
| G-13 | `[MUST-NOT]` 在代码、测试、文档、截图、Issue 中出现真实手机号、身份证、详细地址、真实运单号 | `SECURITY.md` 安全基线；仓库不携带真实凭据 |
| G-14 | `[MUST]` 展示/日志中的收件人信息走 `SensitiveMasker` 脱敏；新增打印敏感字段视为缺陷 | `common/.../SensitiveMasker.java` |
| G-15 | `[MUST-NOT]` 把生产库导出、生产日志、`.env`、密钥、私钥入库；CI 有私钥扫描硬卡口 | `build-check.yml` 密钥扫描步骤 |
| G-16 | `[MUST-NOT]` 提交 `*.sql` 变更；CI 的 DB 门禁命中 `*.sql` 直接中止自动部署 | `build-check.yml` DB 变更门禁 |

### 3.3 状态机与 `status`

| ID | 硬约束 |
|---|---|
| G-17 | `[MUST]` 所有状态流转必须经 `StateTransitionValidator` 校验后再落库；`service-state` 是唯一真源 |
| G-18 | `[MUST-NOT]` 在业务模块另写 `if (status == x) status = y` 判断或第二张流转表（真源注释明确"禁止在任何业务模块另写状态判断"） |
| G-19 | `[MUST-NOT]` 用 `UPDATE ... SET status = ?`、`updateById` 直改状态字段；必须走校验器 + 业务方法 |
| G-20 | `[MUST-NOT]` 在手写代码或前端里出现状态数字字面量（如 `status = 3`）；必须引用共享枚举常量（`CONTRIBUTING.md` §3 第 28 行） |
| G-21 | `[MUST-NOT]` 用 `sys_config` 开关绕过状态机（例如"打开就允许任意跳转"） |
| G-22 | `[MUST]` 新增/修改流转边必须同时补：正向用例、非法跳变用例、终态不可流出用例 |

### 3.4 跨模块与跨表

| ID | 硬约束 |
|---|---|
| G-23 | `[MUST-NOT]` 在 A 模块的 Mapper/Service 里写 B 模块拥有的表（归属见 §2.2） |
| G-24 | `[MUST-NOT]` 跨模块直接依赖对方 `impl`/`Mapper`；只能经 `service-api` 的 Feign 契约 |
| G-25 | `[MUST-NOT]` 为图省事在 `common` 里写业务表访问 |
| G-26 | `[MUST-NOT]` 绕过网关直连微服务；所有请求走 `http://<host>:8760/api` + 端前缀（`CONTRIBUTING.md` §3 第 26 行） |

### 3.5 依赖、配置与前端样式

| ID | 硬约束 |
|---|---|
| G-27 | `[MUST]` 前端只用 `pnpm`；`preinstall` 有 `only-allow pnpm`，用 npm/yarn 装依赖会直接失败 |
| G-28 | `[MUST-NOT]` 未经授权升级/降级根 `pom.xml` 依赖版本、Spring 全家桶版本 |
| G-29 | `[MUST-NOT]` 页面出现裸 `hex` 色值、标尺外 `px/rpx`、`!important`、内联 `style="..."`、`:deep()` 压组件（`DESIGN.md` §10） |
| G-30 | `[MUST-NOT]` 用"下调 `ui-style-baseline.json` / `guard-baseline.json`"把新写裸值洗成存量；基线是债务清单，不是许可证 |
| G-31 | `[MUST-NOT]` 为让门禁变绿而修改门禁脚本、基线文件、CI 容器或 `engines` |
| G-32 | `[MUST]` cron / 阈值 / 地图 Key 一律外化配置，禁止硬编码（`CONTRIBUTING.md` §3 第 29 行） |

---

## 4. 构建与测试

### 4.1 工具链事实（以真源为准）

| 项 | 事实 | 真源 |
|---|---|---|
| JDK | **25** | 根 `pom.xml` 第 41 行 `<java.version>25</java.version>` |
| Spring Boot | 4.0.10 | 根 `pom.xml` |
| Spring Cloud / Alibaba | 2025.1.5 / 2025.1.0.0 | 根 `pom.xml` 第 43–44 行 |
| Maven | 3.9+，多模块，**无 `mvnw`** | 根目录无 wrapper |
| Node | **24.16.0** | `.nvmrc` |
| 包管理 | pnpm（三端 monorepo + admin）；管理端 `engines.node >=24.16.0`、`npm >=11` | `itxinfei-logistics-admin-ui-vue3/package.json` |
| 管理端构建 | `pnpm build` = `vue-tsc --noEmit && vite build` | 同上 |
| 网关端口 | 8760 | `CONTRIBUTING.md` §3 |

- `[MUST]` 版本冲突时以 `pom.xml` / `.nvmrc` 为准，不以 `CONTRIBUTING.md` §1 的旧口径（JDK 21、Node 20+、pnpm 10+）为准。
- `[MUST-NOT]` 新增 `mvnw` 或改用 npm/yarn。

### 4.2 CI 现状（Gitea Actions 为准）

| 工作流 | 触发 | 实际门禁内容 |
|---|---|---|
| `.gitea/workflows/build-check.yml` | push `master`（`paths-ignore`：`docs/**`、`**/*.md`、`LICENSE`、`.gitignore`）+ 手动 | ① 私钥扫描（命中即失败）② `mvn -B clean install -T 1C -Dmaven.test.skip=true` ③ `mvn test -T 1C -pl oms,dispatch,work,netty`，**4 模块之外出现新测试文件则自动回退全量 `mvn test`** ④ 自动部署（diff 含 `*.sql` 即中止） |
| `.gitea/workflows/build-check-fe.yml` | push `master` 且改动 `itxinfei-logistics-admin-ui-vue3/**` 或 `itxinfei-logistics-mobile/**` | ① `pnpm run check:ui`（自检 12 条 + 基线闸门）② admin `pnpm type-check` + `pnpm build` ③ 移动三端 `build:driver/courier/customer` ④ `pnpm audit` 告警不阻断 |
| `.gitea/workflows/sca.yml` | 仅手动 | Enforcer 依赖基线 + OWASP Dependency-Check + CycloneDX SBOM |
| `deploy-backend.yml` / `deploy-frontend.yml` | 仅手动 | 滚动部署、探活失败自动回滚 `PREV` |
| `.github/workflows/deploy-cf-pages.yml` | GitHub 侧 | **只有官网 Pages 部署，GitHub 侧无编译门禁** |

- `[MUST]` 判断"门禁会不会拦住我"时，以 `.gitea/workflows/*` 为准，不以 PR 模板自测项为准。
- `[MUST]` 状态机测试的有效性依赖"漏测兜底"：`service-state` 不在 4 模块白名单内，其测试文件会触发全量回退，因此 `StateTransitionValidatorTest` 仍在门禁内；**禁止**把该测试挪进白名单模块来"提速"。
- `[MUST-NOT]` 在 `docs/**` 之外的目录放纯文档逃避构建——`paths-ignore` 只认路径，不认内容。

### 4.3 改动 → 必跑命令矩阵

| 改动类型 | 必跑（`[GATE]`） | 附加要求 |
|---|---|---|
| `service-state` 任意改动 | `mvn -B -pl itxinfei-logistics-service-state -am test` | 必附正例+非法跳变+终态用例 |
| `oms` / `work` / `dispatch` / `netty` | `mvn -B -pl <module> -am test` | 触状态流转需贴 `StateTransitionValidatorTest` 结果 |
| `common` / `service-api` / 任意 `pom.xml` | `mvn -B clean install -T 1C`（不带 `-Dmaven.test.skip`） | 视为全量回归；`service-api` 必须 `install` 让下游能编译 |
| `gateway` / `auth` | `mvn -B -pl <module> -am test` | 手工验证：无 token→401、越权→403、伪造 `tenantId`/`userid` 头被剥离 |
| 新增/修改 Feign 方法 | 全量 `mvn -B clean install` | 列出全部调用方与 fallback 处理 |
| 管理端页面/样式 | `pnpm install && pnpm type-check && pnpm build && pnpm ui:check` | 桌面 1280/1366/1440/1920 + 手机 375/390 截图 |
| 移动端共享 `shared/**` | `pnpm check:ui && pnpm build:driver && pnpm build:courier && pnpm build:customer` | 三端都要构建 |
| 移动端单端 | `pnpm check:ui && pnpm build:<端>` | 仍要过 UI 卡口 |
| 纯文档 `*.md` | 无构建 | 仍需人工评审；不得夹带代码 |
| `*.sql` / DDL | **不跑自动部署**，转人工审批 | 必须给备份与回滚脚本；`db_approved=true` 才可手动部署 |
| 依赖版本 / 新增中间件 | 全量 `install` + 手动跑 `sca.yml` | `[ASK]` |

### 4.4 可直接复制的门禁命令

```bash
# 后端：全量安装（等价 CI 编译门禁）
mvn -B clean install -T 1C -Dmaven.test.skip=true

# 后端：状态机单测
mvn -B -pl itxinfei-logistics-service-state -am test

# 后端：有测试的四个模块（与 CI 收窄口径一致）
mvn -B test -T 1C -pl itxinfei-logistics-oms,itxinfei-logistics-dispatch,itxinfei-logistics-work,itxinfei-logistics-netty

# 管理端
cd itxinfei-logistics-admin-ui-vue3 && pnpm install && pnpm type-check && pnpm build && pnpm ui:check

# 移动端三端
cd itxinfei-logistics-mobile && pnpm install && pnpm check:ui && pnpm build:driver && pnpm build:courier && pnpm build:customer
```

### 4.5 门禁红灯处理

| 现象 | 允许的处理 | 禁止的处理 |
|---|---|---|
| `ui:check` 报新增裸值 | 改回 token 变量 | 下调基线、改守卫脚本 |
| `check:ui` 报违规数上升 | 修当前改动引入的违规 | 调 `guard-baseline.json` 快照 |
| ArchUnit（`dispatch` 的 `ModuleArchitectureTest`）失败 | 按分层红线调整依赖方向 | 改测试断言 |
| 单测失败 | 修实现或补正确用例 | `@Disabled`、删断言、`-Dmaven.test.skip` |
| CI 容器版本与 `engines` 不匹配 | `[ASK]` 让 owner 决定 | AI 自行改 CI 镜像/`engines` 让它变绿 |

---

## 5. 配置与租户

### 5.1 `sys_config` 动态配置读取链

| 层级 | 内容 | 事实 |
|---|---|---|
| ① 本地缓存 | 每个 key 独立缓存 | 命中即返回，未过期不查库 |
| ② `sys_config` | `tenant_id = 0` 且 `status = 1`，`is_sensitive = 1` 时 AES 解密 | `DynamicConfigService` 第 32–37 行 |
| ③ `Environment` | yml / 环境变量 / `-D` | 库中无启用项或值为空时回落 |

- `[MUST]` 业务读取动态参数只能经 `DynamicConfigService`（`get/getInt/getDouble/getLong/getBoolean/evict`）。
- `[MUST-NOT]` 在业务模块自写 SQL 直读 `sys_config`，或跨模块直接依赖 `auth` 的 Mapper。
- `[MUST-NOT]` 依赖 Redis / MQ 做配置下发——该设计明确"不依赖 Redis / MQ"，未引 Redis 的服务也要可用。
- `[MUST]` 第三方凭据（AK 等）调用失败时必须调 `evict(key)` 立即丢缓存重读，不得等自然过期。

### 5.2 30 秒 TTL 与生效语义

| 项 | 事实 | 约束 |
|---|---|---|
| 缓存 TTL | 默认 30s，键 `xinfei.config.cache-ttl-seconds` | `[MUST]` 对外表述为"最长 30s 内全网生效" |
| 生效边界 | 不是实时推送 | `[MUST-NOT]` 在验收标准里写"立即生效" |
| 测试 | 改配置后需等待或显式 `evict` | `[MUST-NOT]` 用 `sleep 31` 碰运气；`[MUST]` 在测试里显式 `evict(key)` |
| 敏感配置密钥 | `xinfei.config.crypto-key`，dev 有内置默认值，生产必须环境变量 `XINFEI_CONFIG_CRYPTO_KEY` 覆盖 | `[MUST-NOT]` 把生产密钥写进代码或文档 |

### 5.3 租户 0 回落风险

| 环节 | 事实 | 风险 |
|---|---|---|
| 网关 | `ForwardSameTokenFilter` 先 `remove` 客户端 `tenantId`/`userid`，再按 token-session 重注 | 不剥离时：自带 `tenantId:1` 覆盖真实租户，配合"无 header 回落 tenant 0"形成越权读——注释明确这是"真实漏洞，非理论" |
| 下游 | 多租户插件收不到 `tenantId` 时回落租户 0 | 字典/档案查询恒空；非 0 租户单据"任务成功但什么都没做" |
| 后台线程 | MQ 消费 / 定时任务无登录态 | 不设租户即按 0 处理，扫描跨租户数据会漏 |
| Feign | `RequestHeaderInterceptor` / `SameTokenRequestInterceptor` 透传 `userid`/`tenantId`/`token` | 断链即回落 0 |

- `[MUST-NOT]` 信任客户端传入的 `tenantId`/`userid` 头；只信 token-session 重注结果。
- `[MUST]` 定时任务 / MQ 消费者 / `@Async` 线程入口必须 `TenantContextHolder.setTenantId(...)`，并在 `finally` 中 `clear()`（防线程复用串租户）。
- `[MUST]` 确需跨租户扫描时，必须显式规避租户插件并在代码注释写明原因与范围（现有样例：`OmsExceptionClaimMapper`、`ClaimOverdueEscalationServiceImpl`）。
- `[MUST]` 涉及租户的改动必须给三组证据：租户 0、租户 N、无租户头。
- `[MUST-NOT]` 用"补一条兜底查 tenant 0"掩盖租户头丢失问题。

### 5.4 Nacos 的边界

| 事实 | 约束 |
|---|---|
| 15 个服务 `application.yml` 均 `optional:nacos:<service>.yml`，且均未配置 `refresh-enabled` | `[MUST]` 把 Nacos 当**启动期配置来源 + 注册中心** |
| 全仓 0 处 `@RefreshScope` | `[MUST-NOT]` 新增 `@RefreshScope` 或依赖 Nacos 配置推送做业务热更新 |
| 运行期可调参数唯一通道是 `sys_config` + `DynamicConfigService` | `[MUST-NOT]` 把 Nacos 当热更新通道（会与 30s 本地缓存形成双口径） |

- `[MUST]` 选择落点时先问："这是启动期不变的配置，还是运营运行期要调的参数？"后者一律 `sys_config`。

### 5.5 新增配置键登记表（必须随改动提交）

| 字段 | 必填 | 说明 |
|---|---|---|
| `config_key` | 是 | 复用现有命名风格；全大写下划线或点分需与既有键一致 |
| 类型 | 是 | string / int / long / double / boolean |
| 默认值 | 是 | 必须与代码里的 `defaultValue` 一致 |
| 是否敏感 | 是 | `is_sensitive=1` 时值存密文 |
| 是否租户级 | 是 | 一期只有 `tenant_id=0` 平台级；写"租户级"即 `[ASK]` |
| 使用点 | 是 | 类名 + 方法名 |
| 生效方式 | 是 | "改后最长 30s 生效" |
| 回滚值 | 是 | 出问题时改回哪个值 |

- `[MUST-NOT]` 新增配置键但不登记；未登记的键视为隐藏后门。

---

## 6. 需求变更

### 6.1 锁定门禁

| ID | 硬约束 |
|---|---|
| Q-01 | `[MUST-NOT]` 需求未锁定就写代码（团队口径：需求全部锁定前不进入开发） |
| Q-02 | `[MUST]` 开工前置条件全部满足才可写第一行代码：① 需求锁定卡已签发 ② 验收标准可判定 ③ 影响面（模块/表/契约）已确认 ④ 无 `[ASK]` 未决项 |
| Q-03 | `[MUST-NOT]` 把"我理解的需求"当锁定需求；理解偏差必须回到需求产品经理确认 |
| Q-04 | `[MUST]` 需求变更（口径变化）必须留痕：变更前后口径、影响模块、是否回滚已提交代码 |

### 6.2 配置键 vs 改代码：判断标准

| 变更性质 | 走 `sys_config` | 改代码 | 判定依据 |
|---|---|---|---|
| 运营可调阈值、开关、频率、批量大小 | ✔ | | 不发版即可调整 |
| 第三方凭据 / AK / 地址 | ✔ | | 环境相关、需脱敏 |
| 同逻辑多环境不同值 | ✔ | | 环境差异 |
| 超时、重试次数、过期时间 | ✔ | | 可调参数 |
| 页面文案、提示语 | ✔（优先字典/配置） | | 无需发版 |
| 新增/修改状态或流转边 | | ✔ | 状态机是代码真源，必须走 R-02 |
| 表结构、字段、索引 | | ✔ | DDL 人工审批（G-16） |
| Feign 契约、DTO 字段 | | ✔ | R-03 |
| 权限模型、鉴权注入逻辑 | | ✔ | R-04 |
| 新业务规则（金额算法、分单规则） | | ✔ | 逻辑变更 |
| 菜单/按钮权限点 | 配置数据（`sys_menu` 登记） | 拦截器代码 | 混合场景，`[ASK]` 定边界 |

**口诀**：不需要发版就能改对 → 配置键；改了行为语义或数据结构 → 改代码。**任何情况下都不得用配置键绕过状态机、权限或模块归属。**

### 6.3 需求变更记录（模板）

```
需求 ID：
变更前口径：
变更后口径：
变更类型：口径澄清 / 范围增减 / 规则变更
影响模块：
影响表 / 契约 / 配置键：
已提交代码是否需回滚：是（commit 范围）/ 否
验收标准变化：
确认人：
```

---

## 7. 交付标准（Definition of Done）

| 维度 | 必须产出 | 判定方式（可执行） | 未达成 |
|---|---|---|---|
| 代码 | 改动落在归属模块；无跨模块写表；枚举常量替代数字；无硬编码 cron/阈值/Key；无裸色与 `!important` | `git diff --stat` + 人工核对 §2.2/§3 | 不算交付 |
| 测试 | 按 §4.3 跑通必跑命令；新增/修改分支有正反例；状态流转有非法跳变用例 | 贴命令与通过摘要 | 不算交付 |
| 文档 | 需求锁定卡更新；契约变更记录；配置键登记表；影响面说明 | 文件路径可点开 | 不算交付 |
| 验收证据 | 命令+输出、CI run 链接、请求/响应样例、桌面+手机截图、租户三组证据（涉及租户时） | `[EVIDENCE]` 逐项可复核 | 不算交付 |
| 回滚方案 | 代码回滚点（commit）、配置回滚值、部署回滚（`PREV` tag / CI 自动回滚）、数据备份与回滚脚本 | 写明具体命令或数值 | 不算交付 |

### 7.1 回滚方案的最低要求

| 改动类型 | 必须写明的回滚内容 |
|---|---|
| 纯后端代码 | 回滚 commit；需重启的服务清单；CI 失败自动回滚 `PREV` 是否覆盖 |
| 共享库 | 因触发全量部署，必须写"全量回滚"路径与顺序 |
| 前端 | 回退镜像 tag；静态资源缓存影响 |
| 配置键 | 原值、回滚值、生效等待（≤30s 或显式 `evict`） |
| 数据修复 | 目标行原值快照、回滚 SQL、禁止整份 dump 回灌 |
| DDL | 备份方式、反向 DDL、审批人 |

### 7.2 交付回复模板（强制结构）

```markdown
## 变更摘要
（一句话：改了什么、为什么）

## 红线确认
- 涉及红线条目：R-xx / 无
- 前置条件完成情况：

## 影响面
- 模块 / 表 / 契约 / 配置键：

## 门禁与证据
- [ ] 命令 + 结果
- [ ] 截图（桌面 / 手机）
- [ ] 租户三组（如涉及）

## 回滚方案

## 未做/待确认（含 ASK 项）
```

---

## 8. 必须停下来问人的情形

### 8.1 触发清单

| ID | 触发情形 | 问谁 | 必须一并给出 | 等待期间默认动作 |
|---|---|---|---|---|
| S-01 | 两份真源口径冲突（如 `CONTRIBUTING.md` 与 `pom.xml`） | 架构师 / 用户 | 冲突双方路径+行号、各自后果 | 停在只读，不写代码 |
| S-02 | 需要跨服务写（改他人模块的表/接口） | 架构师 | 目标表归属、为何不能走 `service-api` | 只出方案，不动手 |
| S-03 | 触碰权限边界（网关注入、`tenantId`/`userid`、`Same-Token`、登录态） | 架构师 + 用户 | 攻击面分析、伪造头用例 | 不做安全相关改动 |
| S-04 | 数据迁移 / DDL / 批量修数 | 用户 + DBA 角色 | 备份方式、回滚 SQL、影响行数 | 禁止执行任何写库 |
| S-05 | 生产配置、生产密钥、生产数据 | 用户 | 具体键名、影响服务、回滚值 | 不读取生产环境 |
| S-06 | 红线文件 R-01～R-10 的实质改动 | 架构师 + 用户 | 变更单（旧/新口径、影响面、用例） | 只出变更提案 |
| S-07 | 需求未锁定但被要求"先做起来" | 需求产品经理 | 缺失的锁定要素清单 | 只做只读调研 |
| S-08 | CI 红，但修复需要改门禁/基线/CI 配置 | 用户 | 为什么改代码修不了 | 不改门禁，只报告 |
| S-09 | 升级依赖大版本 / 新增中间件 / 改根 `pom.xml` | 架构师 + 用户 | 兼容性风险、全量部署代价 | 不升级 |
| S-10 | 需要 `commit` / `push` / `tag` / 合并 | 用户 | 点名文件清单、提交信息 | 不提交 |
| S-11 | 发现仓库内已有疑似密钥 / PII | 用户 + 安全渠道 | 文件路径、类型，不贴完整值 | 不复制、不提交，按 `SECURITY.md` 私下报告 |
| S-12 | 模块归属本身有争议（表跨模块、双模块映射） | 架构师 | 实测 `@TableName` 证据 | 只读，不改 |

### 8.2 提问模板

```
【需要确认】S-xx 一句话标题
现状（已核实）：文件路径:行号 + 事实
冲突/风险：会导致什么
可选方案：A / B / C（各自代价）
我的建议：X，理由
不确认的影响：我无法继续哪一步
```

- `[MUST]` 提问必须带"已核实事实 + 路径行号"，禁止只问"怎么办"。
- `[MUST]` 一次把同批 `[ASK]` 问完，不要边做边冒问题。

---

## 9. 既有约定对齐与冲突

### 9.1 检查结果

| 文件 | 是否存在 | 结论 |
|---|---|---|
| `AGENTS.md` | **不存在**（根目录已确认） | 但 `CONTRIBUTING.md` 第 33 行、`PUBLISHING.md` 第 120 行仍引用"`AGENTS.md`「站点地址约定」"→ 悬空引用 |
| `CLAUDE.md` | **不存在** | 但 `itxinfei-logistics-auth/application.yml` 第 40 行、`itxinfei-logistics-netty/application.yml` 第 28 行、`deploy/apps/docker-compose.app.yml` 第 217 行、`build-check.yml` 第 30 行注释均引用"`CLAUDE.md` §5.2"→ 悬空引用 |
| `.cursorrules` | **不存在** | 无历史约定需对齐 |
| `CONTRIBUTING.md` | 存在 | **提交规范与模块归属的唯一现存约定**，本手册 §3.1、§2.2 与其对齐 |
| `DESIGN.md`（根） | 存在 | 设计令牌真源，本手册 §2.1 R-01 引用它，不复制内容 |
| `itxinfei-logistics-admin-ui-vue3/DESIGN.md` | 存在 | 管理端页面规范，但令牌命名与根 `DESIGN.md` 分叉（见 §9.2-7） |
| `.github/PULL_REQUEST_TEMPLATE.md` | 存在 | 自测项为 `mvn compile`，弱于 CI 的 `clean install + test` |
| `.gitea/workflows/*` | 存在 | 门禁事实来源，本手册 §4.2 以其为准 |

### 9.2 冲突清单（需 owner 裁决，AI 不得自选）

| # | 冲突项 | A 口径 | B 口径 | 本手册执行口径 | 建议裁决 |
|---|---|---|---|---|---|
| 1 | `AGENTS.md` 引用 | `CONTRIBUTING.md` L33、`PUBLISHING.md` L120 引用其「站点地址约定」 | 仓库无此文件 | 不新建；登记为悬空引用 | `[ASK]` 补文件或删引用 |
| 2 | `CLAUDE.md` 引用 | 两个 `application.yml` + compose + CI 注释引用其 §5.2 | 仓库无此文件 | 不新建；dev 口令口径暂以 yml 注释与 `SECURITY.md` 为准 | `[ASK]` |
| 3 | JDK 版本 | `CONTRIBUTING.md` L9：JDK 21 LTS | 根 `pom.xml` L41：`java.version=25`；CI 用 JDK25 | **以 `pom.xml` 为准（25）** | 修 `CONTRIBUTING.md` |
| 4 | Node 版本 | `CONTRIBUTING.md` L11：Node 20+ | `.nvmrc`：24.16.0；admin `engines.node >=24.16.0` | **以 `.nvmrc` 为准（24.16.0）** | 修 `CONTRIBUTING.md` |
| 5 | pnpm 版本 | `CONTRIBUTING.md` L11：pnpm 10+ | `build-check-fe.yml`：`npm i -g pnpm@9` | 本地以 `CONTRIBUTING` 新口径为准，CI 以 workflow 为准 | `[ASK]` 统一 |
| 6 | 前端 CI 运行时 | admin `engines.node >=24.16.0`、`npm >=11` | `build-check-fe.yml` 容器 `node:20-bookworm` + `pnpm@9` | 门禁事实以 workflow 为准，但存在版本不匹配风险 | `[ASK]` 由 owner 定容器版本，AI 不得自行改 |
| 7 | 设计令牌命名 | 根 `DESIGN.md`：`--c-primary` 系列 | admin `src/tokens.css` 实际为 `--brand*`；mobile 为 `$c-primary` | **值以根 `DESIGN.md` 为准**；命名以各端 tokens 文件实际为准，禁止新造第三套 | `[ASK]` 是否统一命名 |
| 8 | 管理端规范引用 | admin `DESIGN.md` 称"与《14-管理端UI规范与页面模板.md》冲突以《14》为准" | `docs/需求文档/` 下只有《69》一份，无《14》 | 以 admin `DESIGN.md` 自身条款 + 根 `DESIGN.md` 为准 | `[ASK]` 补文档或改引用 |
| 9 | 模块计数 | 根 `pom.xml` 聚合 16 个 `<module>`（含 monolith） | 团队口径 15 个模块 | 写文档注明"15 个（不含 monolith）" | 摘除 monolith 后统一 |
| 10 | PR 自测项 | PR 模板：`mvn compile` 通过即可 | CI：`clean install` + `mvn test` + 自动部署 | **以 CI 为准** | 升级 PR 模板自测项 |

### 9.3 对齐规则

| ID | 硬约束 |
|---|---|
| A-01 | `[MUST-NOT]` 新建 `AGENTS.md` / `CLAUDE.md` / `.cursorrules` 另起一套；发现缺失只登记冲突并 `[ASK]` |
| A-02 | `[MUST]` 本手册只做"引用 + 行为约束"，真源内容（色值表、状态图、版本号）一律引用路径与行号，不复制 |
| A-03 | `[MUST]` 发现真源之间冲突，登记到 §9.2 并 `[ASK]`；未裁决前按"本手册执行口径"列执行，且不得据此提交代码 |
| A-04 | `[MUST]` 真源更新后，本手册只改"执行口径"与"冲突清单"，不追写细节 |
| A-05 | `[MUST-NOT]` 以本手册为由修改 `CONTRIBUTING.md` 的提交规范或模块归属——那是人类维护的约定 |

---

## 附录 A · 提交前自检清单

```markdown
### 范围
- [ ] 只改了本需求点名的文件
- [ ] git status 无 target/ dist/ node_modules/ .env/ 截图
- [ ] 没有 git add -A（逐个文件 add）
- [ ] 获得 commit/push 授权（本轮单独授权）

### 红线
- [ ] 未触碰 DESIGN.md / service-state / service-api / gateway 注入（或已完成前置条件并 `[ASK]`）
- [ ] 未改 itxinfei-logistics-monolith
- [ ] 无跨模块写业务表（对照 §2.2）
- [ ] 无 status 数字字面量、无直改 status 的 SQL
- [ ] 无新增 @RefreshScope / Nacos 热更新依赖

### 数据与安全
- [ ] 无真实 PII、无密钥、无 dump、无 *.sql
- [ ] 敏感日志已走 SensitiveMasker
- [ ] 租户三组用例（0 / N / 无头）已覆盖（如涉及）

### 门禁
- [ ] §4.3 对应命令已跑通并留输出
- [ ] 前端改动已过 ui:check / check:ui，未下调基线
- [ ] 桌面 + 手机截图已看
- [ ] 状态流转改动附正例 + 非法跳变 + 终态用例

### 交付
- [ ] 回滚方案已写（commit / 配置值 / 部署 tag / 数据备份）
- [ ] 配置键已登记（如有新增）
- [ ] 影响面与未决 ASK 项已列
```

## 附录 B · 速查命令

```bash
# 1. 确认自己在只读任务里没动工作区
git status --short

# 2. 确认没把不该提交的文件加入暂存区
git diff --cached --name-only
git diff --cached --stat

# 3. 确认当前不在 detached HEAD
git symbolic-ref -q HEAD

# 4. 查状态数字字面量（应只出现在枚举/常量文件）
grep -rn "setStatus([0-9]" --include=*.java .

# 5. 查是否新增了直改 status 的 SQL
grep -rn "SET status" --include=*.java --include=*.xml .

# 6. 查是否新增了 @RefreshScope（应为 0）
grep -rn "@RefreshScope" --include=*.java .

# 7. 查是否有人直读 sys_config 表
grep -rn "sys_config" --include=*.java --include=*.xml . | grep -v DynamicConfigService

# 8. 查是否有人信任客户端 tenantId
grep -rn "getHeader(\"tenantId\")" --include=*.java .

# 9. 查前端裸色/散值/!important（由门禁兜底，也可手工抽查）
grep -rn "!important" itxinfei-logistics-admin-ui-vue3/src itxinfei-logistics-mobile/{customer,courier,driver}/src | head

# 10. 查是否有 SQL / dump 混入
git ls-files | grep -iE "\.sql$|dump|\.pem$|\.key$"
```

---

**结尾声明**：本手册不替代 `DESIGN.md`、`service-state`、`service-api`、`CONTRIBUTING.md` 与 CI 工作流；四者与手册冲突时以真源为准，并按下述顺序处理：登记 §9.2 → `[ASK]` → 裁决后执行。
