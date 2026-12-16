# 心飞物流 TMS · 业务口径配置化调研与设计（D1–D8）

> 调研性质：只读（未改代码、未提交、未跑写盘构建）
> 代码基线：`itxinfei-logistics` 工作区 `3b927e2`（单 squash 提交快照，历史提交不可回溯）
> 标注约定：**【已验证】**＝读代码/DDL 可直接确认；**【推断】**＝基于现有结构做出的判断，需实测或产品确认
> 关联：M0 拍板包（D1–D8 口径裁决）｜I1 首批实现

---

## 0. 结论（先看这一页）

### 0.1 五条主结论

| # | 结论 | 依据 |
|---|---|---|
| C1 | **配置化底座已经存在，且比预期完整**：`sys_config` 表 + 管理端页面 + 30s 热读 + 敏感值 AES + 白名单写入，已跑通「后台改、免重启、业务侧生效」全链路 | `common/config/dynamic/DynamicConfigService.java:30-182`、`auth/.../v1/SiteSettingService.java:105-154` |
| C2 | **但它只能算「准实时」不是「立即」**：无推送通道，全靠各实例进程内 30s TTL 轮询；且**只支持平台全局**（读链路把 `tenant_id` 写死为 0） | `DynamicConfigService.java:33`（`PLATFORM_TENANT_ID = 0L`）、`:53`、`:59-68` |
| C3 | **Nacos 不能作为"后台可改立即生效"的通道**：`@RefreshScope` 全仓 0 处、`@Value` 99 处、无 `refresh-enabled` 配置 → 改 Nacos 必须重启 | 全局检索（见 §1.4） |
| C4 | **D1–D8 里真正适合"配置化"的只有 D2/D6/D7/D8 的开关与展示层**；D3（审批流本体）、D4（求解引擎入主链）、D5（安全边界）不适合配置化 | 见 §2 矩阵「建议」列 |
| C5 | **建议路线**：先补配置骨架 + D2/D6/D7/D8 低风险项；D1/D3/D4 排后且只做"开关 + 参数"；D5 只做受限白名单配置，不做可自由放开的安全开关 | 见 §4 |

### 0.2 关键判断（一句话版）

- 用户要的"不想一次定死、后台可改、改完立即生效"——**D2（状态档位）、D6（品牌/令牌值）、D8（多租户开关）今天就能做到 80%**；D7 能做到"优先级开关"，做不到"优先级自由编排"；D1/D4 需要先补数据/集成，不是配置问题。
- **真正的瓶颈不是"存不存得下配置"，而是三件事**：① 配置项无"注册表"（39 个键里 4 个已无代码消费方）；② 无版本/回滚/生效时间；③ 无租户级读取。
- **"立即生效"要分级承诺**：≤30s（现状可给）、秒级（需加推送，改动中等）、强一致（不建议承诺）。

---

## 1. 现状盘点

### 1.1 总表：七类配置基础设施

| 能力 | 落点（文件:行） | 支持热更新 | 需重启 | 多实例一致性 |
|---|---|---|---|---|
| `sys_config` 参数表 | `deploy/xinfei_tms_full_dump_20261213.sql:2253-2272`（DDL）、`:2279`（39 行种子） | 是（消费方用 `DynamicConfigService` 时） | 否 | 最终一致（各实例独立 30s TTL 缓存）【已验证】 |
| 参数配置接口（管理端） | `auth/.../controller/v1/SysConfigController.java:35`（`/sys-config`） | 是 | 否 | 同上 |
| 参数配置接口（内部） | `auth/.../controller/internal/SysConfigInternalController.java:30`（`/internal/config`）、`:63`（`/key/{key}`） | 是 | 否 | 同上 |
| 管理端页面 | `admin-ui/src/views/system/config/index.vue`（参数配置）、`admin-ui/src/views/system/site/index.vue`（站点设置） | 是 | 否 | — |
| Nacos 配置 | 11 个服务 `application.yml` 的 `spring.config.import: optional:nacos:...`（如 `oms/.../application.yml:21-22`） | **否** | **是** | 各实例启动时各读一次 |
| `@RefreshScope` | 全仓 **0 处** | 否 | 是 | — |
| `@ConfigurationProperties` | 仅 4 处：`DynamicConfigProperties`、`optimizer/.../OptimizerProperties`、两个 `*Application` | 否（无 `@RefreshScope` 包裹） | 是 | — |
| `@Value` 注入 | 全仓 **99 处**（如 `dispatch/.../XxlJobConfig.java:20-35`） | 否 | 是 | — |
| Redis 缓存 | `auth/.../config/CacheConfig.java:37-44`（`ConcurrentMapCacheManager`）；sa-token 会话；限流计数 `gateway/.../RateLimitFilter` | 部分 | 否 | **不一致**（进程内缓存，各实例各自回源） |
| Drools 规则热加载 | `oms/.../ReloadDroolsRulesService.java:51-76`、`ChargeRuleService.java:105` | 是（本实例） | 否 | **不一致**（只重建当前实例 `KieContainer`） |
| 租户级配置 | 表结构支持（`uk_tenant_key(tenant_id, config_key)`），**读链路不支持**（写死 0） | 否 | — | — |
| XXL-Job 参数 | `dispatch/.../task/DispatchTask.java:71-83`（param=机构ID）；cron 在 XXL admin 控制台 | 在控制台改即生效 | 否 | 单点（admin 控制台为权威） |

### 1.2 `sys_config` 细节

**表结构**【已验证】（`deploy/xinfei_tms_full_dump_20261213.sql:2253-2272`）

