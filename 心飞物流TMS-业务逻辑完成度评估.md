# 心飞物流 TMS · 业务逻辑完成度评估

> 评估对象：`itxinfei-logistics`（GitHub `itxinfei/itxinfei-logistics`，默认分支 `master`）
> 评估基线：工作区 HEAD `421f77d`（当前分支 `trae/agent-c9b0025f3a6fbd60`，工作区干净）
> 评估日期：2026-12-15
> 评估方式：只读代码、仓库既有文档、SQL dump 与测试报告；未启动服务、未执行写盘构建、未改任何业务文件
> 路径口径：文中路径均相对仓库根目录；行号以当前 HEAD 为准

---

## 0. 一页结论摘要

### 0.1 整体判断

**主干链路是真实落地的，但“能跑通”与“能运营”之间还有三道硬门槛：钱没有卡住履约、跨服务写没有一致性兜底、对外承诺的部分功能是空壳。**

- 下单/试算 → 支付 → 调度（规则版 BFD 配载）→ 运单/运输任务 → 轨迹 → 取派签收 → 结算账单，这条链在代码、接口、表结构三个层面都能对上，且有 2026-12-12 的端到端实测报告佐证（`docs/需求文档/69-全系统端到端测试执行报告.md:13-18`）。
- 但支付状态只被“写”，没有被调度、作业、签收任何一环“读”；未支付订单可以一路走到签收（`payment_status` 在 dispatch/work/netty 的读取命中为 0；web 端只有赋值/置空，没有门禁）。这不是实现缺陷，是口径未裁决。
- 签收是“运单 → 订单 → 派件任务”三次 Feign 写，无本地事务、无补偿；中途失败会留下跨服务半成品（`itxinfei-logistics-web/itxinfei-logistics-web-courier/.../CourierController.java:582-624`）。
- 计费规则在单实例内存中热加载，平台级规则只有 4 条且价格写死；多实例部署时同单不同价是结构性风险，不是理论风险（`itxinfei-logistics-oms/src/main/resources/rules/orderAmountCalc.drl`；`ReloadDroolsRulesService.java:27`）。
- 审批流、动态表单、代码生成器有完整前端页面和 40+ 个 `/api/v1/**` 调用，但网关把 `/api/v1/**` 全部路由到 auth，auth 的 `controller/v1` 下没有任何对应 Controller，仓库也没有 Flowable 依赖和对应表。这三块当前是**仅前端**。
- OR-Tools 求解器独立部署、默认关闭、主链无调用方；“智能配载”当前实际是 common 里的确定性 BFD 规则引擎。
- 文档数字已经漂移：管理端视图 160 个 `.vue`（文档写 140）、移动端 43 条页面注册（文档写 38）、数据表 94 张（文档写 86）。数字本身不致命，但会让“完成度”判断失真。

**建议的决策顺序**：先裁决第 4 节的 6 个口径（尤其支付前置、权限收紧），再处理第 5 节的 5 个 P0；在这之前不建议把系统对外表述为“可运营”，只宜表述为“主链可演示、待口径锁定”。

### 0.2 各业务域一句话状态

| 业务域 | 状态 | 一句话判断 |
|---|---|---|
| 下单与试算 | 已实现（可用） | 管理端/客户端/EMS 三条入口都能下单，服务端重算运费，协议价优先、Drools 兜底；缺费用项拆分与报价留痕 |
| 支付 | 部分实现 | 支付单、三渠道、回调验签、退款都有，但支付结果不驱动履约，等于“能收钱、不卡货” |
| 智能调度 | 已实现（可用） | 分类→DFS 线路→BFD 车次→任务→派车全链可跑；是确定性规则调度，不是运筹优化 |
| 配载装车 | 已实现（可用） | 确认/扫码/封签/发运/到达/卸车齐全，封签门禁有效；缺轴载校验，文档写 FFD、代码是 BFD |
| 干线运输与轨迹 | 已实现（可用） | 司机提货/交付、Netty+MQ 轨迹、坐标转换、告警与 ETA 偏离都在；轨迹查询缺数据级归属 |
| 末端取派与签收 | 部分实现 | 取件/入库/交接/妥投/POD 主流程可用；三次跨服务写无事务无补偿是关键缺口 |
| 异常与理赔 | 部分实现 | 异常上报、订单异常、三段式理赔、运费审批都有状态约束；赔付不出款，订单异常无统一状态机 |
| 结算对账 | 部分实现 | 签收自动生成应收、账单归集/对账/核销/作废、发票全流程都有；费率卡、拼车拆分、真实收付款未落地 |
| EMS 收件分拣 | 部分实现 | 批量收件建单、规则分拣、交接留痕有前后端；无分拣状态机、与调度/配载未打通、表内无种子数据 |
| 会员与地址簿 | 部分实现 | 会员 CRUD、地址簿、默认地址、协议价可用；文档写的“会员等级”在表里不存在 |
| 权限与多租户 | 部分实现 | 网关登录态、Same-Token、租户注入、RBAC 菜单可用；角色鉴权下沉不完整，移动端可拉管理端菜单 |
| 四端前端 | 部分实现 | 管理端 158 个视图、移动端 39 个业务页可演示；含空壳页、令牌命名漂移、0 个前端单测 |

> 状态定义见第 1 节。“与文档不符”是叠加标签，在第 3 节每个域单列，不与实现度混为一谈。

### 0.3 团队先验事实复核

| # | 先验结论 | 复核结果 | 关键证据 |
|---|---|---|---|
| 1 | 主干链路真实落地 | **成立** | 各域 Controller/Service/表齐全；69 报告 B 组 8/8 通过（`69-...:13`） |
| 2 | 四个 BFF 零 mapper | **成立** | 四个 `web-*` 模块 `*Mapper.java/*Mapper.xml` 计数均为 0 |
| 3 | 状态机已收口 | **部分成立** | service-state 有 8 个 `validate*` 方法；司机作业/结算单/账单/发票/订单异常未收口 |
| 4 | 支付只写 `payment_status`，dispatch/work 不读 | **部分成立** | 支付同时写 `payment_order` 与 `oms_order.payment_status`；dispatch/work/netty 读取命中 0 |
| 5 | 未支付订单可被调度、取件、签收 | **成立** | 调度只按订单状态取数（`TaskOrderClassifyServiceImpl.java:108`）；签收链路无支付判断（`CourierController.java:509-644`） |
| 6 | Drools 只有 1 条平台级规则（4 档、价格写死），reload 只在本地内存 | **成立，需补前提** | 1 个 DRL、4 条规则；`rule_key=tms`、`tenant_id=0`；`volatile KieContainer`。但协议价优先于 Drools（`OrderServiceImpl.java:394-397`），平台规则不是唯一计价路径 |
| 7 | OR-Tools 未接主链、独立部署、无调用方、默认关闭 | **成立** | `optimizer/application.yml:56,66-67`；optimizer 外仅有 monolith/deploy 引用，无业务 Feign 调用 |
| 8 | 审批流/动态表单/代码生成器仅前端 | **成立** | 前端调用 `/api/v1/{workflow,forms,codegen}`；auth `controller/v1` 17 个 Controller 无对应项；无 Flowable 依赖、无对应表 |
| 9 | 状态机只覆盖 6 类对象 | **需修正** | 实测 8 个 `validate*` 方法、7 类业务对象（订单、运单、运输任务、取派任务、配载方案、异常理赔、运费审批；运单 status/scheduling 各一张图）；比先验“6 类”多出异常理赔、运费审批 |
| 10 | 签收三次 Feign 写、无事务无补偿、Seata 已移除 | **成立** | `CourierController.java:582-624`；方法无 `@Transactional`；`pom.xml:62` 注释“移除 Seata 后” |
| 11 | 数字漂移：管理端 158、移动端 42、表 94 | **部分成立** | 管理端 160 个 `.vue`，排除 `redirect.vue`/`iframe.vue` 为 158；移动端 43 条注册、39 个业务页，不是 42；表 94 张成立 |
| 12 | 设计令牌：admin `--brand*`、mobile `--c-primary*`、DESIGN.md `--c-primary` | **成立** | `admin-ui-vue3/src/tokens.css:13`；`mobile/shared/styles/tokens.scss:131`；`DESIGN.md:22` |
| 13 | 133 个测试类、864 个 `@Test`、无 CI 承接、前端 0 单测 | **部分成立** | 测试源文件 134 个（其中 7 个无 `@Test`）、`@Test` 864 个、前端 0 单测；CI 存在但跳过测试（`build-check.yml:76`） |
| 14 | 71MB 全量 SQL dump 被跟踪，含密码哈希与手机号 | **成立** | `deploy/xinfei_tms_full_dump_20261213.sql`，71M / 73,600,002 字节；29 个 BCrypt 哈希、295 个手机号形态字符串 |

> 复核方法：计数命令与文件路径见附录 B；运行时行为除引用 69 报告外均标注“未验证”。

---

## 1. 状态分级与判定依据

### 1.1 五个状态

| 状态 | 判定依据（三者同时看） | 不采用的误判 |
|---|---|---|
| **已实现（可用）** | ① 后端 Controller/Service/Mapper 与表齐全；② 前端有真实入口；③ 主流程能走完，关键非法输入有校验或状态机拦截 | “有页面”不等于可用；“有接口”不等于主流程闭环 |
| **部分实现** | 主流程能走，但至少缺一类关键分支：异常/失败补偿、对账、权限、状态约束、外部渠道、数据初始化 | 不把“缺一个非关键字段”降级为部分实现 |
| **仅前端** | 页面与 API 调用存在，但后端无 Controller、无表、无依赖，调用会 404/空实现 | 不把“前端有 mock 演示数据”当作可用 |
| **未实现** | 无代码、无接口、无表；或只有注释/规划 | 不把“预留字段/预留模块”当作部分实现 |
| **与文档不符** | 文档明确承诺的能力，代码实测为另一种行为或根本不存在 | 这是叠加标签，必须同时给出实现度 |

### 1.2 证据等级

- **A 级（已验证）**：仓库代码、表结构、dump、计数命令可直接证明。
- **B 级（文档证据）**：仅由 69 测试报告或功能说明书证明，未在本轮复跑；引用时注明“报告称”。
- **C 级（推断）**：基于代码结构可合理推出，但没有运行证据。文中凡推断均写“推断”。
- **未验证**：需要中间件、第三方渠道、生产数据或原需求文档才能确认，文中逐项标注。

### 1.3 本轮不做什么

- 不判断代码质量、性能、安全渗透结果，只判断“业务逻辑是否成立、完成到什么程度”。
- 不把 69 报告里的 dev 环境实测当作生产结论；报告自身也注明环境为 dev 本机（`69-...:4`）。
- 不引用《07/55/68/77/79》原文——仓库中不存在这些文件；代码里共有 269 行引用它们（按编号分计：《07》32、《55》3、《68》1、《77》73、《79》163），本轮只能以代码行为为准。

---

## 2. 总览矩阵

> 证据列使用“路径:行”缩写；完整索引见附录 B。状态列只放一个主状态；“与文档不符”在缺口列标注。

### 2.1 交易与履约主链