| 列 | 说明 |
|---|---|
| `tenant_id` | 0=平台全局，注释写明"一期只使用 0" |
| `config_key` | 唯一键 `uk_tenant_key(tenant_id, config_key)`；代码校验正则 `[A-Za-z0-9_.-]+`（`SysConfigService.java:193`） |
| `config_value` | `is_sensitive=1` 时为 AES 密文（`enc:` 前缀） |
| `value_type` | string / number / boolean / json |
| `is_sensitive` / `status` | 敏感加密 + 脱敏回显；`status=0` 时业务侧回落 Environment |
| 缺失 | **无 `version`、无 `effective_from/to`、无 `scope`、无 `group`、无 `updated_by` 有效回填**（内部链路审计置 null，`SysConfigService.java:97-99`） |

**种子键 39 行**（`deploy/xinfei_tms_full_dump_20261213.sql:2279`），按域分组：

| 组 | 键 | 消费方 |
|---|---|---|
| 第三方凭据 | `baidu.map.ak`、`baidu.map.ak.web` | `common/geo/BaiduGeoClient` + `BaiduAkBridge` |
| 订单参数 | `order.auto.dispatch.enabled`、`order.estimated.arrival.days`、`order.insurance.rate` | **全仓无代码引用（死键）**【已验证】 |
| GPS 阈值 | `gps.offline.timeout.minutes`、`gps.alert.*`（9 个）、`gps.trace.retention-days` | `netty/.../config/GpsAlertSettings.java:22-40`、`dispatch/.../GpsOnlineFilter` |
| 历史键 | `gps.speed.over.limit` | 已停用（remark 自认"全仓无代码引用"） |
| 站点品牌 | `site.brand.*`（13 个） | `auth/.../SiteSettingService.java:63-79` + 前端 `stores/site.ts` |
| 功能开关 | `feature.ai-enabled`、`feature.tenant-enabled` | `SiteSettingService.java:47` → 前端 `stores/site.ts`、`utils/tenant.ts` |
| 首页面板 | `dashboard.panel.*`（7 个） | `SiteSettingService.java:52-59` → 前端仪表盘 |

> **死键是对"配置即真源"的直接反证**：3 个 `order.*` + 1 个 `gps.speed.over.limit` 在库里"看起来已配置"，改它们不会产生任何效果。任何配置中心方案必须先解决"键是否有人读"的注册表问题。

**接口与权限**【已验证】

| 端点 | 权限码 | 说明 |
|---|---|---|
| `GET /sys-config/page`、`/{id}` | `sys:config:list` / `sys:config:detail` | 列表脱敏 |
| `GET /sys-config/{id}/plaintext` | `sys:config:reveal` | 敏感值明文，独立权限点 |
| `POST/PUT/DELETE /sys-config` | `sys:config:create/update/delete` | 写操作 |
| `GET /internal/config/key/{key}` | Same-Token | 供无 DataSource 的 BFF 读取 |

**写入校验**【已验证】：键名正则、唯一性（`SysConfigService.java:86-88`、`:121-123`）、敏感性切换时重加密（`:131-143`）、编辑留空=不改值。

### 1.3 动态读取链路（`DynamicConfigService`）

```
业务代码 getXxx(key, default)
  → 进程内 ConcurrentHashMap 命中且未过期 → 直接返回          （DynamicConfigService.java:59-68）
  → 未命中：直读同库 sys_config（tenant_id=0 AND status=1）    （:35-37, :156-174）
      敏感值 AES 解密（:140-147）
  → 库无值/库不可用 → 回落 Spring Environment(-D/环境变量)      （:170-173）
  → 写入本地缓存，TTL 默认 30s（:24, :53）
```

**能力边界**【已验证】：
- 不依赖 Redis/MQ（注释明确"oms 等未引 redis 的服务也可用"，`:25`）；
- 每个 key 独立 TTL，无主动失效广播；
- `evict(key)` / `evictAll()` 只能清**当前实例**（`:125-132`）；
- 只有平台全局作用域。

### 1.4 Nacos 与 Spring 配置

| 项 | 事实 | 影响 |
|---|---|---|
| 接入方式 | `spring.config.import: optional:nacos:itxinfei-logistics-<svc>.yml`（11 个服务，如 `oms/.../application.yml:21-22`） | 启动时拉取一次 |
| 刷新开关 | 全仓无 `refresh-enabled`、无 `spring.cloud.nacos.config.refresh` 相关键 | 远程改动不触发本地刷新 |
| `@RefreshScope` | 0 处 | 即使远端推了 refresh 事件，也没有 bean 重建 |
| `@ConfigurationProperties` | 4 处（且均无 refresh 作用域） | 同左 |
| `@Value` | 99 处 | 启动即固化 |

> **结论**：Nacos 在本仓库是"集中式启动配置"，**不是运行时配置中心**。把口径放进 Nacos = 改完要滚动重启 15 个进程。与"后台改完立即生效"直接冲突。

### 1.5 Redis 与缓存

| 用途 | 位置 | 特性 |
|---|---|---|
| sa-token 会话 / Same-Token | `pom.xml:131-136`（`sa-token-redis-jackson`）、`gateway/.../ForwardSameTokenFilter` | 跨实例共享 |
| 限流计数 | `gateway/.../filter/RateLimitFilter` + `application.yml:140-153` | 计数在 Redis（推断：key 维度按 IP/用户）【推断】 |
| 区划/机构缓存 | `auth/.../config/CacheConfig.java:37-44` | **进程内 ConcurrentMap，无 TTL、不跨实例**（注释自认） |
| 缓存运维页 | `auth/.../service/v1/CacheService` | 可手工清键 |

> **不存在** Redis pub/sub、`spring-cloud-bus`、`spring-cloud-stream`（pom 全仓无这些坐标，已检索）→ 目前**没有任何现成的配置变更广播机制**。

### 1.6 Drools 规则热加载（这是全仓最接近"改完立即生效"的机制）

| 环节 | 事实 |
|---|---|
| 规则来源 | DB 表 `oms_charge_rule.content`，`rule_key='tms'`、`tenant_id=0`（`ReloadDroolsRulesService.java:39-44`） |
| 类路径 drl | `oms/src/main/resources/rules/orderAmountCalc.drl` 存在，但 `DroolsAutoConfiguration.java:20` 的 `//@Configuration` 被注释 → **不生效** |
| 触发点 | ① 启动 `CommandLineRunnerImpl:19`；② 保存规则 `ChargeRuleService.java:105`；③ 手动 `GET /rules/reload`（`RulesReloadController.java:29-33`） |
| 失败处理 | 编译失败保留旧容器 + 回滚库写入（`ChargeRuleService.java:116-126`） |
| 权限 | **无任何鉴权注解**，类注释自认"安全风险：当前缺少权限校验注解"（`RulesReloadController.java:12-14`） |
| 多实例 | 只重建本实例 `KieContainer`；其他 oms 实例仍按旧规则计价 → **需逐实例调用 `/rules/reload`** |

> 这是 D7 的现成底座，也是"多实例一致性"问题的标准样本：**所有"进程内重建"型热加载，都必须配一个"谁来通知其他实例"的方案**。

### 1.7 租户级配置

| 项 | 事实 |
|---|---|
| 表结构 | `sys_config` 有 `tenant_id` 且唯一键含租户 → **结构上支持租户覆盖**（`dump:2267`） |
| 读链路 | `DynamicConfigService.java:33` 写死 `PLATFORM_TENANT_ID = 0L`，SQL 只查 0 |
| 写入 | `SysConfigService.java:91`/`:126` 强制 `setTenantId(0)`；`SiteSettingService.java:163` 同 |
| 域表隔离 | oms/work/user/base/netty/dispatch/aggregation 的 `MybatisPlusConfig` 均 `ignoreTable → false`（全表带 `tenant_id`） |
| 开关 | `feature.tenant-enabled = false`（`dump:2279` 内 `2200000000002`）→ **多租户当前默认关闭** |
| 前端 | `admin-ui/src/utils/tenant.ts:14-20` 读 pinia；回落构建期 `VITE_TENANT_ENABLED` |

> **D8 的真实成本**：不是"加个开关"，而是把 `DynamicConfigService` 的租户解析从常量改为 `TenantContextHolder`/请求头，并定义"平台键 vs 租户覆盖键"的合并规则。改动点集中（1 个类），但**影响全部 10 个消费方服务的读语义**。

### 1.8 XXL-Job

| 项 | 事实 |
|---|---|
| 执行器 | `dispatch/.../XxlJobConfig.java:20-38`，端口 8999（默认值在 `@Value` 里） |
| Handler | 4 个：`dispatchTask`、`scheduleExceptionRetryTask`、`eventOutboxRetryTask`、`licenseReminderScanTask` |
| 任务参数 | `dispatchTask` 的 param = 机构 ID（`DispatchTask.java:71-83`） |
| cron 归属 | **在 XXL-Job admin 控制台**（`XxlJobConfig.java:15-16` 指向 `192.168.20.88:8086`），不在本系统后台 |
| `disp_schedule_job` 表 | 有 `cron_expression`/`params` 字段，但**没有任何调度器读它**（`ScheduleJobServiceImpl` 仅 CRUD）→ 遗留表【推断】 |

> 若产品要求"后台能改定时任务"，只能做 **代理 XXL admin OpenAPI**（新增一个 BFF 门面 + 强鉴权），不建议自研第二套调度。

### 1.9 前端"改完立即生效"的两个既有范例（可复用模板）

| 范例 | 机制 | 证据 |
|---|---|---|
| 站点品牌/功能开关 | auth 匿名接口 `getPublicProfile()` 下发白名单键 → pinia `reactive` → 启动即应用；主色通过 settings store 改 `--el-color-primary` | `SiteSettingService.java:105-121`、`admin-ui/src/stores/site.ts:214-243` |
| 客户状态筛选档位 | 后端下发 `GET /mailing/status-filters` → 前端 tab 渲染，禁止前端硬编码 | `web-customer/.../MailingController.java:1009-1031`、`mobile/customer/.../mailing/list.vue:102-119` |

> **但两个范例都不彻底**：状态档位虽是后端下发，**档位定义硬编码在 Java 里**（`MailingController.java:1012-1030`），改档位仍需发版；7 档展示映射则完全在前端且 **3 份副本**（`mobile/{customer,courier,driver}/src/common/constants.ts:6-22`，customer 版注释第 3 行明写"courier / driver 复制本文件"）。

### 1.10 缺口清单（做设计前必须承认的 6 件事）

| # | 缺口 | 影响 |
|---|---|---|
| G1 | 无配置键注册表 → 死键无法发现 | `order.*` 3 个死键已存在 |
| G2 | 无版本/回滚/生效时间窗 | 改错只能手工改回；无法预约生效 |
| G3 | 无变更广播 → "立即"实为"≤30s" | 用户体验与运维预期差 |
| G4 | 只支持平台全局 | D1（客户级）、D8（租户级）落不了地 |
| G5 | 无"配置项分组/元数据" | 后台页面只能裸表格，运营看不懂 |
| G6 | 写操作审计只到 URI 级（`sys_operation_log`），不记旧值/新值 | 无法追溯"谁把阈值从 120 改成 200" |