| 业务域 | 核心能力 | 状态 | 证据（路径:行） | 缺口 |
|---|---|---|---|---|
| 下单与试算 | 管理端代客下单 | 已实现 | `web-manager/.../OrderController.java:81`；`oms/.../OrderController.java:80` | 无报价版本留痕 |
| 下单与试算 | 客户端自助下单 | 已实现 | `web-customer/.../MailingController.java:163` | 默认 `paymentStatus=1`，但无支付门禁 |
| 下单与试算 | 运费试算/服务端重算 | 已实现 | `OrderServiceImpl.java:394-399,451` | 仅协议价 + 4 条平台规则 |
| 支付 | 支付单/渠道/回调/退款 | 部分实现 | `PayServiceImpl.java:106-184,195-279,329-359` | 支付结果不驱动履约；无对账 |
| 智能调度 | 分类→线路→车次→任务 | 已实现 | `TaskOrderClassifyServiceImpl.java:108-109`；`TaskRoutePlanningServiceImpl.java:72,375`；`TaskTripsSchedulingServiceImpl.java:122` | 规则调度，非运筹优化 |
| 智能调度 | 人工派单/干预/异常重试 | 已实现 | `web-manager/.../DispatchBoardController.java:118`；`DispatchOpsController.java:79`；`DispatchTask.java:68` | 干预留痕有，回滚无 |
| 配载装车 | 方案确认/扫码/封签/发运/到达/卸车 | 已实现 | `LoadPlanServiceImpl.java:539,599,745`；`LoadPlanController.java:54,130,141,190` | 无轴载校验；文档写 FFD，代码 BFD |
| 干线运输 | 司机待提货/在途/提货/交付 | 已实现 | `web-driver/.../CargoController.java:121,264,432,630` | 交付与运单/任务一致性靠单次 Feign |
| 轨迹 | Netty 接入/MQ/坐标转换/回放 | 已实现 | `netty/.../GpsTraceController.java:63-180`；`RabbitGpsTraceConsumer.java:249` | 查询无数据级归属（P2-06） |
| 末端取派 | 取件/入库/交接/妥投/POD/自提 | 部分实现 | `CourierController.java:509-644,657-719` | 三次 Feign 写无事务无补偿 |
| 签收 | 签收/拒收/签名/照片 | 部分实现 | `CourierController.java:515-544,582-624` | 失败分支留半成品；无补偿任务 |

### 2.2 异常、资金与行业能力

| 业务域 | 核心能力 | 状态 | 证据（路径:行） | 缺口 |
|---|---|---|---|---|
| 异常 | 司机/快递员异常上报 | 已实现 | `AlarmController.java:192-260` | 去重按“同任务+同类型+未处理” |
| 异常 | 订单异常登记/处理 | 部分实现 | `OrderExceptionServiceImpl.java:43-99` | 仅 `handleStatus 1→2`，无统一状态机/历史 |
| 理赔 | 登记→定责→赔付 | 部分实现 | `ExceptionClaimServiceImpl.java:321`；`ExceptionClaimController.java:28` | 赔付不出款（外部渠道未接） |
| 审批 | 运费审批单 | 部分实现 | `FreightApprovalServiceImpl.java:111,162` | 审批≠打款（`FreightApprovalController.java:25`） |
| 结算 | 签收自动生成应收 | 部分实现 | `SettlementServiceImpl.java:60-70,73-150`；`SettlementDeliveredListener.java:58` | 只落“运费”一个费用项 |
| 账单 | 归集/对账/确认/核销/作废/争议 | 部分实现 | `FreightBillServiceImpl.java:70,193-214,220-285` | 状态判断散落，无统一状态机 |
| 发票 | 申请/提交/开具/邮寄/作废 | 部分实现 | `InvoiceServiceImpl.java:99-159` | 状态判断散落，无税控对接 |
| EMS | 批量收件/规则分拣/交接 | 部分实现 | `EmsController.java:37-120`；`EmsServiceImpl.java:56-140,227-266,323-357` | 无分拣状态机；未接调度/配载 |
| 会员 | 会员 CRUD/启停 | 部分实现 | `MemberController.java:27-175` | 无等级/积分（文档称有） |
| 地址簿 | 地址 CRUD/默认地址 | 已实现 | `AddressBookInternalController.java:39-160`；`web-customer/.../AddressBookController.java:38` | 与会员归属校验需逐端点确认 |

### 2.3 平台与前端

| 业务域 | 核心能力 | 状态 | 证据（路径:行） | 缺口 |
|---|---|---|---|---|
| 权限 | 网关登录态 + Same-Token | 已实现 | `gateway/.../SaTokenConfigure.java:33-70`；`ForwardSameTokenFilter.java:31-70` | 网关不做角色鉴权（有意） |
| 权限 | RBAC 菜单/角色/用户 | 部分实现 | `auth/.../v1/MenuController.java:31-47`；`StpInterfaceImpl.java` | BFF 覆盖不均；移动端可拉管理端菜单（P2-04） |
| 多租户 | 网关注入 + MyBatis 租户插件 | 部分实现 | `gateway/.../application.yml:45-115`；`oms/.../MybatisPlusConfig.java:33-70` | 无租户头回落 0；数据级归属缺 |
| 管理端 | 158 个视图（160 文件） | 部分实现 | `admin-ui-vue3/src/views`（计数） | 含空壳页、令牌漂移、0 单测 |
| 移动端 | 43 条注册/39 业务页 | 部分实现 | 三端 `pages.json` | 文档 38；团队口径 42 均与实测不符 |
| 审批/表单/代码生成 | 前端页面 + 后端空 | 仅前端 | `api/workflow/index.ts:23`；`api/form/index.ts:14`；`api/codegen/index.ts:5` | 无 Controller、无表、无 Flowable |
| 智能排线 | OR-Tools 求解 | 未实现（主链） | `optimizer/application.yml:56,66-67` | 独立服务、默认 RULE、无调用方 |

---

## 3. 按业务域详述

### 3.1 下单与试算

**业务目标**：让管理端、客户端、EMS 三条入口都能按统一口径算出运费并生成可履约订单，且金额不能被前端篡改。

**主流程**

1. 入口收单：管理端 `POST /api/manager/order-manager/order/create`，客户端 `POST /api/web-customer/mailing/...`，EMS 批量收件内部调用同一订单链路。
2. 服务端 `calculateAmount`：地址解析 → 距离 → 协议价匹配 → 未命中则 Drools 规则 → 返回 `amount`。
3. `saveOrder` 落 `oms_order`，再落 `oms_order_cargo`；运费以服务端计算结果为准。

**已实现**

- 管理端下单与试算：`web-manager/.../OrderController.java:73-99`；OMS 侧统一入口 `oms/.../OrderController.java:80`。
- 客户端下单默认未付款：`web-customer/.../MailingController.java:163`；预估运费走 `orderFeign.getOrderMsg`，算价失败显式报错（同文件 165-175）。
- 服务端重算而非信任前端金额：`oms/.../OrderController.java:155-160` 明确“金额由服务端 `calculateAmount` 计算”。
- 协议价优先：`OrderServiceImpl.java:394-397,451-468`，按会员、重量、业务日期命中协议版本。
- 平台规则兜底：`orderAmountCalc.drl` 共 4 条规则（≤1kg 一口价 20；>1kg 按 ≤200km/≤500km/>500km 续重 6/9/15 元）。
- 订单与货物明细同事务式落库（同一请求内顺序写）：`oms/.../OrderController.java:99-126`。

**部分实现 / 缺失**

- 费用项只有一个“运费”：结算侧注释明确“后续 Drools 规则扩展后，在此按费用项拆分首重/续重/保价/上楼等多条明细”（`SettlementServiceImpl.java:98-99`）。
- 无报价单/报价版本留痕：试算结果不落库，事后无法证明“当时为什么是这个价”。
- 距离依赖外部地图服务（地址解析失败返回哨兵 `sender error msg`/`receiver error msg`），本轮未联网验证配额与稳定性（**未验证**）。
- 无体积重/抛比、无最低一票、无燃油/上楼/保价等附加费自动计算；附加费只能人工补录（`OrderFeeController.java:88-104`）。

**可验收规则**

| 编号 | 规则 | 验收方式 |
|---|---|---|
| ORD-01 | 试算接口不落单；地址不合法返回错误，不返回 0 元假价 | 构造非法地址，断言 `amount` 不出现或返回 `errorMsg` |
| ORD-02 | 创建订单时客户端传入的 `amount` 必须被服务端重算覆盖 | 篡改请求金额，查库金额应等于重算值 |
| ORD-03 | 协议价命中时优先于平台规则；协议失效/未命中才走 Drools | 构造同会员同重量两段日期，比较金额 |
| ORD-04 | 订单初始状态只能是 1（待取件）或 3（网点自寄），不能由前端指定为中间态 | 传入 `status=10` 应被拒绝或忽略 |
| ORD-05 | 货物明细必须落库，`total_weight` 缺失时按 `weight × quantity` 兜底 | 只传重量与数量，查 `oms_order_cargo.total_weight` |
| ORD-06 | 同一输入在单实例重复试算金额一致；多实例一致性取决于第 4.3 节裁决 | 同参数连续调用；多实例需运行验证（**未验证**） |

**与文档冲突**

- 功能说明书称“管理端代客下单，运费调用后端 Drools 试算”（`项目功能说明书.md:81`）。实际协议价优先，Drools 只是兜底；对外表述应改为“协议价优先、规则兜底”。
- 功能说明书称“功能需求 103 条”来自《55》（`项目功能说明书.md:284`），但《55》不在仓库，103 条无法复核（**未验证**）。

**关键文件**

- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/controller/OrderController.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/OrderServiceImpl.java`
- `itxinfei-logistics-oms/src/main/resources/rules/orderAmountCalc.drl`
- `itxinfei-logistics-web/itxinfei-logistics-web-manager/src/main/java/com/itxinfei/logistics/controller/OrderController.java`
- `itxinfei-logistics-web/itxinfei-logistics-web-customer/src/main/java/com/itxinfei/logistics/controller/MailingController.java`

---

### 3.2 支付

**业务目标**：完成在线收款，并把“是否付款”变成可驱动履约的业务信号，而不是一个只写不读的字段。

**主流程**

1. `POST /pay` 创建 `payment_order`，按 `pay.channel` 选择微信/支付宝/模拟渠道。
2. 渠道预下单返回 `prepayParams`；模拟渠道在服务端直接完成支付。
3. 渠道回调 → 验签 → 校验渠道与金额 → 支付单置 `PAID` → 订单 `payment_status` 置已支付。
4. 退款：支付单 `REFUNDED` + 订单 `payment_status` 置已退款。

**已实现**

- 支付单、渠道抽象、预下单、回调、查询、退款：`PayServiceImpl.java:106-184,195-279,329-359`。
- 回调防篡改：渠道一致性（`:232`）、金额一致性（`:238-250`）、重复回调幂等（`:252-255`）。
- 生产环境闸门：prod 下 `pay.channel` 空白或为 `mock` 直接启动失败（`:80-96`）。
- 订单侧专用支付端点：`oms/.../OrderController.java:181-204`；管理端代付入口 `web-manager/.../OrderController.java:242`。
- 支付单表：`payment_order`；另有 `payment_order_legacy`（历史表）。

**部分实现 / 缺失**

- **支付不驱动履约（核心）**：`payment_status` 的写入点集中在支付回调/订单支付端点、退款、下单默认值与管理端编辑置空；dispatch/work/netty 对 `paymentStatus/payment_status` 的读取命中为 0。调度取数只看订单状态（`TaskOrderClassifyServiceImpl.java:108-109`），签收链路不看支付（`CourierController.java:509-644`）。
- 无支付与结算/账单的对账关系：`payment_order` 不参与 `FreightBill` 归集，退款也不冲减应收。
- 无管理端支付单查询/对账页面证据（仅有 API；前端菜单未验证）。
- 真实微信/支付宝证书、商户号、回调白名单未在仓库配置（**未验证**）；dev 默认 mock。
- 无支付超时关单、无部分退款、无多次支付合并。

**可验收规则**

当前代码只能验收“支付本身”，不能验收“支付前置”。若第 4.1 节裁决为前置支付，需新增：

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| PAY-01 | 同一订单只能存在一个待支付支付单（唯一索引兜底） | 满足，`PayServiceImpl.java:156-166` |
| PAY-02 | 回调渠道/金额与支付单不一致必须拒绝 | 满足，`:232-250` |
| PAY-03 | 重复回调不得重复改单 | 满足，`:252-255` |
| PAY-04 | 未支付订单不得进入调度候选池 | **不满足**（无读取） |
| PAY-05 | 未支付订单不得取件/签收（若裁决前置） | **不满足**（无读取） |
| PAY-06 | 退款必须冲减应收或生成红字 | **不满足** |

**与文档冲突**

- 功能说明书主流程写“客户下单 → 支付 → 智能调度”（`项目功能说明书.md:34-38`），暗示支付是调度前置；代码没有这个门禁。这是本次评估最重要的“文档承诺 vs 代码行为”差异之一。
- 功能说明书未提“支付只写状态、不参与履约”的限制。

**关键文件**

- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/PayServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/controller/PayController.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/controller/OrderController.java`
- `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/service/impl/TaskOrderClassifyServiceImpl.java`

---

### 3.3 智能调度

**业务目标**：把待调度订单按线路、车次、车辆、司机组织成可执行的运输任务，异常订单不丢、可人工干预。

**主流程**

1. XXL-Job `dispatchTask` 或管理端手动触发。
2. 订单分类：拉取“网点入库(4)”新单与“运输中(6)”中转单，按区划/网点范围分类（`TaskOrderClassifyServiceImpl.java:108-109`）。
3. 线路规划：按线路图 DFS，限制递归深度防成环（`TaskRoutePlanningServiceImpl.java:72,375`）。
4. 车次调度：全局运力平衡排序 + 串行 BFD 装箱（`TaskTripsSchedulingServiceImpl.java:122`）。
5. 创建运输任务，分车次/车辆/司机；管理端可“一键派单”（`DispatchBoardController.java:118`）或人工干预重跑（`DispatchOpsController.java:79`）。

**已实现**

- 分类、线路、车次、任务、派单主链齐全；调度执行记录与异常订单分页可查（`DispatchOpsController.java:41-87`）。
- BFD 容量硬约束与空车合并：`common/.../LoadPlanEngine.java:84,159`；`BinMerger.java:13-16`。
- 定时任务：`DispatchTask.java:68`、`ScheduleExceptionRetryTask.java:40`、`EtaDeviationScanTask.java:61`、`EventOutboxRetryTask.java:29`。
- 异常订单重试、干预留痕、决策日志（`DecisionLogController`）均有后端。
- 候选车辆按载重/在线状态筛选（功能说明书 `:87`，代码侧有对应查询；本轮未逐行复核所有筛选条件，标 **未验证**）。

**部分实现 / 缺失**

- “智能”是确定性规则 + 贪心 BFD，不是运筹优化；OR-Tools 未接主链（见 3.13）。
- 调度排序不考虑支付、客户等级、时效承诺、实时路况、司机工时；只按容量与线路。
- 无调度方案回滚：人工重跑会生成新记录，旧任务/配载方案的释放依赖取消逻辑，缺少统一回滚。
- 无“调度结果与订单承诺时效”的闭环校验；ETA 偏离是事后扫描告警（`AlarmController.java:306`），不是调度约束。

**可验收规则**

| 编号 | 规则 | 验收方式 |
|---|---|---|
| DSP-01 | 只有“网点入库(4)”与“运输中(6)”订单进入分类；其他状态不得被调度 | 构造状态 1/10 订单，断言不出现 |
| DSP-02 | 线路 DFS 遇到环必须终止而不是栈溢出 | 构造环形线路，断言返回无解且有日志 |
| DSP-03 | BFD 不得让任一车超重/超容；装不下必须进异常单而不是静默丢单 | 构造超重货，查异常单与方案 |
| DSP-04 | 同一批订单重复执行调度不得重复创建有效任务 | 连续执行两次，查 `work_task_transport` |
| DSP-05 | 人工干预必须先留痕再重跑 | 查 `oms_decision_log` 与执行记录 |
| DSP-06 | 未支付订单是否允许调度，按第 4.1 节裁决执行 | 当前无门禁 |

**与文档冲突**

- 功能说明书把 OR-Tools 写成“配载，缺失时降级规则引擎”（`项目功能说明书.md:267`），容易被理解为已接入；实际 optimizer 独立部署且主链无调用方。
- 功能说明书称“调度执行 5 阶段”（`:88`），代码可对应分类/线路/车次/任务/派车，但阶段边界未在接口上显式建模，验收时只能按任务结果判断。

**关键文件**

- `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/task/DispatchTask.java`
- `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/service/impl/TaskOrderClassifyServiceImpl.java`
- `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/service/impl/TaskRoutePlanningServiceImpl.java`
- `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/service/impl/TaskTripsSchedulingServiceImpl.java`
- `itxinfei-logistics-common/src/main/java/com/itxinfei/logistics/common/loadplan/engine/LoadPlanEngine.java`

---

### 3.4 配载装车

**业务目标**：把运输任务拆成可装车、可封签、可发运的方案，装车过程可核验、超限可拦截。

**主流程**

1. `POST /load-plan/confirm` 确认方案（容量强校验在 WORK 本地事务）。
2. `POST /{id}/scan` 装车/卸车扫码，记录 `work_load_scan_event`。
3. `POST /{id}/seal` 封签；未封签不得发运。
4. `POST /{id}/departure` 发运；`arrival` 到达；`unload` 卸车。
5. 异常件可 `manual-confirm` 人工豁免；取消方案释放车辆/司机占用。

**已实现**

- 方案确认、详情、分页、按任务查、占用查询、调整、扫码、封签、解封、豁免、取消、发运、到达、卸车：`LoadPlanController.java:54-190`。
- 状态机：`StateTransitionValidator.validateLoadPlanTransition`，`LOAD_PLAN_TRANSITIONS` 覆盖 DRAFT/CONFIRMED/LOADING/SEALED/DEPARTED/UNLOADED/CANCELLED（`StateTransitionValidator.java:249-270`）。
- 封签改走统一校验器（P2-05 已关闭）：`LoadPlanServiceImpl.java:596-599`。
- 发运前校验运输任务状态，并同步司机作业单为“进行中”：`LoadPlanServiceImpl.java:740-772`。
- 扫码事件留痕：`LoadPlanServiceImpl.java:1005`。
- 司机端装车清单/扫码/封签/异常上报：`web-driver/.../DriverLoadPlanController.java:29-117`。

**部分实现 / 缺失**

- **轴载未实现**：全仓库 `axle/轴载/轴重` 在配载相关 Java 中 0 命中；`LoadPlanEngine` 只按重量与体积排序/装箱（`:84,159,172-176`）。功能说明书 `:97` 写“按重量/体积/轴载匹配车型”，与代码不符。
- **算法口径不符**：功能说明书 `:97` 写“FFD 首次适应递减”，代码是 BFD（最佳适应递减）并带空车合并（`BinMerger.java:13-16`）；`TaskTripsSchedulingServiceImpl.java:122` 亦写 BFD。
- 封签成功路径未被实测：69 报告注明 dev 库无 status=2/3 样本，只验证了非法拒绝（`69-...:247`）。
- 无地磅/称重设备对接；超重只能靠人工录入重量。
- “空载/半载/满载三级”（功能说明书 `:99`）在 `optimizer` 有 `LoadingStatus` 枚举，但 WORK 主链是否按三级落库/展示，本轮 **未验证**。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| LDP-01 | 任一车装载重量/体积不得超车型上限 | 满足（BFD 容量硬约束） |
| LDP-02 | 未确认方案不得扫码装车 | 满足，`LoadPlanServiceImpl.java:539` |
| LDP-03 | 未全部核验/未封签不得发运 | 满足，封签门禁 + 发运校验 |
| LDP-04 | 封签只能从 CONFIRMED/LOADING 进入 | 满足，`:599` |
| LDP-05 | 轴载不得超限 | **不满足**（未实现） |
| LDP-06 | 装车/卸车扫码必须幂等且留痕 | 满足（`work_load_scan_event`） |
| LDP-07 | 取消方案必须释放车辆/司机占用 | 满足（占用查询 + 取消逻辑） |

**与文档冲突**

- FFD vs BFD（`:97` vs `LoadPlanEngine.java:84`）。
- 轴载（`:97` vs 0 命中）。
- 三级装载状态（`:99`；主链 **未验证**）。

**关键文件**

- `itxinfei-logistics-work/src/main/java/com/itxinfei/logistics/service/impl/loadplan/LoadPlanServiceImpl.java`
- `itxinfei-logistics-work/src/main/java/com/itxinfei/logistics/controller/LoadPlanController.java`
- `itxinfei-logistics-common/src/main/java/com/itxinfei/logistics/common/loadplan/engine/LoadPlanEngine.java`
- `itxinfei-logistics-service-state/src/main/java/com/itxinfei/logistics/state/StateTransitionValidator.java`

---

### 3.5 干线运输与轨迹

**业务目标**：司机能按任务提货、在途、交付；调度和客户能看到真实轨迹与异常告警。

**主流程**

1. 司机端拉取待提货/在途/历史任务（`CargoController.java:121,264,223`）。
2. 提货（`:432`）→ 在途位置上报（Netty TCP / MQ）→ 交付（`:630`）。
3. 车载终端通过 Netty 长连接上报 GPS；服务端转 BD09、落 `iot_truck_location`、检测超速/偏航/停留。
4. 管理端/客户端按 `businessId`、任务批量、分页查询轨迹；回放与最新位置。
5. 告警：超速、偏航、离线、破损等；人工处理留痕。

**已实现**

- 司机侧主流程接口齐全：`web-driver/.../CargoController.java:121,264,432,630`。
- Netty 服务：`netty/.../config/NettyServer.java`；HTTP 8192 / TCP 8194 口径见 69 报告 `:406`。
- GPS 消费：`RabbitGpsTraceConsumer.java:249`（队列 `xinfei.gps.queue`），坐标转换、轨迹落库、异常检测、车辆心跳。
- 轨迹查询：回放/最新/批量最新/按任务/分页（`GpsTraceController.java:63-180`）。
- 告警：分页、处理、异常上报、ETA 偏离（`AlarmController.java:89,152,192,306`）。
- 轨迹归档表 `iot_truck_location_archive` 存在（表清单）。