---

## 2. D1–D8 可配置性矩阵

> 「生效方式」：**即时**＝推送后秒级；**准实时**＝≤30s（现 TTL 能力）；**重启**＝需滚动重启；**发版**＝需改代码。
> 「改造量」：小＝≤2 人日；中＝3–8 人日；大＝>8 人日或跨 3 个以上模块。

| D | 口径 | 配置类型 | 作用域 | 现状落点 | 生效方式 | 改造量 | 风险 | 建议 |
|---|---|---|---|---|---|---|---|---|
| D1 | 支付口径：散客预付 + 协议客户月结 | 枚举 + 规则 | 客户 + 全局默认 | `oms/.../PaymentOrder.java:63-113`（通道/状态/预支付参数）；**`user/.../Member.java:27-68` 无结算方式/账期字段**；`IFreightBillService.java:21-28` 账期由调用方传参 | 发版（需加字段 + 改下单/支付/账单 3 条链路） | 大 | 高：资金流、对账口径、幂等 | **只配置化"全局默认结算方式 + 是否允许月结 + 账期天数"**；客户级结算方式走数据模型扩展（不进配置表），因需审计与状态流转 |
| D2 | 客户状态展示：7 档展示 / 4 档筛选 | 枚举 + 展示映射（json） | 全局（后续可按租户） | 4 档硬编码在 `web-customer/.../MailingController.java:1012-1030`；7 档在 `mobile/customer/.../constants.ts:6-22`（+2 份副本）；后端只出 1–12 | 准实时 → 前端刷新即生效 | 小 | 低：需保证档位覆盖 1–12 无遗漏 | **首选配置化**：档位 DSL（key/label/statusList/order）存 `sys_config` json，后端校验穷尽性并下发，前端禁硬编码 |
| D3 | 审批流去留 | 功能开关 | 全局（可按租户） | 前端 BPMN 页面调 `/api/v1/workflow/**`（`admin-ui/src/api/workflow/index.ts:23`）；**后端无实现**：auth 无 workflow controller、全仓无 flowable 依赖 | 准实时（沿用 `feature.*` 下发） | 小（开关）/ 大（真做引擎） | 中：菜单/路由需同步下线（`sys_menu` 种子在 deploy 侧） | **本期只做开关** `feature.workflow-enabled`；"是否接 Flowable/自研"另立需求，不进配置化范围 |
| D4 | OR-Tools 是否接主链 | 策略开关（engine=rule\|ortools） | 全局 | `optimizer` 模块独立，**仅 monolith pom 引用**，无任何 Feign/HTTP 调用方；配载实际走 `common/loadplan/engine/LoadPlanEngine`（`web-manager/.../LoadPlanPreviewService.java:4-10`） | 发版（需新增 optimizer-api 契约 + 路由 + 降级） | 大 | 高：求解耗时不可控、结果波动影响装载率口径 | **不做"产品可自由切换"**；只保留"引擎选择 + 超时 + 失败降级"三项运维级配置，默认 `rule`，改前需灰度 |
| D5 | 权限收紧范围 | 安全策略 | 全局 + 角色 | 341 处 `@SaCheckPermission`：web-manager 228、auth 22 文件；**driver/courier/customer 三端 0 处**（仅登录态 + `OwnershipAssert`）；角色源 `auth/.../StpInterfaceImpl.java:40,70` | 发版（权限码在 `sys_menu` 种子，SQL 不进仓库） | 中 | 高：配置化=把安全边界交给运营 | **只做受限配置**：白名单化的二元开关（如"是否允许子账号进管理端"），需独立权限点 + 强制审计 + 默认拒绝；开放"角色-权限"映射而非"是否校验" |
| D6 | 设计令牌命名 | 主题令牌（值可配 / 名不配） | 全局（品牌值可按租户） | 值已统一 `#CC0029`：`DESIGN.md:22-26`、`admin-ui/src/tokens.css:13-17`（`--brand`）、`mobile/shared/styles/tokens.scss:26-29`（`$c-primary`）；主色可后台改（`stores/site.ts:214-243`） | 值：准实时；名：发版 | 小（改名=一次性重构）/ 极小（值） | 低；但**名字配置化会让样式门禁失效**（无法静态扫描） | **名字一次性对齐 DESIGN.md 口径（重构，不进配置）；值继续走 `site.brand.themePrimary`** |
| D7 | 协议价与 Drools 优先级 | 规则 | 全局 | 协议价优先**写死在 Java**：`oms/.../OrderServiceImpl.java:393-397`；未命中/异常回落 Drools（fail-open）；规则内容存 `oms_charge_rule`，保存即热重载（本实例） | 准实时（规则）/ 发版（优先级） | 中 | 中：多实例规则版本不一致 → 同单不同价 | **第一步**：把"是否启用协议价优先""未命中是否回落 Drools"做成开关（准实时）；**第二步**：多实例一致性用"规则版本号 + 实例上报"解决，或强制走 `/rules/reload` 广播 |
| D8 | 多租户试点范围 | 开关 + 范围枚举 | 全局 | `feature.tenant-enabled=false`；域表全带 `tenant_id` 且插件全表生效；但配置读链路写死 0（`DynamicConfigService.java:33`） | 准实时（开关）/ 发版（租户级配置读取） | 中 | 中高：开关≠隔离；历史数据已带 tenant_id；租户覆盖语义会改变全部消费方读值 | **分两步**：① 开关沿用现有 `feature.tenant-enabled`（今天可用）；② 租户级口径需改 `DynamicConfigService` 作用域解析，先定"平台键可被租户覆盖"的白名单 |

### 2.1 一句话分档

| 档位 | 口径 | 理由 |
|---|---|---|
| **可直接配置化（低风险）** | D2、D6（值）、D8（开关）、D7（优先级开关） | 已有下发链路；改动集中在展示层/开关读取 |
| **可配置但需先补数据/集成** | D1、D4 | D1 缺客户结算方式字段；D4 缺调用链路 |
| **不建议配置化（只做受限/开关）** | D3、D5 | D3 是引擎工程量；D5 是安全边界 |

---

## 3. 目标设计：口径中心（Config Center）

### 3.1 定位（先说不做什么）

| 做 | 不做 |
|---|---|
| 业务口径的**结构化参数**（开关/枚举/阈值/展示映射） | 业务流程定义（审批流 BPMN 本体） |
| 平台全局 + 租户覆盖两层 | 线路/客户维度的第四层（放业务表，不放配置中心） |
| ≤30s 生效（可选秒级推送） | 强一致承诺（跨实例无事务） |
| 版本 + 回滚 + 审计 | 任意脚本执行（Drools 规则走独立通道） |

### 3.2 配置模型（推荐方案 B：在原表上扩，不新建体系）

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| A：继续用 `sys_config` 裸表 | 只加键 | 0 改造 | 死键、无元数据、无版本 |
| **B（推荐）**：`sys_config` 扩字段 + 新增 `sys_config_version` | 见下表 | 复用现有表/接口/前端/读取 SDK；增量可控 | 需 1 次 DDL + 存量回填 |
| C：新建 `sys_biz_param` 体系 | 与 `sys_config` 并存 | 概念清晰 | 两套配置、两套页面、两套缓存 → 运维分裂 |

**方案 B 字段设计（草案）**

| 字段 | 类型 | 说明 | 必填 |
|---|---|---|---|
| `config_key` | varchar(150) | 沿用唯一键（含 `tenant_id`） | 是 |
| `config_value` | text | 沿用（敏感加密） | 是 |
| `value_type` | varchar(20) | 扩 `enum` / `json_array` | 是 |
| `scope` | varchar(20) | `PLATFORM` / `TENANT`（本期只有两级） | 是 |
| `group_code` | varchar(50) | 分组：`order` / `dispatch` / `pay` / `display` / `gps` / `tenant` | 是 |
| `default_value` | text | 兜底默认值（替代散落在 Java 的硬编码默认） | 是 |
| `schema_json` | text | 校验规则：枚举候选、数值区间、正则、必填 | 否 |
| `consumer` | varchar(200) | **键的消费方登记**（服务名/类名），用于解决 G1 死键 | 是 |
| `editable_roles` | varchar(200) | 可改角色（如 `ADMIN,FINANCE`） | 否 |
| `version` | int | 乐观锁 + 版本号 | 是 |
| `effective_from` / `effective_to` | datetime | 预约生效窗口（本轮可只做 `effective_from`） | 否 |
| `status` | tinyint | 沿用 1/0，另扩 `2=灰度` | 是 |

**新增 `sys_config_version`（回滚与审计）**

| 字段 | 说明 |
|---|---|
| `config_id` / `version` | 指向主表 + 版本号 |
| `old_value` / `new_value` | 变更前后（敏感值存密文） |
| `operator_id` / `operator_name` | 谁改的（**注意**：`RequestContext.getUserName()` 在无 token 上下文时返回 null，见 `common/context/RequestContext.java:40-50`） |
| `change_reason` | 变更原因（必填，D5/D1 类尤其需要） |
| `created_at` | 时间 |

**键命名规范**（沿用现状，不另起炉灶）：`<域>.<对象>.<属性>`，如 `display.order.statusTabs`、`pay.settlement.monthlyEnabled`。

### 3.3 生命周期

```
草稿(0) --校验--> 待发布 --生效时间到/手工--> 启用(1) --灰度--> 启用(2, 部分实例/租户)
                        ↑                      |
                        +---- 回滚(取 version-1) +
```

| 环节 | 规则 |
|---|---|
| 校验 | 按 `schema_json`：类型、枚举候选、数值区间、正则；**D2 档位额外校验"1–12 必须被全部覆盖"** |
| 发布 | 写主表 + 写版本表（同事务） |
| 灰度 | 首期建议**不做**（成本高）；用"按服务灰度"替代——即先重启 1 个实例验证 |
| 回滚 | 从版本表取上一版 `new_value` 回写，产生新版本（不物理删） |
| 删除 | 建议只允许 `status=0` + 版本留档，不做物理删除（现状 `SysConfigService.remove` 是物理删，`:154-159`，与审计目标冲突） |

### 3.4 读取 SDK（统一入口，禁止业务直连表）

```java
// 现状可用：DynamicConfigService.getXxx(key, default)
// 目标：强类型 + 作用域 + 键常量
public final class BizKeys {
    public static final String DISPLAY_ORDER_STATUS_TABS = "display.order.statusTabs";
    public static final String PAY_MONTHLY_ENABLED        = "pay.settlement.monthlyEnabled";
}

@BizParam(key = BizKeys.PAY_MONTHLY_ENABLED, defaultValue = "false")
boolean monthlyEnabled();   // 由 SPI 按 scope 解析：租户值 → 平台值 → default_value
```