**部分实现 / 缺失**

- 轨迹查询无数据级归属：`GpsTraceController` 的 replay/latest/byTasks/page 没有“当前用户只能看自己/本租户车辆”的校验；69 报告 P2-06 明确“已评估不改，上线前统一收紧”（`:99,252`）。
- 告警去重只按“同任务+同类型+未处理”，已处理后再报会新增一条；报告认为这是设计口径（`:97,250`）。
- 无 Elasticsearch/时序库；分页与回放直接查 MySQL，数据量上来后性能 **未验证**。
- 无轨迹纠偏、无里程统计口径说明、无冷链温度等扩展遥测。
- 与调度/ETA 的闭环只在告警层，未反写任务预计到达时间（ETA 偏离扫描是独立任务）。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| TRK-01 | 每个轨迹点必须有租户、业务类型、业务 ID、时间、原始坐标与 BD09 坐标 | 满足（落库结构） |
| TRK-02 | 回放按时间升序；最新位置每个业务 ID 只返回一条 | 满足（69 报告 TRACE 组 5/5） |
| TRK-03 | 未带 Same-Token 直连 netty 必须 401 | 满足（69 报告 `:62`） |
| TRK-04 | 登录用户只能查自己有权查看的车辆/任务轨迹 | **不满足**（P2-06） |
| TRK-05 | 超速/偏航/离线告警可分级、可处理、处理留痕 | 满足 |
| TRK-06 | 已处理告警重复上报不得静默覆盖处理结果 | 满足（新增记录，不覆盖） |

**与文档冲突**

- 功能说明书称“轨迹管理 GPS 上报接入（Netty 长连接）、最新位置、历史轨迹、轨迹回放”（`:105`）成立。
- 功能说明书称“告警分级、去重、可查”（`:106`）中的“去重”只覆盖未处理告警，已处理复发会新增；对外应解释口径。

**关键文件**

- `itxinfei-logistics-netty/src/main/java/com/itxinfei/logistics/controller/GpsTraceController.java`
- `itxinfei-logistics-netty/src/main/java/com/itxinfei/logistics/listener/RabbitGpsTraceConsumer.java`
- `itxinfei-logistics-netty/src/main/java/com/itxinfei/logistics/controller/AlarmController.java`
- `itxinfei-logistics-web/itxinfei-logistics-web-driver/src/main/java/com/itxinfei/logistics/controller/CargoController.java`

---

### 3.6 末端取派与签收

**业务目标**：快递员能取件、入库、交接、派送、签收/拒收，并留下可追溯的 POD 凭证。

**主流程**

1. 快递员查看待取件/待妥投任务与数量（`CourierController.java:119,195`）。
2. 取件/扫码接单 → 入库/交接（`warehousing`/`handover`）。
3. 派送前把订单从 7/8 补到 9（派送中），再妥投。
4. 妥投：运单置签收/拒收 → 订单置 10/11 → 派件任务置 COMPLETED，写签名/照片/备注。
5. 发布 `OrderDeliveredEvent`，触发结算与通知。
6. 自提点：`pickup-arrive` 只打标记，订单仍停 9，待客户自取核销。

**已实现**

- 任务列表/数量、扫码、入库、交接、妥投、自提点入库：`CourierController.java:119-719`。
- 归属校验：妥投前校验任务 `courierId` 与当前用户一致（`:569-573`）；P0-02 修复后三个写端点均加 `OwnershipAssert`（69 报告 `:189`）。
- 幂等与终态守卫：已妥投/已取消拒绝重复操作（`:574-581`）。
- 状态机前置流转：7/8 → 9 → 10/11（`:591-596`；`advanceToDispatching` `:779-795`）。
- POD：签名必填（签收）、拒收原因必填、照片最多 3 张（`:521-544`）。
- 事件发布：`OrderDeliveredEvent`（`:626-642`）。

**部分实现 / 缺失**

- **三次 Feign 写无事务无补偿（核心）**：运单 → 订单 → 派件任务顺序写，任一步失败直接返回错误，已成功的步骤不回滚；代码注释也承认“Feign 会把 OMS 业务错误体反序列化成空 DTO，必须按 id 判空”（`:600-605`）。
- 无本地消息表/补偿任务：事件发布失败只记日志（`:639-642`），结算靠 MQ 消费与签收同步双触发，签收半成品不会自动修复。
- 无“签收前置校验清单”的统一编排：支付、异常、身份核验、禁运品等都不在签收门禁。
- 身份证核验页面存在（移动端 `courier/task/verify`），但后端是否真正校验身份证与收件人一致，本轮 **未验证**。
- 离线签收/弱网重试：移动端宣称有离线能力，本轮未验证（**未验证**）。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| SIG-01 | 只有任务归属快递员本人可妥投 | 满足（P0-02 已修） |
| SIG-02 | 已妥投/已取消任务不得重复妥投 | 满足 |
| SIG-03 | 签收必须带签名；拒收必须带原因；照片最多 3 张 | 满足 |
| SIG-04 | 妥投成功后运单、订单、派件任务三者状态一致 | 正常路径满足；失败路径 **不满足** |
| SIG-05 | 任一步失败必须可补偿到一致，或整体回滚 | **不满足** |
| SIG-06 | 未支付订单是否允许签收，按第 4.1 节裁决 | 当前无门禁 |

**与文档冲突**

- 功能说明书称“每个环节都有状态记录、操作人和时间戳，异常单独记录”（`:40`），正常路径成立；但跨服务失败时会出现“运单已签收、订单未签收”的半成品，文档未提示。
- 功能说明书称“司机作业各有独立状态机”（`:243`）。实际 `DriverJobStatus` 只在创建时置 PENDING、发运时直接置 PROCESSING（`DriverJobServiceImpl.java:33`；`LoadPlanServiceImpl.java:768`），没有统一校验器。

**关键文件**

- `itxinfei-logistics-web/itxinfei-logistics-web-courier/src/main/java/com/itxinfei/logistics/controller/CourierController.java`
- `itxinfei-logistics-work/src/main/java/com/itxinfei/logistics/service/impl/TaskPickupDispatchServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/listener/SettlementDeliveredListener.java`

---

### 3.7 异常与理赔

**业务目标**：运输过程中的延误、破损、丢失、拒收等能被上报、处理、定责、赔付，并留下证据链。

**主流程**

1. 司机/快递员异常上报：类型 + 照片 + 备注 → `iot_alarm_record`。
2. 管理端告警分页 → 标记已处理（处理人/时间/备注）。
3. 订单异常：登记（类型 1 滞留/2 破损/3 退回/4 其他）→ 处理（1→2）。
4. 理赔：登记 → 定责 → 赔付；状态机 REGISTERED→RESPONSIBILITY_CONFIRMED→COMPENSATED，或 CANCELLED。
5. 运费审批：SUBMITTED→APPROVED/REJECTED/WITHDRAWN；审批通过≠打款。
6. 超时升级：XXL-Job `claimOverdueEscalationTask`。

**已实现**

- 异常上报三类校验：类型、照片、备注；快递员只能报配送类（`AlarmController.java:192-225`）。
- 去重：同任务+同类型+未处理返回 `duplicated=true`（`:256-260`；`AlarmRecordServiceImpl.saveIfNotDuplicate`）。
- 订单异常登记/处理：`OrderExceptionServiceImpl.java:43-99`；类型范围与描述长度校验（`:47-58`）。
- 理赔状态机：`ExceptionClaimServiceImpl.java:321`；控制器注释明确“统一走 validateExceptionClaimTransition”（`ExceptionClaimController.java:28`）。
- 运费审批状态机：`FreightApprovalServiceImpl.java:111,162`。
- 超时升级任务：`ClaimOverdueEscalationTask.java:29`。
- 决策留痕：`oms_decision_log` + `DecisionLogController`。

**部分实现 / 缺失**

- **赔付不出款**：理赔“已赔付”只是内部状态，代码明确外部资金/税控不接（`SettlementServiceImpl.java:32-34`；`FreightApprovalController.java:25`）。
- **订单异常无统一状态机**：只用 `handleStatus=1/2` 两个值，`handle()` 有“已处理拒绝重复”的 if 判断（`OrderExceptionServiceImpl.java:84-88`），但没有流转图、没有历史表；功能说明书 `:79` 说的“滞留/退回/破损专用状态”实际是 `exception_type`，订单本体状态不变（`OrderExceptionController.java:44` 注释“登记订单异常（不改订单状态）”）。
- 告警与理赔未打通：告警处理不会自动生成理赔单，需要人工另建。
- 无证据链完整性校验（照片是否可访问、是否被替换）。
- 无赔付金额计算规则（按保价/按重量/按责任比例）在代码中的统一实现，**未验证**是否存在手工录入。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| EXC-01 | 异常上报必须带照片与备注，类型必须在白名单 | 满足 |
| EXC-02 | 同一任务同类型未处理告警重复上报不得新增 | 满足 |
| EXC-03 | 已处理告警再次上报应新增记录而非覆盖 | 满足（设计口径） |
| EXC-04 | 理赔状态只能 1→2→3 或 1→4，禁止跳变/回退 | 满足（状态机） |
| EXC-05 | 已赔付/已取消理赔不得再定责 | 满足（服务层闸门） |
| EXC-06 | 订单异常处理必须幂等，已处理不得重复处理 | 满足（if 判断） |
| EXC-07 | 订单异常需有独立流转图与历史 | **不满足** |
| EXC-08 | 理赔赔付必须产生财务凭证/冲减应收 | **不满足** |

**与文档冲突**

- 功能说明书 `:79` “订单异常处理 滞留/退回/破损专用状态与处理入口”容易被读成订单状态；实际订单状态不变，只有异常类型 + 处理状态。
- 功能说明书 `:243` “司机作业各有独立状态机”不成立（见 3.6）。

**关键文件**

- `itxinfei-logistics-netty/src/main/java/com/itxinfei/logistics/controller/AlarmController.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/OrderExceptionServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/ExceptionClaimServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/FreightApprovalServiceImpl.java`

---

### 3.8 结算对账

**业务目标**：签收后自动形成应收，按客户/账期归集账单，完成对账、核销、开票，形成可财务使用的闭环。

**主流程**

1. 签收事件 → `SettlementService.settle`（同步兜底 + MQ 监听双触发）。
2. 幂等生成 `oms_freight_detail`（运费）与 `oms_settlement_order`（应收、待对账、金额=订单金额）。
3. 按客户 + 账期归集结算单 → `oms_freight_bill`（待确认）。
4. 对账：比较账单总额与归集结算单合计，输出差异。
5. 确认账单（0→1，结算单 0→1）→ 核销（1→2，结算单 1→2）。
6. 作废/争议：释放结算单回待对账；发票申请→提交→开具→邮寄→作废。

**已实现**