**解析顺序（目标）**：`租户覆盖值` → `平台值` → `default_value`（表内） → `Environment` → 代码默认值。
现状只有后三段（`DynamicConfigService.java:137-151`）。

### 3.5 生效机制三选

| 方案 | 机制 | 生效时延 | 多实例一致 | 改动量 | 依赖 |
|---|---|---|---|---|---|
| **① TTL 轮询（现状）** | 进程内缓存 30s | ≤30s | 最终一致 | 0（已有） | 无 |
| ② Redis pub/sub | 发布方 `PUBLISH config:changed`，各实例订阅后 `evictAll()` | 秒级 | 最终一致（消息可能丢） | 小（新增 1 个订阅器 + auth 侧发布） | Redis（**部分服务未引**，如 oms 注释明确不依赖 Redis）|
| ③ MQ fanout | 复用 `common/mq/EventPublisher`（`EXCHANGE_DOMAIN_EVENT`）新增 `config.changed` 事件 | 秒级 | 最终一致 + 可回溯 | 中（新增队列绑定 + 消费端） | RabbitMQ（**common 的 amqp 是非 optional 依赖，实际上所有服务 classpath 都有**，见测试报告 §11.9） |

**推荐**：**① 为默认，②/③ 作为可选增强**。
理由：① 已存在、零依赖、30s 对"业务口径"这类低频变更完全够用；② 有服务没有 Redis，会引入新的形态分裂；③ 最正确但要新增队列与消费端，建议放到 I1 之后作为独立小项。
**关键约束**：无论选哪种，**必须提供"立即生效"按钮语义** → 发布后由 auth 主动调用各实例的 `/internal/config/evict`（Same-Token 保护），把"≤30s"降到"秒级"，且不引入新中间件。这是**改动最小、收益最大**的一条。★建议优先做

### 3.6 后台页面

| 页面 | 现状 | 目标增量 |
|---|---|---|
| 参数配置（`views/system/config/index.vue`） | 裸表格：名称/键/值/类型/敏感/状态 | 加分组的**表单向导**（按 `schema_json` 渲染控件：开关/下拉/数字/JSON 编辑器）；列表加"消费方""最近修改人""版本"列 |
| 站点设置（`views/system/site/index.vue`） | 白名单 13 项表单 | 复用为"品牌口径"页；主色选择器接 `site.brand.themePrimary` |
| **新增：口径总览** | 无 | 按 `group_code` 分组，显示"键/当前值/默认值/作用域/消费方/最后变更"；死键（无 consumer）红标 |
| **新增：变更历史** | 无 | 版本表只读列表 + 一键回滚 + 前后 diff |

**前端"改完立即生效"的落地口径**（对齐 `stores/site.ts:214-243` 的既有做法）：
配置读取走匿名/登录接口 → pinia 响应式 → 组件不再硬编码。D2/D6 必须按此改造，否则"后台可改"只是改了个没人看的字段。

### 3.7 权限、审计、多实例

| 维度 | 设计 |
|---|---|
| 权限 | 沿用 `sys:config:*`；新增 `sys:config:publish`、`sys:config:rollback` 两个独立点；D5 类安全开关额外要求 `sys:security:update` |
| 审计 | 主表写操作 → 版本表（含前后值 + 原因）；**不要只依赖 `sys_operation_log`**（它只记 URI，且 dispatch 版本还把 `operatorName` 写成空串，见 `dispatch/.../interceptor/OperLogInterceptor.java:61`） |
| 敏感项 | 沿用 AES（`ConfigCrypto`）；回滚同样加密；明文查看需 `sys:config:reveal` |
| 多实例 | 最终一致（TTL）+ 主动 evict（秒级）；**不做强一致承诺**；D7 的 Drools 规则必须额外广播（现状只重载本实例，`ReloadDroolsRulesService.java:73`） |
| 失败降级 | 库不可用 → 回落 Environment（沿用 `DynamicConfigService.java:170-173`），保证不阻断业务 |

### 3.8 与现有 CFG-01 的兼容策略

**不推翻、只扩展**：

| 现状 | 目标 | 兼容做法 |
|---|---|---|
| `get(key, default)` | 保留 | 新增强类型 SPI，内部仍调 `get` |
| TTL 30s | 保留默认 | 敏感/低频键可用更长 TTL（新增 per-key TTL，可选） |
| `tenant_id=0` 写死 | 可配置 | 改为 `resolveScope()`，默认仍返回 0（行为不变） |
| 物理删除 | 逻辑停用 + 版本留档 | 保留旧接口行为，新增页面走新逻辑 |
| `sys_config` 裸表 | 扩字段 | 存量 39 行回填 `group_code`/`default_value`/`consumer`（脚本在 deploy 侧，**SQL 不进仓库**，见 `CONTRIBUTING.md:32`） |

---

## 4. 落地路线

### 4.1 批次划分

| 批次 | 内容 | 涉及模块 | 交付判据 |
|---|---|---|---|
| **P0 骨架**（口径中心最小闭环） | ① `sys_config` 扩字段 + 版本表；② 键注册表（`consumer` 必填，扫描死键）；③ 强类型读取 SDK；④ 后台"口径总览 + 变更历史 + 回滚"；⑤ 发布后主动 evict | common / auth / web-manager / admin-ui | 任意一个键改完，全实例秒级生效且有前后值审计 |
| **P1 低风险口径**（先做） | D2 档位 DSL、D6 令牌值、D8 租户开关（沿用）、D7 优先级开关 | web-customer / mobile / admin-ui / oms | 4 项均无需发版即可改；D2 前端无硬编码常量 |
| **P2 需改造口径** | D1 全局结算默认值（客户级走数据模型）、D4 引擎开关（默认 rule）、D3 审批流开关 | user / oms / optimizer / admin-ui | 开关可改；真启用需灰度 |
| **D5 受限项**（单独排期，不与业务口径混） | 只做"角色-权限映射可配"，不做"是否校验"可配 | auth / web-manager | 默认拒绝；改动全量审计；不允许关闭校验 |

### 4.2 与 M0、I1 的关系

| 阶段 | 定位 | 本调研的作用 |
|---|---|---|
| **M0（口径拍板）** | 输出 D1–D8 的**结论 + 默认值 + 谁能改 + 生效范围** | 本文件 §2 给出"哪些能配、配到什么程度"；§5 给出"必须产品先回答什么"。**M0 不需要等配置中心建好**——先定口径文本，配置化只是落地手段 |
| **I1（首批实现）** | 建议只做 **P0 骨架 + P1 四项** | P0/P1 的改造面在 common+auth+web-manager+admin-ui，不触碰 state 机、不影响 service-api 契约、不改网关鉴权 |
| 反模式（要避免） | 把 D3/D4/D5 塞进 I1 | D3 需要引擎决策、D4 需要新增跨服务集成、D5 涉及安全边界，任一都会把 I1 拖成"半个平台工程" |

### 4.3 顺序理由（为什么不是先做 D1）

| 理由 | 说明 |
|---|---|
| 数据模型依赖 | D1 的"客户级预付/月结"在 `Member` 无字段（`user/.../Member.java:27-68`），要动表结构 + 迁移脚本（deploy 侧），周期不可控 |
| 资金链风险 | 涉及下单校验、支付前置、账单归集三处（`OrderController`/`PayController`/`IFreightBillService`），任一处口径错即产生错账 |
| 收益对比 | D2/D6/D8 是"改个展示/开关"，1–2 人日见效；D1 是"改业务规则"，需要财务口径先定 |

---

## 5. 调研问题清单（需产品确认）

### 5.1 通用（口径中心本身）

| # | 问题 | 为什么必须问 | 建议默认 |
|---|---|---|---|
| Q1 | 可配置的**粒度**到什么层级？平台全局 / 租户 / 线路 / 客户 | 现状只支持平台；每加一层，读链路与页面复杂度翻倍 | 本期只做 平台 + 租户；线路/客户回业务表 |
| Q2 | "改完立即生效"的**SLA**是秒级还是 ≤30s？ | 决定是否引入推送（Redis/MQ）与主动 evict | ≤30s + 发布后主动 evict（秒级） |
| Q3 | **谁能改**？是否需要"财务/调度/运营"分权 | 决定 `editable_roles` 与权限点拆分 | 按 `group_code` 分权；敏感组需二次确认 |
| Q4 | 是否要求**回滚到任意历史版本**，还是"上一版"即可 | 决定版本表设计 | 任意版本（表已支持） |
| Q5 | 配置**误改**要不要"生产只读 + 变更单"审批 | 影响是否要做审批流（与 D3 冲突） | 一期不做审批，只做审计 + 回滚 |
| Q6 | 是否需要**预约生效**（如"下月 1 日起改账期"） | 决定 `effective_from` 是否本期做 | 一期只做字段预留 |

### 5.2 按 D 分项

| D | 待确认问题 | 建议默认（若无异议按此定） |
|---|---|---|
| D1 | ① 散客是否**必须**先付后运？② 协议客户月结的**账期**是自然月还是 N 天？③ 未付款能否下单（草稿态）？④ 客户级结算方式由谁改（销售/财务）？ | ① 是；② 自然月；③ 可下单不可发货；④ 财务 |
| D2 | ① 7 档展示的**文案**谁定义、是否允许客户化？② 4 档筛选是否等价于"进行中/已完成/已取消/全部"？③ 拒收归"已完成"还是单独档？ | 文案走配置；4 档沿用 `MailingController:1012-1030`；拒收归已完成（现状注释已定，`:1024`） |
| D3 | ① 审批流是**本期不做**还是"要做但要轻量"？② 若不做，前端 BPMN 页面是隐藏还是保留占位？ | 本期不做，开关隐藏入口 |
| D4 | ① 是否接受"默认规则引擎，OR-Tools 仅灰度"？② 装载率口径以哪套为准（结果可能不同）？ | 接受灰度；口径以规则引擎为基准 |
| D5 | ① 需要收紧的是"菜单/按钮"还是"接口"？② 三端（driver/courier/customer）是否要接口级权限？③ 子账号能否进管理端？ | 先做"子账号禁入管理端"；三端接口级权限另立需求（P2-04/P2-06 同批） |
| D6 | ① 令牌名统一到 `--c-primary` 还是保留 `--brand`？② 是否允许租户改品牌色？ | 统一到 `--c-primary`（DESIGN.md 口径）；允许改值不允许改名 |
| D7 | ① 协议价未命中时**是否允许回落 Drools**（当前 fail-open）？② 优先级是否可能将来反转（Drools 优先）？③ 多实例规则不一致能容忍多久？ | 维持协议价优先 + 回落；做"是否回落"开关；不一致容忍 ≤1 分钟（广播解决） |
| D8 | ① 试点**几个租户**、哪些域先隔离？② 关掉 `feature.tenant-enabled` 时已有 tenant_id≠0 的数据如何处理？③ 租户能否覆盖平台键（覆盖白名单边界）？ | 先 1 个租户试点；关闭开关时数据保留只隐藏入口；覆盖仅限 `display.*`/`site.brand.*` |