- 签收自动结算、REQUIRES_NEW 隔离、幂等唯一索引：`SettlementServiceImpl.java:60-70,73-150`。
- MQ 监听与租户上下文兜底：`SettlementDeliveredListener.java:58-100`。
- 账单生成/对账/确认/核销/作废/争议：`FreightBillServiceImpl.java:70,146-190,193-214,220-285`。
- 发票全流程：`InvoiceServiceImpl.java:39-159`。
- 理赔扣减参与对账：`FreightBillServiceImpl.java:185-190`（`claimDeductByOrder`）。
- 司机结算、费用项、运费审批均有独立模块/接口。

**部分实现 / 缺失**

- 费用明细只有“运费”一项：`SettlementServiceImpl.java:98-99` 注释明确后续才拆首重/续重/保价/上楼。
- 无费率卡、无拼车拆分、无按线路/货型/客户等级的复杂计价；功能说明书自己也承认“更深度的费率卡、拼车拆分与完整对账闭环仍在建设中”（`:140`）。
- 账单/发票状态是“散落的 if 判断 + 条件更新”，不在统一状态机，无 `work_status_transition_history` 式留痕：
  - 账单：`FreightBillServiceImpl.java:195-198,222-225,251-255,291-295`。
  - 发票：`InvoiceServiceImpl.java:81-83,106-108,130-132,152-154`。
- 真实收款、付款、数电票开具均未接（`SettlementServiceImpl.java:32-34`）。
- 69 报告 P2-02：3 张 dev 账单为种子数据，未执行归集回写 `bill_id`，导致账单金额与结算单不匹配（`:89`）；属数据未闭环，不是代码缺陷，但会误导验收。
- `oms_order_fee` 在 69 报告被称为“死表”（`:92`）；实测有 `OrderFeeController`/`OrderFeeServiceImpl`/`OrderFeeMapper`，支持人工补录与按配置自动生成（`OrderFeeController.java:88-104`），只是 dump 中 0 行。**该结论应修正为“数据为空、非死表”**。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| FIN-01 | 一个订单只能生成一张应收结算单 | 满足（先查后建 + 唯一索引） |
| FIN-02 | 结算失败不得影响签收结果 | 满足（REQUIRES_NEW + 不回抛） |
| FIN-03 | 账单金额必须等于归集结算单合计；不一致必须可解释 | 满足校验；dev 种子数据不满足（P2-02） |
| FIN-04 | 账单确认后结算单联动 0→1；核销后 1→2 | 满足 |
| FIN-05 | 作废账单必须释放结算单回待对账 | 满足 |
| FIN-06 | 已作废发票不得再开具 | 满足 |
| FIN-07 | 退款必须生成红字/冲减应收 | **不满足** |
| FIN-08 | 账单/发票状态流转必须有统一状态机与历史 | **不满足** |

**与文档冲突**

- 功能说明书 `:137` “运费账单生成与核对”成立；`:140` 已如实提示深度能力在建。
- 69 报告 P3-01 “`oms_order_fee` 死表”不成立（有完整代码，数据为空）。

**关键文件**

- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/SettlementServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/FreightBillServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/InvoiceServiceImpl.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/listener/SettlementDeliveredListener.java`

---

### 3.9 EMS 收件分拣

**业务目标**：支持快递型业务的批量收件、按目的地规则分拣、按线路交接发运。

**主流程**

1. `POST /ems/intake/batch` 批量收件：逐行建订单 + 货物明细 + 收件清单。
2. 维护路由规则（目的地前缀、优先级、线路、启停）。
3. `POST /ems/sort` 执行分拣：启用规则按 priority/前缀长度排序，命中线路生成装车清单，重跑幂等覆盖。
4. `POST /ems/handover` 按线路汇总已分拣未交接运单，落交接单。
5. 管理端 EMS 页面：收件清单/路由规则/装车清单/交接。

**已实现**

- 后端：`EmsController.java:37-120`（批量收件、收件分页、规则分页/保存/启停、执行分拣、装车清单、发运交接）。
- 服务：`EmsServiceImpl.java:56-140`（逐单走 `calculateAmount → saveOrder → cargo → intake record`）；分拣 `:227-266`；交接 `:323-357`。
- 表：`ems_intake_record`、`ems_sort_rule`、`ems_sort_result`、`ems_handover_record`。
- 前端：`admin-ui-vue3/src/views/ems/index.vue`；API `/api/manager/ems`（`api/ems/index.ts`）。
- 管理端 BFF：`web-manager/.../controller/EmsController.java`。

**部分实现 / 缺失**

- 无分拣/交接状态机：收件清单只有 `sortStatus 0/1`，交接只落记录，没有“已交接→已发运→已到达”的流转校验。
- 与调度/配载未打通：分拣结果不生成运输任务/配载方案，`EmsServiceImpl` 注释也写“派件流转复用 DIS，不在本域新建状态机”。
- 分拣规则只有“目的地前缀 + 优先级”，无体积/重量/货型/时效/多段路由。
- 无扫码枪/称重设备/面单打印集成；批量收件是表单录入。
- dump 中四张 EMS 表均无 INSERT（0 条种子数据），端到端可用性 **未验证**。
- 功能说明书完全未提 EMS（`:60-176` 无 EMS 章节），属于文档缺项而非冲突。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| EMS-01 | N 条收件明细成功 M 条则生成 M 个订单与 M 条收件记录，失败行有日志 | 满足（逐行 try/记录） |
| EMS-02 | 运单号 = 订单号（雪花 ID 字符串），一单一记录 | 满足（`EmsServiceImpl.java:138`） |
| EMS-03 | 分拣只使用启用规则；同目的地按优先级/前缀长度命中唯一线路 | 满足 |
| EMS-04 | 重复执行分拣必须幂等覆盖，不重复生成装车清单 | 满足（注释与实现） |
| EMS-05 | 交接只能汇总“已分拣未交接”运单 | 满足（服务逻辑） |
| EMS-06 | 交接后必须有状态流转与回传 | **不满足** |

**关键文件**

- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/controller/EmsController.java`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/EmsServiceImpl.java`
- `itxinfei-logistics-admin-ui-vue3/src/views/ems/index.vue`
- `itxinfei-logistics-admin-ui-vue3/src/api/ems/index.ts`

---

### 3.10 会员与地址簿

**业务目标**：管理寄件客户档案、常用地址，并让协议价能按会员生效。

**主流程**

1. 管理端会员 CRUD/启停。
2. 客户端地址簿 CRUD、设默认地址。
3. 下单时选择地址簿，透传省/市/区/街道/村与经纬度。
4. 会员命中协议价时，试算优先使用协议价。

**已实现**

- 会员：`MemberController.java:27-175`（新增、详情、分页、修改、删除、禁用、启用）。
- 地址簿：`AddressBookInternalController.java:39-160`（新增、详情、分页、修改、删除、默认地址互斥）。
- 客户端地址入口：`web-customer/.../AddressBookController.java:38`。
- 下单透传地址与村级字段：`MailingController.java:140-160`。
- 协议价：`PriceAgreement` 实体 + `OrderServiceImpl.tryCalculateByAgreement`（`:451-468`）。
- 表：`member_info`、`member_address_book`、`oms_price_agreement`。

**部分实现 / 缺失**

- **会员等级不存在**：`member_info` 表字段只有 `phone/nickname/avatar/id_card_no/id_card_verify/status/...`（dump `:1504-1520`），`Member.java` 也无等级/积分字段；功能说明书 `:128` 写“会员档案、地址簿、等级与维护”，与代码不符。
- 身份证核验只有 `id_card_verify` 字段，无核验流程/第三方接口证据（**未验证**）。
- 地址簿归属校验需逐端点确认；内部接口按 `memberId` 入参，BFF 是否强制当前会员，本轮 **未验证**。
- 无会员注册/注销自助流程的证据；客户端登录依赖认证账号映射会员（`web-customer/.../UserController.java:38-44`）。
- 无会员信用/欠款与下单门禁联动（`CustomerCreditController` 存在，但与本域关系 **未验证**）。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| MEM-01 | 同租户手机号唯一 | 满足（`uk_tenant_phone`） |
| MEM-02 | 禁用会员不能继续下单 | **未验证** |
| MEM-03 | 每个会员最多一个默认地址 | 满足（设默认时先清同会员其他默认） |
| MEM-04 | 地址簿只能操作本人地址 | 内部接口按 `memberId`；BFF 校验 **未验证** |
| MEM-05 | 协议价按会员+重量+业务日期命中版本 | 满足 |
| MEM-06 | 会员等级/积分 | **不满足**（无字段） |

**与文档冲突**

- 功能说明书 `:128` “等级与维护”不成立。

**关键文件**

- `itxinfei-logistics-user/src/main/java/com/itxinfei/logistics/controller/MemberController.java`
- `itxinfei-logistics-user/src/main/java/com/itxinfei/logistics/controller/AddressBookInternalController.java`
- `itxinfei-logistics-user/src/main/java/com/itxinfei/logistics/entity/Member.java`
- `deploy/xinfei_tms_full_dump_20261213.sql:1504-1520`

---

### 3.11 权限与多租户

**业务目标**：四端共用一套登录与权限模型，租户之间数据隔离，越权请求在网关和业务层都被拦住。

**主流程**

1. 网关 `SaReactorFilter` 校验登录态，白名单只放行登录、附件查看、分享页、健康检查。
2. 网关剥离客户端伪造的 `tenantId/userid`，按 token 重新注入，并注入 Same-Token。
3. 下游服务用 `TenantLineInnerInterceptor` 按 `tenant_id` 过滤；无租户头回落 0。
4. auth 提供 RBAC：用户/角色/菜单/部门/租户/字典/参数等。
5. BFF 通过 `@SaCheckPermission` 或角色接口做端点级校验。

**已实现**

- 网关登录闸门与白名单：`SaTokenConfigure.java:33-70`。
- 防伪造与 Same-Token：`ForwardSameTokenFilter.java:31-70`。
- 网关路由：`gateway/.../application.yml:45-115`；`/api/v1/**` 到 auth（`:54-57`）。
- 租户插件：`oms/.../MybatisPlusConfig.java:33-70`；无头回落 0（`:70`）。
- RBAC：`auth/.../v1/` 17 个 Controller（用户/角色/菜单/部门/租户/套餐/字典/参数/公告/日志/在线用户/缓存/健康/授权等）。
- 角色数据源：`auth/.../config/StpInterfaceImpl.java`。

**部分实现 / 缺失**

- **网关只做登录、不做角色**：`SaTokenConfigure.java:57-61` 注释明确“不在此做角色鉴权”，角色下沉到 auth 与各 BFF；下沉覆盖不均。
- **移动端可拉管理端菜单（P2-04）**：69 报告实测“移动端子账号 token 可拉取管理端全部菜单/接口”，根因是权限模型只到登录态，且 dev 账号绑了 ADMIN 角色（`:91`）。
- **轨迹无数据级归属（P2-06）**：见 3.5。
- **租户回落 0**：无 `tenantId` 头的请求会按租户 0 查询/写入；69 报告曾出现 `iot_alarm_record.tenant_id=0` 脏数据（`:90`）。
- BFF 的 `@SaCheckPermission` 覆盖需要逐端点盘点；本轮只确认存在（如 `web-manager/.../OrderController.java:74,82`），未做全量覆盖率统计（**未验证**）。
- 无字段级脱敏策略的统一实现证据（分享页声称脱敏，`SaTokenConfigure.java:50-54`；具体字段 **未验证**）。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| SEC-01 | 无 token 访问受保护路径返回 401 | 满足（69 报告 AUTH 组） |
| SEC-02 | 客户端伪造 `tenantId/userid` 必须被剥离 | 满足（网关 filter） |
| SEC-03 | 跨租户读写必须被租户插件拦截 | 代码具备；运行期 **未验证** |
| SEC-04 | 移动端角色不得访问管理端菜单/接口 | **不满足**（P2-04） |
| SEC-05 | 用户只能查本人订单/任务/轨迹 | 订单/任务部分满足；轨迹 **不满足** |
| SEC-06 | 无租户上下文不得写入 tenant_id=0 | **不满足**（回落 0 是现状） |

**与文档冲突**

- 功能说明书 `:247` “Sa-Token 多租户认证，网关统一校验，业务侧只写业务；菜单/按钮按角色动态下发”只描述了目标态；移动端越权与管理端菜单可拉是已知缺口（69 报告 `:91`）。

**关键文件**

- `itxinfei-logistics-gateway/src/main/java/com/itxinfei/logistics/gateway/config/SaTokenConfigure.java`
- `itxinfei-logistics-gateway/src/main/java/com/itxinfei/logistics/gateway/filter/ForwardSameTokenFilter.java`
- `itxinfei-logistics-gateway/src/main/resources/application.yml`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/config/MybatisPlusConfig.java`
- `itxinfei-logistics-auth/src/main/java/com/itxinfei/logistics/auth/config/StpInterfaceImpl.java`

---

### 3.12 四端前端

**业务目标**：管理端、客户端、快递员端、司机端共用同一套后端契约，页面能真实调用接口，不是演示壳。

**主流程**

1. 管理端按菜单动态注册路由，`src/views` 下组件由 `router/views.ts` 映射。
2. 移动三端按各自 `pages.json` 注册页面，共享登录态、请求拦截、坐标转换。
3. 所有端走网关 `/api/manager/**` 或 `/api/web-{driver,courier,customer}/**`。

**已实现**

- 管理端：`src/views` 下 160 个 `.vue`；排除 `redirect.vue`、`iframe.vue` 两个基础设施页为 158 个；其中 103 个非 `components` 目录页面、57 个页面内组件；`src/components` 另有 31 个共享组件。路由/菜单由 `router/views.ts` 动态解析。
- 移动端：customer 13 条、courier 14 条、driver 16 条注册，合计 43 条；其中 4 条为跨端公共页（协议 ×3、分享 ×1），业务页 39 个（客户 11 / 快递员 13 / 司机 15）。相比文档的 38 个业务页，多出的 1 个是司机端新增的 `driver/kpi` 页。
- 页面与后端主链基本对齐：下单、运单、轨迹、任务、签收、异常、结算、EMS 都有真实 API（见各域）。
- 设计令牌：管理端 `tokens.css`，移动端 `shared/styles/tokens.scss`，官网映射 `DESIGN.md`。

**部分实现 / 缺失**

- **空壳页面（仅前端）**：审批流（`views/workflow`）、动态表单（`views/dynamic-form`）、代码生成器（`views/codegen`）。前端调用 `/api/v1/workflow|forms|codegen`（`api/workflow/index.ts:23`、`api/form/index.ts:14`、`api/codegen/index.ts:5`），网关把这些路径全部路由到 auth（`gateway/.../application.yml:54-57`），auth 的 `controller/v1` 17 个 Controller 中没有对应实现，仓库无 Flowable 依赖、dump 中也没有流程/表单/代码生成表。代码生成器的“写入本地”用浏览器 File System Access API（`views/codegen/composables/useLocalWrite.ts:9`），但“预览/配置/下载”仍依赖不存在的后端。
- **设计令牌命名漂移**：`DESIGN.md:22` 定义 `--c-primary`；管理端用 `--brand`（`tokens.css:13-18`）；移动端用 `--c-primary`（`tokens.scss:131-136`）。管理端新页面与设计真源不一致，UI 门禁无法用同一套变量名校验。
- **0 个前端单测**：`admin-ui-vue3` 与 `mobile` 均无 `*.spec.*`/`*.test.*`，`package.json` 无 test 脚本。
- 页面数量与文档不一致：文档 140（86 页面 + 54 组件，`项目功能说明书.md:62,281`），实测 158/160；文档 38 移动页（`:182,282`），实测 43 注册/39 业务；文档 86 表（`:283`），实测 94。
- 移动端“离线能力/坐标转换/请求拦截”有共享代码，但本轮未逐端验证离线补传与弱网重试（**未验证**）。
- 管理端存在 22 个 demo 组件页、3 个 error 页、`redirect/iframe/placeholder` 等非业务页；按“路由级页面”统计时需要剔除，否则数字继续漂移。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| UI-01 | 每个菜单页面必须有对应后端接口，不允许 404 空壳 | **不满足**（审批/表单/代码生成） |
| UI-02 | 页面数量统计口径固定为“业务路由页 + 页面内组件 + 共享组件”，并与文档同步 | **不满足**（三套数字） |
| UI-03 | 所有端颜色变量统一使用 `DESIGN.md` 的 `--c-primary*` | **不满足**（管理端 `--brand*`） |
| UI-04 | 关键页面有单测或至少 E2E 冒烟 | **不满足**（0 前端单测） |
| UI-05 | 移动端页面注册数与 `pages.json` 一致 | 满足（以 pages.json 为真源） |

**与文档冲突**

- 数字：140/38/86 vs 158/43/94（见 0.3 第 11 条）。
- 功能说明书把审批、动态表单、代码生成列为功能（`:142-149,172-176`），实际仅前端。
- 功能说明书 `:249` 仍称“提供单体版”，69 报告 `:368` 明确 monolith 已停用（commit `88f817a0` 标注）。

**关键文件**

- `itxinfei-logistics-admin-ui-vue3/src/views`
- `itxinfei-logistics-admin-ui-vue3/src/router/views.ts`
- `itxinfei-logistics-admin-ui-vue3/src/tokens.css`
- `itxinfei-logistics-mobile/{customer,courier,driver}/src/pages.json`
- `itxinfei-logistics-mobile/shared/styles/tokens.scss`

---

### 3.13 横切专项：OR-Tools 与规则引擎

**业务目标**：用规则引擎解决“改价不改代码”，用求解器解决“配载/排线最优化”。

**已实现**

- Drools：1 个 DRL、4 条规则；`ChargeRuleController` 支持规则增删改与 `reload`；规则按 `rule_key=tms`、`tenant_id=0` 加载（`ReloadDroolsRulesService.java:27-45`）。
- OR-Tools：独立 `itxinfei-logistics-optimizer` 服务，提供 `/api/v1/optimizer/load-plans/solve` 等端点（`optimizer/.../LoadPlanController.java:16-42`），默认引擎 RULE，OR-Tools 开关默认 false（`optimizer/application.yml:56,66-67`）。

**部分实现 / 缺失**

- Drools 热加载只在本实例内存生效：`volatile KieContainer` + 本地锁，无 MQ/配置中心广播；多实例部署时各实例规则版本可能不同（**推断**，无运行验证）。
- 规则只有 4 条，价格写死；改价需要改 DRL 或改库中脚本，仍需理解规则语法。
- 协议价优先于 Drools，平台规则只覆盖“无协议客户”。
- OR-Tools 无业务调用方：optimizer 外部引用只有 monolith 与 deploy 配置，主链（dispatch/work）没有 Feign 客户端调用它；因此当前“智能配载”实际是 common 的 BFD 规则引擎。
- optimizer 的 Rule 引擎也委托 common `LoadPlanEngine`，不再维护独立 BFD（`optimizer/.../RuleLoadPlanEngine.java:24-26`），这是好事，避免双实现。
- 无求解超时/降级/结果对比的线上证据（配置有 `preview-time-limit-ms` 等，但未接主链）。

**可验收规则**

| 编号 | 规则 | 当前是否满足 |
|---|---|---|
| RUL-01 | 修改规则后不重启即可生效 | 单实例满足；多实例 **不满足** |
| RUL-02 | 规则编译失败必须保留上一版可用容器并提示 | 满足（`ReloadDroolsRulesService.java:72-79`） |
| RUL-03 | 多实例同单同价 | **不满足**（推断） |
| RUL-04 | OR-Tools 接入后必须有超时与降级到 RULE | 未接入，规则未定义 |
| RUL-05 | 规则变更必须留痕/可回滚 | 规则有 createBy/updateBy；版本回滚 **未验证** |

**关键文件**

- `itxinfei-logistics-oms/src/main/resources/rules/orderAmountCalc.drl`
- `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/ReloadDroolsRulesService.java`
- `itxinfei-logistics-optimizer/src/main/resources/application.yml`
- `itxinfei-logistics-optimizer/src/main/java/com/itxinfei/logistics/optimizer/api/LoadPlanController.java`

---

## 4. 待裁决口径清单

> 这 6 项不锁定，开发无法给出稳定验收标准；建议由产品负责人牵头，财务/运营/架构共同拍板。

### 4.1 支付是否前置

| 项 | 内容 |
|---|---|
| 现状 | 支付单可创建、可回调、可退款；`payment_status` 写入后无人读取；未支付订单可调度、取件、签收 |
| 选项 A | 全量前置：下单即付，未支付不进调度 |
| 选项 B | 全量后置：签收后/账期结算，支付只做记账 |
| 选项 C | 分层：散客前置、协议客户月结；按客户类型决定是否卡履约 |
| 影响 | 订单状态机、调度取数、签收门禁、退款/取消、客户端 UX、财务对账 |
| 建议 | **C**。散客前置能防坏账，协议客户后置符合 B 端习惯；需要新增“客户结算方式”字段与调度/签收门禁 |
| 证据 | `PayServiceImpl.java:106-184,267-270`；`TaskOrderClassifyServiceImpl.java:108-109`；`CourierController.java:509-644` |

### 4.2 客户状态 7 档还是 4 档

| 项 | 内容 |
|---|---|
| 现状 | 移动端展示映射是 7 档（`mobile/customer/src/common/constants.ts:9-22`）；客户端列表筛选是 4 档“全部/进行中/已完成/已取消”，拒收归入已完成（`MailingController.java:1013-1029`） |
| 选项 A | 以 7 档为唯一口径，筛选也改成 7 档 |
| 选项 B | 以 4 档为唯一口径，展示合并 |
| 选项 C | 展示 7 档、筛选 4 档，明确“展示粒度 ≠ 筛选粒度” |
| 影响 | 客户端文案、客服口径、报表分组、测试用例 |
| 建议 | **C**，并在接口文档冻结：`status-filters` 返回 4 档，详情返回 12 码 + 7 档文案；禁止页面再硬编码第三套 |
| 证据 | 上述两处；功能说明书 `:44-54` 写 7 档 |

### 4.3 审批流保留还是下架

| 项 | 内容 |
|---|---|
| 现状 | 前端有流程设计器、发起、待办/已办；后端无 Controller、无 Flowable、无表；`/api/v1/workflow` 会被网关转到 auth 并 404 |
| 选项 A | 下架菜单与路由，标注“未开放” |
| 选项 B | 接 Flowable（或自研轻量审批表），补齐后端 |
| 选项 C | 保留页面但只做演示，明确水印/提示“演示数据” |
| 影响 | 对外承诺、演示可信度、开发工作量 |
| 建议 | **A**。当前保留只会制造“功能存在”的误解；若确有审批需求，单独立项按 B 做，不在本轮主链里 |
| 证据 | `api/workflow/index.ts:23`；`gateway/.../application.yml:54-57`；auth `controller/v1` 目录；无 Flowable 依赖；dump 无流程表 |

### 4.4 OR-Tools 是否接入

| 项 | 内容 |
|---|---|
| 现状 | 独立服务、默认 RULE、OR-Tools 默认关闭、主链无调用方；common BFD 已能满足容量硬约束 |
| 选项 A | 保持独立试点，不接主链，文档标注“未接入” |
| 选项 B | 接入 dispatch 配载，Feign 调用 + 超时 + 降级 RULE |
| 选项 C | 移除 optimizer，减少运维面 |
| 影响 | 调度效果、部署复杂度、运维成本、验收口径 |
| 建议 | **A** 短期、**B** 中期。先把“规则版 BFD”作为可用口径验收；OR-Tools 接入必须带超时/降级/结果对比，否则不要进主链 |
| 证据 | `optimizer/application.yml:56,66-67`；`optimizer/.../LoadPlanController.java:16-42`；主链无 Feign 调用 |

### 4.5 权限与租户收紧范围

| 项 | 内容 |
|---|---|
| 现状 | 网关只校验登录；角色下沉到 auth/BFF；移动端可拉管理端菜单（P2-04）；轨迹无数据级归属（P2-06）；无租户头回落 0 |
| 选项 A | 只收紧移动端角色与菜单，不管数据级 |
| 选项 B | 建立“资源归属矩阵”：订单/任务/运单/轨迹/账单分别定义 owner 与可见角色，逐端点加校验 |
| 选项 C | 管理端保留全局可见，移动端全部按人收口；轨迹仅管理端全局 |
| 影响 | 开发量、管理端监控能力、越权风险、租户脏数据 |
| 建议 | **C + B 的分域版**：移动端按人收口；管理端按角色 + 租户；轨迹管理端全局、客户端按订单反查；同时禁止无租户头写入（改为拒绝而非回落 0） |
| 证据 | `SaTokenConfigure.java:33-70`；`ForwardSameTokenFilter.java:31-70`；69 报告 `:91,99,252`；`MybatisPlusConfig.java:70` |

### 4.6 设计令牌命名

| 项 | 内容 |
|---|---|
| 现状 | `DESIGN.md:22` 定义 `--c-primary*`；管理端 `tokens.css:13-18` 用 `--brand*`；移动端 `tokens.scss:131-136` 用 `--c-primary*` |
| 选项 A | 管理端全量改名 `--brand* → --c-primary*` |
| 选项 B | 保留 `--brand*`，在管理端加别名 `--c-primary: var(--brand)`，新页面只用 `--c-*` |
| 选项 C | 修改 `DESIGN.md` 承认 `--brand*` |
| 影响 | UI 门禁、主题切换、组件库桥接、回归范围 |
| 建议 | **B**。别名成本最低、能立即让新页面与设计真源一致；`--brand*` 标为 deprecated，下一轮再清理。不要选 C，会让全站真源分裂 |
| 证据 | 上述三处；管理端 `--brand` 引用文件 10 个，移动端 `--c-primary` 引用文件 40 个 |

---

## 5. 风险清单

### 5.1 P0（上线/对外承诺前必须处理）

| ID | 风险 | 影响 | 证据 | 建议下一步 |
|---|---|---|---|---|
| P0-1 | 支付不驱动履约：未付款可调度、取件、签收 | 坏账、资金损失、财务无法对账 | `payment_status` 读取 0 命中；`TaskOrderClassifyServiceImpl.java:108`；`CourierController.java:509-644` | 先按 4.1 裁决；若选 C，新增“结算方式”字段与调度/签收门禁，补 3 条验收用例 |
| P0-2 | 签收三次 Feign 写无事务无补偿 | 运单/订单/任务状态不一致，结算与客服口径错乱 | `CourierController.java:582-624`；无 `@Transactional`；`pom.xml:62` | 引入本地消息表/补偿任务，或把编排下沉到有事务的服务；至少增加对账扫描与自动修复 |
| P0-3 | 计费规则多实例漂移 | 同单不同价、客诉、财务差异 | `ReloadDroolsRulesService.java:27,52-86`；DRL 仅 4 条 | 规则版本化 + 发布广播（MQ/配置中心）；试算结果落报价快照；多实例回归 |
| P0-4 | 审批/表单/代码生成空壳但菜单可见 | 对外承诺失真、演示翻车、客户信任受损 | 前端 API + auth 无 Controller + 无 Flowable + 无表 | 按 4.3 下架或明确标注；补一条“菜单-接口存在性”门禁 |
| P0-5 | 权限只到登录态，移动端可拉管理端菜单 | 越权、数据泄露、租户隔离失效 | 69 报告 `:91`；`SaTokenConfigure.java:57-61` | 按 4.5 建资源归属矩阵；移动端角色白名单；补越权回归用例 |
| P0-6 | 71MB 全量 dump 被 git 跟踪，含 BCrypt 哈希与 295 个手机号 | 合规风险、凭据泄露、仓库膨胀 | `deploy/xinfei_tms_full_dump_20261213.sql`；`sys_user` DDL `:3004`、INSERT `:3024`；29 个 BCrypt、295 个手机号 | 立即从索引移除并加 `.gitignore`；评估历史清理；轮换测试账号密码；生产数据脱敏后再入库 |

### 5.2 P1（影响质量/可维护性/验收效率）

| ID | 风险 | 影响 | 证据 | 建议下一步 |
|---|---|---|---|---|
| P1-1 | 状态机覆盖不全：司机作业/结算单/账单/发票/订单异常只有零散 if | 状态可被绕过、无历史留痕、财务口径不稳 | `DriverJobServiceImpl.java:33`；`LoadPlanServiceImpl.java:768`；`FreightBillServiceImpl.java:195-198`；`InvoiceServiceImpl.java:81-83`；`OrderExceptionServiceImpl.java:84-88` | 把 5 类对象补入 service-state，或明确“非核心状态机”并加审计 |
| P1-2 | 测试资产无 CI 承接 | 864 个 `@Test` 不跑，回归靠人 | `build-check.yml:76` 使用 `-Dmaven.test.skip=true` | CI 增加 test job（至少 common/oms/work）；前端加最小单测/E2E |
| P1-3 | 前端 0 单测 | UI 回归靠手点，空壳页无法自动发现 | `admin-ui-vue3/package.json`、`mobile/package.json` 无 test 脚本 | 先补路由可达性 + 关键表单校验测试 |
| P1-4 | 文档数字与功能声明漂移 | 选型/验收/汇报失真 | 140/38/86 vs 158/43/94；会员等级、FFD、轴载、司机作业状态机、monolith | 建立“文档-代码”核对清单，每次发版更新数字与能力状态 |
| P1-5 | 轨迹查询无数据级归属 | 任意登录用户可按 businessId 拉轨迹 | 69 报告 `:99,252`；`GpsTraceController.java:63-180` | 按 4.5 分域收紧；客户端按订单反查，管理端保留全局 |
| P1-6 | 租户缺失回落 0 | 定时任务/MQ/直连写入 `tenant_id=0` 脏数据 | `MybatisPlusConfig.java:70`；69 报告 `:90` | 改为“缺失即拒绝”或强制系统态上下文；补数据巡检 |
| P1-7 | Feign 失败静默只修了一处 | 其他写接口可能“失败返 success” | 69 报告 `:231`；`ResultUnwrapHttpMessageConverter` 已加 | 全端走查 Feign 契约，统一 Result 解码 + 调用点判空 |
| P1-8 | EMS 表无种子数据、无端到端证据 | 功能“看起来有”，实际未验证 | dump 中 4 张 EMS 表 0 条 INSERT | 补种子数据与 E2E 用例（批量收件→分拣→交接） |
| P1-9 | 设计令牌命名分裂 | UI 门禁失效、主题改造返工 | `tokens.css:13`；`tokens.scss:131`；`DESIGN.md:22` | 按 4.6 加别名并冻结新页面用法 |
| P1-10 | 外部依赖未验证：百度地图/微信/支付宝/中间件 | 生产可用性未知 | `OrderServiceImpl` 地址解析；`PayServiceImpl` 渠道；Nacos/Rabbit 配置 | 上线前做依赖清单与降级演练；密钥走仓外注入 |

---

## 6. 附录 A：模块-接口-表对照

> “接口”只列对外主入口，内部 `/internal/**` 不展开；“表”只列核心表。

| 模块 | 职责 | 主要接口 | 核心表 | 备注 |
|---|---|---|---|---|
| gateway | 网关/鉴权/转发 | `/api/auth/**`、`/api/v1/**`、`/api/manager/**`、`/api/web-*/**`、`/api/netty-service/**`、`/api/file/**`、`/api/share/**` | 无 | 端口 8760；路由 `application.yml:45-115` |
| auth | 认证/RBAC/租户 | `/api/v1/users|roles|menus|depts|tenants|dicts|configs|...` | `sys_user`、`sys_role`、`sys_menu`、`sys_tenant`、`sys_dict_*`、`sys_config`、`sys_org`、`sys_dept` | v1 下 17 个 Controller |
| oms | 订单/支付/结算/异常/EMS | `/order`、`/pay`、`/charge-rule`、`/freight-bill`、`/invoice`、`/exception-claim`、`/order-exception`、`/ems`、`/order-fee` | `oms_order`、`oms_order_cargo`、`payment_order`、`oms_settlement_order`、`oms_freight_bill`、`oms_freight_detail`、`oms_invoice`、`oms_exception_claim`、`oms_order_exception`、`ems_*` | 网关无 `/api/oms` 路由，经 BFF 暴露 |
| work | 运单/任务/取派/配载/司机作业 | `/transport-order`、`/transport-task`、`/pickup-dispatch`、`/load-plan`、`/driver-job`、`/driver-settlement` | `work_transport_order`、`work_task_transport`、`work_pickup_dispatch_task`、`work_load_plan`、`work_load_plan_order`、`work_load_scan_event`、`work_driver_job`、`work_driver_settlement*`、`work_status_transition_history` | 状态机唯一真源在 service-state |
| dispatch | 调度/线路/车次/事件 outbox | `/dispatch/board`、`/dispatch-ops`、`/schedule-job`、`/internal/event` | `disp_*`、`event_outbox` | XXL-Job 执行器 8999 |
| netty | 轨迹/告警 | `/trace/*`、`/alarm/*` | `iot_truck_location`、`iot_truck_location_archive`、`iot_alarm_record` | HTTP 8192 / TCP 8194 |
| base | 基础数据/运力 | `/truck`、`/truck-type`、`/driver`、`/fleet`、`/carrier`、`/transport-line`、`/goods-type` | `base_*` | 含年检/保险/证照提醒 |
| user | 会员/地址簿 | `/member`、`/addressBook/internal` | `member_info`、`member_address_book` | 客户端地址 BFF 在 web-customer |
| web-manager | 管理端 BFF | `/api/manager/**` | 无 mapper | 46 个 Controller |
| web-driver | 司机端 BFF | `/api/web-driver/**` | 无 mapper | 7 个 Controller |
| web-courier | 快递员端 BFF | `/api/web-courier/**` | 无 mapper | 5 个 Controller |
| web-customer | 客户端 BFF | `/api/web-customer/**` | 无 mapper | 8 个 Controller |
| optimizer | 配载/排线求解 | `/api/v1/optimizer/load-plans/solve`、`/routes/solve`、`/schedules/solve`、`/replay` | 无 | 独立部署、默认 RULE、OR-Tools 关闭 |
| service-state | 状态机唯一真源 | 无 HTTP | 无（历史由 work 写入） | 8 个 `validate*` 方法 |
| common | 共享能力 | 无独立 HTTP | 无 | 含 BFD `LoadPlanEngine`、Feign 解码、上下文 |
| service-api | Feign 契约/DTO | 无 HTTP | 无 | 改契约需全局评估 |
| monolith | 单体装配 | 无独立 HTTP | 无 | 已停用（69 报告 `:368`） |

---

## 7. 附录 B：证据索引

> 编号供第 2 节矩阵与第 5 节风险引用；路径相对仓库根目录。

| ID | 结论 | 证据 |
|---|---|---|
| E01 | 仓库 docs 下只有 2 份 Markdown | `git ls-files docs/需求文档 docs/wiki` → 仅 69 报告与功能说明书 |
| E02 | 《07/55/68/77/79》原文不在仓库 | 同 E01；代码引用 269 行（07:32、55:3、68:1、77:73、79:163） |
| E03 | 主链订单入口 | `itxinfei-logistics-oms/.../controller/OrderController.java:52,80` |
| E04 | 管理端下单/试算 | `itxinfei-logistics-web/.../web-manager/.../OrderController.java:73,81` |
| E05 | 客户端下单默认未付款 | `itxinfei-logistics-web/.../web-customer/.../MailingController.java:163` |
| E06 | 协议价优先、Drools 兜底 | `itxinfei-logistics-oms/.../service/impl/OrderServiceImpl.java:394-399,451` |
| E07 | 平台计费规则 4 条 | `itxinfei-logistics-oms/src/main/resources/rules/orderAmountCalc.drl` |
| E08 | 规则热加载仅本地内存 | `itxinfei-logistics-oms/.../ReloadDroolsRulesService.java:27,52-86` |
| E09 | 支付单/回调/退款 | `itxinfei-logistics-oms/.../service/impl/PayServiceImpl.java:106-184,195-279,329-359` |
| E10 | 支付状态写订单 | `PayServiceImpl.java:267-270,352-355` |
| E11 | dispatch/work 不读支付 | 全仓 `paymentStatus/payment_status` 命中仅 oms/web-manager/web-customer |
| E12 | 调度只按订单状态取数 | `itxinfei-logistics-dispatch/.../TaskOrderClassifyServiceImpl.java:108-109` |
| E13 | 线路 DFS 防环 | `itxinfei-logistics-dispatch/.../TaskRoutePlanningServiceImpl.java:72,375` |
| E14 | BFD 配载 | `itxinfei-logistics-dispatch/.../TaskTripsSchedulingServiceImpl.java:122`；`common/.../LoadPlanEngine.java:84,159` |
| E15 | 配载状态机 | `itxinfei-logistics-work/.../loadplan/LoadPlanServiceImpl.java:539,599,745` |
| E16 | 封签成功路径未实测 | `docs/需求文档/69-...:247` |
| E17 | 签收三次 Feign 写 | `itxinfei-logistics-web/.../web-courier/.../CourierController.java:582-624` |
| E18 | 签收归属校验与幂等 | `CourierController.java:569-581` |
| E19 | 结算自动生成 | `itxinfei-logistics-oms/.../SettlementServiceImpl.java:60-70,73-150` |
| E20 | 结算 MQ 监听 | `itxinfei-logistics-oms/.../SettlementDeliveredListener.java:58-100` |
| E21 | 账单确认/核销联动 | `itxinfei-logistics-oms/.../FreightBillServiceImpl.java:193-245` |
| E22 | 发票状态判断 | `itxinfei-logistics-oms/.../InvoiceServiceImpl.java:81-159` |
| E23 | 订单异常登记/处理 | `itxinfei-logistics-oms/.../OrderExceptionServiceImpl.java:43-99` |
| E24 | 理赔状态机 | `itxinfei-logistics-oms/.../ExceptionClaimServiceImpl.java:321` |
| E25 | 运费审批状态机 | `itxinfei-logistics-oms/.../FreightApprovalServiceImpl.java:111,162` |
| E26 | 异常上报三要素 | `itxinfei-logistics-netty/.../AlarmController.java:192-260` |
| E27 | 轨迹接口 | `itxinfei-logistics-netty/.../GpsTraceController.java:63-180` |
| E28 | GPS MQ 消费 | `itxinfei-logistics-netty/.../RabbitGpsTraceConsumer.java:249` |
| E29 | EMS 收件/分拣/交接 | `itxinfei-logistics-oms/.../EmsController.java:37-120`；`EmsServiceImpl.java:56-140,227-266,323-357` |
| E30 | EMS 表无种子数据 | dump 中 4 张 EMS 表 INSERT 均为 0 |
| E31 | 会员无等级字段 | `member_info` DDL `deploy/...sql:1504-1520`；`Member.java` |
| E32 | 地址簿接口 | `itxinfei-logistics-user/.../AddressBookInternalController.java:39-160` |
| E33 | 状态机 8 个 validate | `itxinfei-logistics-service-state/.../StateTransitionValidator.java:329-581` |
| E34 | 订单状态 12 码流转 | `.../enums/OrderStatusTransitions.java:46-106` |
| E35 | 运输任务状态校验与留痕 | `itxinfei-logistics-work/.../TaskTransportServiceImpl.java:192-210` |
| E36 | 司机作业状态直写 | `itxinfei-logistics-work/.../DriverJobServiceImpl.java:33`；`LoadPlanServiceImpl.java:768` |
| E37 | 网关只做登录 | `itxinfei-logistics-gateway/.../SaTokenConfigure.java:33-70` |
| E38 | 网关注入/剥离租户头 | `itxinfei-logistics-gateway/.../ForwardSameTokenFilter.java:31-70` |
| E39 | `/api/v1/**` 路由到 auth | `itxinfei-logistics-gateway/src/main/resources/application.yml:54-57` |
| E40 | auth v1 无 workflow/form/codegen | `itxinfei-logistics-auth/.../controller/v1/` 17 个文件 |
| E41 | 无 Flowable 依赖 | 全仓 `pom.xml` 无 `flowable` |
| E42 | 前端空壳 API | `admin-ui-vue3/src/api/workflow/index.ts:23`；`api/form/index.ts:14`；`api/codegen/index.ts:5` |
| E43 | 设计令牌三分裂 | `admin-ui-vue3/src/tokens.css:13`；`mobile/shared/styles/tokens.scss:131`；`DESIGN.md:22` |
| E44 | CI 跳过测试 | `.gitea/workflows/build-check.yml:76` |
| E45 | dump 被跟踪且含 PII | `git ls-files deploy/xinfei_tms_full_dump_20261213.sql`；71M；BCrypt 29、手机号形态 295 |
| E46 | 69 报告结论 | `docs/需求文档/69-...:13-18,89,91-95,99,247,368` |
| E47 | 功能说明书数字与能力声明 | `docs/wiki/项目功能说明书.md:62,97,99,128,140,182,243,267,281-284,249` |
| E48 | P0-02/P0-03 已修 | 69 报告 `:94-95,189-201` |
| E49 | monolith 停用 | 69 报告 `:368` |
| E50 | 表结构 94 张 | dump `^CREATE TABLE` 计数 94（含 2 张 legacy、1 张 bak、`schema_migrations`） |

**统计复现命令（只读）**

```bash
# 管理端视图
find itxinfei-logistics-admin-ui-vue3/src/views -name "*.vue" | wc -l          # 160
find itxinfei-logistics-admin-ui-vue3/src/views -name "*.vue" | grep -v "/components/" | wc -l  # 103
find itxinfei-logistics-admin-ui-vue3/src/components -name "*.vue" | wc -l     # 31

# 移动端页面
for p in customer courier driver; do grep -c '"path"' itxinfei-logistics-mobile/$p/src/pages.json; done  # 13/14/16

# 表
grep -c "^CREATE TABLE" deploy/xinfei_tms_full_dump_20261213.sql                # 94

# 测试
find . -path "*/src/test/java/*" -name "*.java" | wc -l                         # 134
grep -r "@Test" --include="*.java" . | wc -l                                     # 864
find itxinfei-logistics-admin-ui-vue3 itxinfei-logistics-mobile -name "*.spec.*" -o -name "*.test.*" | grep -v node_modules | wc -l  # 0

# 支付读取（大小写不敏感；dispatch/work/netty 应为 0）
grep -rni "paymentstatus\|payment_status" --include="*.java" --include="*.xml" itxinfei-logistics-dispatch itxinfei-logistics-work itxinfei-logistics-netty | wc -l  # 0
grep -rni "paymentstatus\|payment_status" --include="*.java" --include="*.xml" itxinfei-logistics-web | wc -l  # 5，均为赋值/置空/VO 字段，无门禁读取

# BFF mapper
for m in itxinfei-logistics-web/*/; do find "$m" -name "*Mapper.java" -o -name "*Mapper.xml" | wc -l; done  # 0/0/0/0
```

---

## 8. 附录 C：未验证清单

以下事项需要运行环境、第三方渠道或原需求文档才能确认，本轮不当作结论：

1. 真实微信/支付宝商户号、证书、回调白名单、退款时效。
2. 百度地图地址解析/距离计算的配额、稳定性、计费。
3. Nacos/RabbitMQ/Redis/MySQL/XXL-Job 在当前环境的一致性；69 报告的端口与配置只代表 2026-12-13 的 dev 环境。
4. Netty 车载终端协议兼容性、弱网重连、轨迹补传。
5. 配载封签成功路径（69 报告已注明无样本）。
6. 移动端离线能力、身份证核验、扫码枪/称重设备。
7. 多实例部署下 Drools 规则一致性（本轮为代码推断）。
8. 租户隔离的运行期效果、字段级脱敏、分享页脱敏字段。
9. 账单/发票与真实财务系统、税控系统的对接。
10. 《07/55/68/77/79》原文与“103 条功能需求”的逐条对照。
11. 性能、容量、并发、故障恢复（本轮未做压测/故障注入）。
12. 69 报告中“无未修复 P0/P1”的结论只覆盖其用例集，不覆盖支付前置、跨服务一致性、空壳页面、dump 合规等本轮新增风险。

---

## 9. 一句话收尾

**这套系统的“业务骨架”已经立住，接下来最该做的不是继续加页面，而是把支付、权限、跨服务一致性这三个口径钉死，并把文档数字与空壳功能从对外表述里清理出去。** 在这三件事完成前，任何“完成度 90%”的说法都缺乏可验收依据。