### 5.3 需架构侧补充实测的问题（非产品）

| # | 事项 | 说明 |
|---|---|---|
| A1 | 主动 evict 的 fanout 名单如何维护 | 各服务实例 IP 从 Nacos 注册表取（`NamingService.selectInstances`），需确认权限与失败重试 |
| A2 | `DynamicConfigService` 若改为租户作用域，10 个消费方是否都在请求线程内调用 | 定时任务/MQ 线程无请求上下文（`TenantContextHolder` 可兜底，`base/.../MybatisPlusConfig.java:66-79` 已有先例） |
| A3 | D7 规则广播与 `ChargeRuleService.save` 的事务边界 | 现为"先落库再重载"（`:105`），广播失败是否回滚需定 |
| A4 | 配置页面改动是否会触发 `sys_operation_log` 双写（web-manager 与 auth 各一套拦截器） | 会对同一次操作产生两条 ORM 记录【推断】，需实测确认 |

---

## 附：证据索引（本文件引用的关键位置）

| 主题 | 位置 |
|---|---|
| `sys_config` DDL / 唯一键 | `deploy/xinfei_tms_full_dump_20261213.sql:2253-2272` |
| `sys_config` 种子 39 行 | `deploy/xinfei_tms_full_dump_20261213.sql:2279` |
| 动态配置读取（TTL 30s / 租户写死 0） | `itxinfei-logistics-common/src/main/java/com/itxinfei/logistics/common/config/dynamic/DynamicConfigService.java:33,53,59-68,125-132,137-151,156-174` |
| 动态配置属性 | `.../dynamic/DynamicConfigProperties.java:17-24` |
| GPS 阈值消费方（范例） | `itxinfei-logistics-netty/src/main/java/com/itxinfei/logistics/config/GpsAlertSettings.java:14-15,22-40,44-79` |
| 参数配置后台接口 | `itxinfei-logistics-auth/src/main/java/com/itxinfei/logistics/auth/controller/v1/SysConfigController.java:35,44-98` |
| 参数配置内部接口 | `.../controller/internal/SysConfigInternalController.java:30,63` |
| 参数配置服务（校验/加密/删除） | `.../service/SysConfigService.java:84-159,189-196` |
| 站点设置（白名单 + 匿名下发） | `.../service/v1/SiteSettingService.java:41-59,105-121,127-154` |
| 站点设置接口权限 | `.../controller/v1/SiteSettingController.java:23,32-33,41-42,51-52` |
| 前端站点 store（立即生效范例） | `itxinfei-logistics-admin-ui-vue3/src/stores/site.ts:214-243` |
| 多租户前端开关 | `.../src/utils/tenant.ts:14-20` |
| 客户状态档位（后端下发但硬编码） | `itxinfei-logistics-web/itxinfei-logistics-web-customer/src/main/java/com/itxinfei/logistics/controller/MailingController.java:1009-1031` |
| 客户端 7 档映射（3 份副本） | `itxinfei-logistics-mobile/customer/src/common/constants.ts:6-22` |
| 协议价优先（写死） | `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/impl/OrderServiceImpl.java:393-397,451-478` |
| Drools 热重载 | `.../service/impl/ReloadDroolsRulesService.java:39-44,51-76,96-117` |
| 规则保存即重载 + 回滚 | `.../service/ChargeRuleService.java:105,116-126,130-142` |
| 规则重载端点（无鉴权） | `.../controller/RulesReloadController.java:12-14,29-33` |
| 进程内缓存（不跨实例） | `itxinfei-logistics-auth/src/main/java/com/itxinfei/logistics/auth/config/CacheConfig.java:16-44` |
| 租户插件（全表生效） | `itxinfei-logistics-base/src/main/java/com/itxinfei/logistics/config/MybatisPlusConfig.java:33-46,66-79` |
| XXL-Job 参数与 cron 归属 | `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/config/XxlJobConfig.java:15-38`、`.../task/DispatchTask.java:71-83` |
| 领域事件（可复用为推送） | `itxinfei-logistics-common/src/main/java/com/itxinfei/logistics/mq/EventPublisher.java:39,57-97,109-117` |
| 网关限流配置化范例 | `itxinfei-logistics-gateway/src/main/resources/application.yml:140-153` |
| 设计令牌真源 vs 实现命名 | `DESIGN.md:22-26`、`itxinfei-logistics-admin-ui-vue3/src/tokens.css:13-17`、`itxinfei-logistics-mobile/shared/styles/tokens.scss:26-29` |
| 审批流前端（后端缺失） | `itxinfei-logistics-admin-ui-vue3/src/api/workflow/index.ts:23` |
| optimizer 无调用方 | `itxinfei-logistics-monolith/pom.xml`（唯一引用）、`itxinfei-logistics-optimizer/pom.xml`（仅依赖 common） |
| 客户结算字段缺失 | `itxinfei-logistics-user/src/main/java/com/itxinfei/logistics/entity/Member.java:27-68` |
| 账期由调用方传参 | `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/service/IFreightBillService.java:21-28` |
| 审计字段为空（dispatch 版） | `itxinfei-logistics-dispatch/src/main/java/com/itxinfei/logistics/interceptor/OperLogInterceptor.java:61` |
| SQL/种子不进仓库 | `CONTRIBUTING.md:32` |
