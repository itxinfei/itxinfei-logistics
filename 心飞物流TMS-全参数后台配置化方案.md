# 心飞物流 TMS · 全参数后台配置化方案

> 版本：v1.0（2026-12-17）
> 性质：只读核查 + 方案设计（未改代码、未提交、未运行写盘构建）
> 基线：工作区快照（HEAD `dbf49b6`；平台会随刷新同步工作区，哈希可能变化，以文件内容为准）
> 前序文档：《心飞物流TMS-业务口径配置化调研.md》（D1–D8 口径可行性）
> 标注：**【已验证】** 读代码/DDL 可直接确认；**【推断】** 需实测或产品确认
> 目标（用户原话）：**"所有业务参数都能在后台管理，运营改参数不用改代码"**

---

## 0. 结论

### 0.1 五条结论

| # | 结论 | 关键依据 |
|---|---|---|
| C1 | **目标可达成，但"所有"要打折**：盘点 **173 项**业务参数，**64.7% 已有配置通道**（112 项，其中 37 项已支持热更新），真正需要"从硬编码搬进配置"的只有 **17 项（9.8%）**，另有 **15 项（8.7%）属凭据不应进配置中心**、**8 项（4.6%）应走规则/模板通道**、**21 项（12.1%）架构上不可配** | 见 §2 |
| C2 | **最大缺口不是"没有配置能力"，而是三件事**：① 无**键注册表**（39 个键里 4 个已死）；② 无**作用域**（读链路把租户写死 0）；③ 无**版本/审计/回滚/审批** | `DynamicConfigService.java:33`、`SysConfigService.java:154-159`（物理删除） |
| C3 | **"改完立即生效"现有两条路**：发布后 auth 主动调各实例 `/internal/config/evict`（**≤3 秒**，无新中间件），或保留 30s TTL 兜底（**≤30 秒**）。**不建议**引入 Redis pub/sub 作为唯一通道——oms 等服务明确不依赖 Redis | `DynamicConfigService.java:25,53` |
| C4 | **敏感项不进配置表**：13 个支付/短信/XXL 凭据 + 2 个地图 AK 应留在 Nacos/环境变量，配置中心只存**引用名**。否则"配置中心"会变成"密钥库"，一次误导出就是事故 | §7.3 |
| C5 | **分期结论**：Phase 0（骨架 + 租户修复 + evict + 审计 + 首批 12 键）**24–39 人日**，可独立交付并且不触碰状态机/Feign 契约/网关鉴权 | §8 |

### 0.2 一句话回答"能否运营改参数不用改代码"

> **能，但要分层**：展示类/阈值类/开关类（约 101 项）→ 后台可改、秒级生效；规则类（Drools/OR-Tools）→ 后台改 JSON、校验后发布、多实例一致；凭据类 → 后台**只读展示 + 打码**，改密走运维；架构类（状态机、端口、数据源）→ 永远不进后台。

---

## 1. 盘点方法与口径

| 项 | 说明 |
|---|---|
| 扫描范围 | 15 个后端模块 `src/main`、4 个 BFF、管理端 `src`、移动端 3 端 `src`、`deploy/xinfei_tms_full_dump_20261213.sql` |
| 纳入 | 业务可调参数：口径、阈值、开关、映射、模板、规则、凭据、部署耦合 |
| 排除 | DTO 校验注解、枚举 code、URL 路径、日志文案、测试代码、`node_modules`、`pnpm-lock` |
| 计数单位 | **逻辑键**（同一键在多服务/多 profile 重复声明只算 1 项，但记录全部声明点） |
| 取证方式 | `grep -rn` 全量导出 + yml 扁平化解析 + DDL `INSERT` 行计数 |

**数据来源规模**

| 来源 | 行/处 | 去重后 |
|---|---|---|
| `@Value` 声明 | 99 处 | 83 个逻辑键 |
| `application*.yml` 业务键 | 92 行 | 85 个逻辑键 |
| 二者交集 | — | 59 |
| **启动期配置键合计** | **191 处声明** | **109 个逻辑键** |
| `sys_config` 种子 | 39 行 | 39 个逻辑键 |
| 硬编码业务常量 | 17 项 | 17 |
| 规则 | 4 条 DRL + 1 行 DB 规则 | 5（1 个规则集） |
| 消息模板 | 6 行 | 6 |

---

## 2. 参数分类与比例（总表）

| 分类 | 数量 | 占比 | 分布 | 运营能否改 | 生效 |
|---|---:|---:|---|---|---|
| **A. 可配置·热更新**（`sys_config`） | 37 | 21.4% | GPS 阈值/保留 11、站点品牌 13、功能开关 2、首页面板 7、死键 4（含在 37 内） | ✅ 能（死键除外） | ≤30s（加 evict ≤3s） |
| **B. 可配置·启动期**（`@Value`/yml） | 75 | 43.4% | 短信通道 11、支付通道 8、GPS 接入 3、KPI/结算 5、调度重试 2、优化器 14、报表 4、授权 5、限流 5、验证码/登录 6、其他 12 | ❌ 现在不能（需重启）→ **迁移目标** | 重启后 |
| **C. 敏感**（凭据/密钥） | 15 | 8.7% | 微信 3、支付宝 2、短信 7、XXL token 1、地图 AK 2 | ⚠️ 只读+打码 | 运维改 |
| **D. 硬编码·应可配置** | 17 | 9.8% | 优化器权重 7、装载率/合并阈值 5、状态映射 4、档位定义 1 | ❌ 完全不能 | 发版 |
| **E. 规则/模板** | 8 | 4.6% | Drools 规则集 1 + 静态 DRL 文件 1、消息模板 6 | ⚠️ 规则可、模板可 | 见 §7 |
| **F. 不可配置**（架构/部署） | 21 | 12.1% | XXL 地址与执行器 7、授权目录与节点 2、端口 2、BFF 前缀 1、CORS/CSP 2、契约开关 1、角色必需项 1、默认租户 1、库/中间件 4 | ❌ 不该 | — |
| **合计** | **173** | 100% | | | |

**结论性比例**

- **可配置比例（真实值）**：A+B = 112 / 173 = **64.7%**；含敏感项 = 127 / 173 = **73.4%**
- **需要新增改造的**：D+E = 25 / 173 = **14.5%**（其中真正"零到一"的是 D 的 17 项）
- **永远不该给运营的**：C+F = 36 / 173 = **20.8%**

### 2.1 四个死键（有配置、无代码消费方）【已验证】

| 键 | 位置 | 证据 |
|---|---|---|
| `order.auto.dispatch.enabled` | `deploy/xinfei_tms_full_dump_20261213.sql:2279` | 全仓（排除 dump/docs）无引用；调度实际由 XXL 控制台启停 |
| `order.estimated.arrival.days` | 同上 | 全仓无引用 |
| `order.insurance.rate` | 同上 | 全仓无引用 |
| `gps.speed.over.limit` | 同上 | remark 自认"已停用"，代码改用 `gps.alert.speed-limit-kmh` |

> 影响：这 4 个键在后台"看起来能改"，改完毫无效果。任何"运营自助"方案上线前必须先清理，否则第一个投诉就是"我改了没用"。

### 2.2 租户固定 0 的读链路【已验证】

```
sys_config 表：有 tenant_id，唯一键 uk_tenant_key(tenant_id, config_key)   ← 结构支持租户
        ↓
DynamicConfigService.PLATFORM_TENANT_ID = 0L                              ← 读链路写死 0
SELECT ... WHERE tenant_id = 0 AND status = 1                             ← SQL 只查 0
        ↓
SysConfigServiceImpl.create: setTenantId(0)                               ← 写入写死 0
SysConfigServiceImpl.update: setTenantId(0)
SiteSettingService.saveSettings: setTenantId(0)                           ← 站点设置也写死 0
```

| 位置 | 行 |
|---|---|
| `itxinfei-logistics-common/.../config/dynamic/DynamicConfigService.java` | `:33`（常量）、`:35-37`（SQL）、`:125-132`（evict 仅本实例） |
| `itxinfei-logistics-auth/.../service/SysConfigService.java` | `:91`、`:126`（写入 0）、`:154-159`（物理删除） |
| `itxinfei-logistics-auth/.../service/v1/SiteSettingService.java` | `:163` |

---

## 3. 参数全量盘点（分类明细）

### 3.1 A 类：已支持热更新的 37 项（`sys_config`）

| 域 | 键 | 类型 | 说明 |
|---|---|---|---|
| 地图 | `baidu.map.ak`、`baidu.map.ak.web` | 敏感凭据 | 消费方 `common/geo/BaiduGeoClient`、`BaiduAkBridge` |
| GPS 告警 | `gps.alert.enabled`、`speed-limit-kmh`、`stay-threshold-minutes`、`stay-check-window`、`stay-position-threshold`、`deviate-threshold-km`、`heartbeat-timeout-minutes`、`global-dedupe-window-minutes`、`webhook-url` | 开关/阈值 | `netty/.../config/GpsAlertSettings.java:22-40` |
| GPS 保留 | `gps.trace.retention-days` | 阈值 | 同上 `:81` |
| GPS 离线 | `gps.offline.timeout.minutes` | 阈值 | `dispatch/.../GpsOnlineFilter` |
| 站点品牌 | `site.brand.name/title/nameEn/slogan/desc/copyright/footer/logoFull/logoMark/favicon/sceneTitle/bigscreenTitle/themePrimary` | 展示 | `auth/.../SiteSettingService.java:63-79` |
| 功能开关 | `feature.ai-enabled`、`feature.tenant-enabled` | 开关 | `SiteSettingService.java:47` |
| 首页面板 | `dashboard.panel.kpi/trend/task-pie/status/line-rank/todo/alarm` | 开关 | `SiteSettingService.java:52-59` |

> 共性风险：这些都是"值可改"，但**没有分组、没有版本、没有影响面提示**；11 个 `site.brand.*` 与 7 个 `dashboard.panel.*` 在后台是一张裸表格。

### 3.2 B 类：75 项启动期参数（需重启）——按域分组

| 域 | 键（示例，全部见附件 CSV） | 数量 | 现状问题 |
|---|---|---:|---|
| 短信通道 | `sms.active-channel`、`sms.channel.{aliyun,tencent,huawei,device}.sign-name/template-*`、`sms.webhook-url` | 11（非密钥部分） | 切通道要重启 dy 服务 |
| 支付通道 | `pay.channel`、`pay.wechat.app-id/mch-id/notify-url`、`pay.alipay.app-id/gateway/return-url/notify-url` | 8 | 切换 mock↔真实要重启 |
| GPS 接入 | `gps.tenant.default-id` | 1（NOCFG 已归类） | — |
| KPI/结算 | `kpi.courier.overtime-minutes`（120）、`kpi.sigma-threshold`（2）、`xinfei.settlement.trip-fee`（0）、`finance.reconcile.diff-threshold`（0.02）、`finance.carrier-payable.fixed-amount`（200） | 5 | 调阈值 = 发版级操作 |
| 调度重试 | `schedule.retry.max-attempts`（3）、`interval-ms`（2000） | 2 | — |
| 优化器 | `default-engine`、`preview/async-time-limit-ms`、`max-order/vehicle-count`、`compare-rule`、`weight-safety-factor`、`volume-fill-factor`、`full-threshold-percent`、`engines.ortools.*`、`engines.timefold.*` | 14 | **运营完全不可见** |
| 报表 | `xinfei.report.enabled/ui-base-url/third-party-type/ticket-ttl-seconds` | 4 | — |
| 授权 | `xinfei.license.trial-days/grace-days/emergency-max-days` | 3 | 商务策略，改要重启 |
| 限流 | `xinfei.security.rate-limit.*`（5） | 5 | 现状 yml 写死 `enabled: false` |
| 验证码/登录 | `xinfei.captcha.ttl/width/height/max-fail`、`xinfei.login.max-fail/lock-seconds` | 6 | — |
| 理赔 | `itxinfei-logistics.exception-claim.deadline-days`（30） | 1 | — |
| 授信分档 | `report.customer-credit.thresholds`（0,10000,50000,200000,1000000） | 1 | 分档线写死在启动参数 |
| 提醒 | `itxinfei-logistics.license-reminder.threshold-days`（30,15,7） | 1 | — |
| 其他 | `xinfei.json.empty-null-contract` | 1 | 契约类（已归 F） |

**B 类的关键判断**：其中至少 **29 项是纯业务阈值/开关**（KPI 5、优化器 9、限流 5、验证码 4、理赔 1、授信 1、提醒 1、调度 2、短信 1），**今天改必须重启对应服务**——这是"运营不用改代码"最直接的落差。

### 3.3 C 类：15 项敏感参数

| 位置 | 键 | 备注 |
|---|---|---|
| `oms/.../pay/WechatPayChannel.java:34-70` | `pay.wechat.app-id/mch-id/api-key/merchant-private-key/merchant-serial-no/platform-public-key/notify-url` | 私钥类 3 项 |
| `oms/.../pay/AlipayPayChannel.java:29-59` | `pay.alipay.app-id/private-key/public-key/gateway/return-url/notify-url` | 私钥类 2 项 |
| `dispatch/.../sms/*Channel.java` | `access-key-id/secret`、`secret-id/key`、`app-key/secret`、`device.token` | 7 项 |
| `base/.../config/XxlJobConfig.java:25`、`dispatch/.../config/XxlJobConfig.java:22` | `xxl.job.accessToken` | 纯文本硬编码在 yml 默认值里（`itxinfei_logistics_job_token_2026`）★风险 |
| `sys_config` | `baidu.map.ak`、`baidu.map.ak.web` | 已 AES |

> ★ **`xxl.job.accessToken` 默认值明文写在 yml**（`base/.../application.yml` 与 `XxlJobConfig.java:25`），属于**凭据入库**问题，配置化时不能把它搬进 `sys_config` 明文表。

### 3.4 D 类：17 项硬编码、应可配置

| # | 位置 | 常量 | 含义 | 应配为 |
|---|---|---|---|---|
| 1 | `optimizer/.../rule/RuleBinMerger.java:21` | `LOW_LOAD_THRESHOLD = 0.30` | 低载合并阈值 | `optimizer.rule.low-load-threshold` |
| 2 | 同上 `:22` | `MAX_PASSES = 3` | 合并迭代轮数 | `optimizer.rule.max-passes` |
| 3 | `common/.../loadplan/engine/BinMerger.java:37` | `MAX_PASSES = 3` | 同 #2（两套实现） | 统一 |
| 4 | `work/.../loadplan/LoadPlanServiceImpl.java:217` | `0.98` | 重量安全系数兜底 | `loadplan.weight-safety-factor` |
| 5 | 同上 `:219` | `0.85` | 容积填充系数兜底 | `loadplan.volume-fill-factor` |
| 6 | `optimizer/.../config/OptimizerProperties.java:83` | `ENABLED_NEW_TRUCK_COST = 100_000` | 启用新车成本 | **yml 未暴露** |
| 7 | 同上 `:84` | `FIXED_COST_MULTIPLIER = 100` | 固定成本倍数 | **yml 未暴露** |
| 8 | 同上 `:85` | `DUMMY_PENALTY = 200_000` | 甩货惩罚 | **yml 未暴露** |
| 9 | 同上 `:86` | `SOFT_ORDER_ASSIGNMENT = true` | 软分配 | **yml 未暴露** |
| 10 | 同上 `:124` | `LATE_PENALTY_PER_MINUTE = 500` | 迟到罚分 | **yml 未暴露** |
| 11 | 同上 `:125` | `SOFT_ARRIVAL = true` | 软时间窗 | **yml 未暴露** |
| 12 | 同上 `:126` | `SOFT_BUFFER_MINUTES = 60` | 时间窗缓冲 | **yml 未暴露** |
| 13 | `mobile/customer/src/common/constants.ts:6-22` | 7 档状态映射 | 客户侧文案 | `display.order.statusLabels` |
| 14 | `mobile/courier/src/common/constants.ts` | 状态映射（50 行） | 快递员侧 | 同上（共享） |
| 15 | `mobile/driver/src/common/constants.ts` | 状态映射（81 行） | 司机侧 | 同上（共享） |
| 16 | `web-customer/.../MailingController.java:1012-1030` | 4 档筛选定义 | 客户侧 tab | `display.customer.statusTabs` |
| 17 | `admin-ui/src/views/**` | 状态文案 21 处散落 | 管理端 | 同上（统一 key） |

> **#6–#12 是最典型的"运营想调调不了"**：OR-Tools 目标函数的 7 个权重全在 Java 默认值里，yml 只暴露了 `weight-safety-factor` / `volume-fill-factor` / `full-threshold-percent` 三个"外围"参数。

### 3.5 E 类：规则与模板（8 项）

| 项 | 位置 | 现状 |
|---|---|---|
| Drools 规则集 | `oms/src/main/resources/rules/orderAmountCalc.drl:10-55`（4 条规则，salience 10/9/8/7） | 文件不生效（`DroolsAutoConfiguration.java:20` 的 `//@Configuration` 被注释），真实规则来自 DB `oms_charge_rule.content`（种子 1 行） |
| 规则热加载 | `ReloadDroolsRulesService.java:51-76`、`ChargeRuleService.java:105` | 保存即重建 `KieContainer`（**仅本实例**）、失败回滚；`/rules/reload` 无鉴权（`RulesReloadController.java:12-14`） |
| 消息模板 | `sys_message_template` 6 行；管理接口 `dispatch/.../MessageTemplateController.java:30` | 已可后台维护，但**无版本、无发布校验、无多实例缓存** |
| 客户端状态档位 | 同 D-13~17 | 部分在前端 |

---

## 4. 键注册表（Key Registry）

### 4.1 字段设计

| 字段 | 类型 | 必填 | 说明 |
|---|---|:--:|---|
| `config_key` | varchar(150) | ✅ | 唯一，规范 `<域>.<对象>.<属性>`，正则 `^[a-z][a-z0-9]*(\.[a-z0-9-]+)+$` |
| `type` | varchar(20) | ✅ | `boolean`/`int`/`decimal`/`string`/`enum`/`json`/`dsl` |
| `scope` | varchar(20) | ✅ | `GLOBAL`/`TENANT`/`ORG`/`CUSTOMER`（可组合，如 `GLOBAL,TENANT`） |
| `default_value` | text | ✅ | **唯一默认值真源**（替代散落在 Java 的 `:默认值`） |
| `validation` | json | ✅ | `{"min":..,"max":..,"enum":[..],"pattern":"..","required":true}`；`json/dsl` 类型存 JSON Schema |
| `owner` | varchar(100) | ✅ | 归属域/团队（`oms-pricing`/`dispatch-sms`），决定审批人 |
| `consumer` | varchar(300) | ✅ | **消费方登记**：`服务名#类名`（可多个），用于"哪些功能在用这个键"与死键检测 |
| `secret` | tinyint | ✅ | 1=敏感：列表/详情打码，值不落明文日志，单独权限点 |
| `status` | tinyint | ✅ | `0=草稿 1=生效 2=停用 3=灰度` |
| `version` | int | ✅ | 乐观锁 + 版本号（每次发布 +1） |
| `effective_at` | datetime | ❌ | 预约生效时间（为空=立即） |
| `description` | varchar(500) | ✅ | 面向运营的白话说明（**运营看不懂 `gps.alert.stay-position-threshold`**） |

> 表结构落地：**在 `sys_config` 上扩列**（`type/scope/validation/owner/consumer/version/effective_at`），另建 `sys_config_version` 存历史。理由：不推翻现有 39 行种子、5 个接口、2 个页面、1 个读取 SDK（详见前序文档 §3.2 方案对比）。

### 4.2 死键治理

| 机制 | 做法 |
|---|---|
| 入库校验 | `consumer` 必填，为空直接拒绝保存 |
| 定期巡检 | 每日 XXL 任务：拿注册表 `consumer` 反查代码/日志上报 → 30 天无消费标记 `status=2` |
| 上线清理 | 4 个死键先标停用，后台显示"已停用/无消费方"灰行 |

---

## 5. 作用域与解析优先级

### 5.1 解析链

```
CUSTOMER → ORG → TENANT → GLOBAL → default_value → Environment → 代码内默认
```

| 作用域 | 上下文来源 | 落库 | 现状 |
|---|---|---|---|
| GLOBAL | 无（平台） | `tenant_id=0, scope='GLOBAL'` | 已支持 |
| TENANT | `TenantContextHolder` ← 网关 `tenantId` 头 / token-session | `tenant_id=<T>` | **表支持、链路写死 0** |
| ORG | `RequestContext.getStationId()`（现状靠 token-session 兜底，`RequestContext.java:66-69`） | 独立 `org_id` 列 | 无 |
| CUSTOMER | 订单/会员上下文 `memberId` | 独立 `customer_id` 列 | 无 |

### 5.2 关键改动：不回落 0

| 现状 | 目标 |
|---|---|
| `PLATFORM_TENANT_ID = 0L` 常量 | `resolveScope()`：请求线程 → `TenantContextHolder`；**异步线程（XXL/MQ/Netty）→ 显式传入或读"平台默认"**，**不允许静默回落 0** |
| 无上下文时静默读 0 | 无上下文且键 `scope` 不含 GLOBAL → **抛 `ConfigScopeMissingException`**（fail-fast），启动期任务由调用方声明平台上下文 |

**风险（必须拍板）**：定时任务/MQ/Netty GPS 消费线程无请求上下文。若一律 fail-fast，会把现有 4 类后台任务打挂。建议：**离线上下文显式传 `PLATFORM`**，并在注册表里给这类键标 `scope=GLOBAL`。

---

## 6. 热更新机制

### 6.1 两档 SLA

| 档 | 机制 | 时延 | 依赖 | 何时用 |
|---|---|---|---|---|
| **快档** | 发布后 auth 遍历实例清单，调 `POST /internal/config/evict`（Same-Token 保护），实例清空本地 Map 后首次读即回源 | **≤3 秒** | Nacos 服务发现（实例清单） | 默认走这条 |
| **兜底档** | 进程内 30s TTL 自然过期（现状） | ≤30 秒 | 无 | evict 失败/漏调时保底 |

### 6.2 广播实现

```
[管理端保存] → web-manager → auth 发布（写主表 + 版本表 + 事务提交）
    ↓
auth ConfigEvictDispatcher
    ├─ NamingService.selectInstances(服务名, healthy=true)   // Nacos 注册表
    ├─ 并发 POST /internal/config/evict  {keys:[...], version:N, traceId}
    ├─ 收集结果：成功 ack / 失败记日志 + 重试 2 次（200ms/500ms）
    └─ 全失败 → 降级：不阻塞发布，返回"已发布，最迟 30s 生效"
```

| 选项 | 结论 |
|---|---|
| Redis pub/sub | **仅作可选增强**。oms/aggregation 等未引 Redis（`DynamicConfigService.java:25` 明说不依赖 Redis），统一引入会扩大依赖面 |
| RabbitMQ fanout | 技术可行（`common/mq/EventPublisher.java:57-97` 已有 exchange），但需新增队列绑定 + 消费端；建议 Phase 2 再评估 |
| **主动 evict** | ★**首选**：零新中间件、时延最低、失败可观测 |

### 6.3 多实例同值保证

| 场景 | 保证 |
|---|---|
| 正常发布 | 全实例 evict → 各自回源同一 DB 行 → 同值（下一读） |
| 部分实例 evict 失败 | **≤30s 后收敛**（TTL）→ 短暂不一致窗口可接受 |
| 灰度发布（`status=3`） | 指定实例名单生效，其余读旧值；注册表记 `gray_instances` |
| Drools 规则 | **特殊**：仅 evict 不够，必须触发 `reload()`（见 §7.1） |

---

## 7. 规则配置（Drools / OR-Tools / 告警）

### 7.1 Drools

| 项 | 现状 | 目标 |
|---|---|---|
| 规则载体 | DB `oms_charge_rule.content`（DRL 文本，1 行） | 保持不变，但加 **`rule_version` + `published_by` + `published_at` + `checksum`** |
| 校验 | 编译失败保留旧容器 + 回滚（`ChargeRuleService.java:116-126`） | 保持；增加"沙箱试算"（用 5 单样例跑新旧规则，输出金额 diff） |
| 发布 | `ChargeRuleService.save` 只重建本实例（`:105`） | 发布后广播 `POST /internal/rules/reload` 到全部 oms 实例；**逐个 ack**，失败重试 |
| 鉴权 | `/rules/reload` **无注解**（`RulesReloadController.java:12-14` 自认风险） | 加 `sys:rule:reload` 权限 + Same-Token 双保护 |
| 一致性 | 同单可能不同价（多实例规则版本不同） | 注册表记 `active_rule_version`，实例上报当前版本，后台显示"版本漂移" |

### 7.2 OR-Tools 权重

| 参数 | 现状 | 目标 |
|---|---|---|
| 7 个目标函数权重（§3.4 #6–#12） | Java 默认值，yml 未暴露 | 存 `json` 类型配置 `optimizer.ortools.objective` / `.time-window`，**校验和约束**：`dummyPenalty > latePenalty × 单量上限`、`0 < weightSafetyFactor ≤ 1` 等 |
| 求解时限/规模 | yml（`optimizer.preview-time-limit-ms` 等） | 迁入注册表，`type=int` + 区间校验 |
| 发布影响 | 会改变装载率与派车方案 | **必须灰度**：先 10% 线路/单量用新权重，对比装载率与成本 |

### 7.3 告警阈值

`gps.alert.*` 10 项已在 `sys_config`（热更新已通）。需补：
- `validation`（速度上限 `0-200`、停留窗口 `1-1440`、去重窗口 `1-1440`）；
- `owner=dispatch-alert`；
- `consumer=netty#GpsAlertSettings`（现在改完没人知道影响哪些告警）。

---

## 8. 版本 / 审计 / 回滚 / 审批

### 8.1 状态机

```
草稿(0) --提交--> 待审 --批准--> 已发布(1) --灰度--> 灰度中(3) --全量--> 已发布(1)
   ↑                 |                |                    |
   +----驳回---------+                +----回滚(生成新版本)--+
```

| 环节 | 规则 |
|---|---|
| 草稿 | 可改可删（逻辑），不影响线上 |
| 审批 | **P0 键强制**（`secret=1` / `scope` 含 TENANT / `owner` 属资金域）；普通展示键可"直接发布"（可配 `require_approval`） |
| 发布 | 写主表 + 写版本表（同事务）→ 事务提交后广播 evict |
| 回滚 | 取目标版本 `new_value` 回写 → 生成新版本（不物理删）→ 广播 → **≤10 秒**（依赖 evict 成功） |
| 版本表 | `old_value/new_value/operator_id/operator_name/reason/traceId/created_at/approved_by` |
| diff | 页面按 json 字段级 diff（数组项按 key 比对，如 D2 档位） |

### 8.2 审计要点

| 项 | 设计 |
|---|---|
| 操作人 | `RequestContext.getUserId()/getUserName()`；**注意**：无 token 上下文时 `getUserName()` 为 null（`RequestContext.java:40-50`），内部链路必须显式传 operator |
| traceId | 沿用网关 `traceId` 头，写入版本表 |
| 原因 | 发布时**必填**（≥10 字），否则运维无法复盘 |
| 不依赖 `sys_operation_log` | 它只记 URI，且 dispatch 版本把 `operatorName` 写成空串（`dispatch/.../OperLogInterceptor.java:61`） |
| 敏感值 | 版本表存密文；diff 只显示"已变更" |

---

## 9. 后台 UI

| 页面 | 内容 |
|---|---|
| **参数总览** | 按 `owner` 分组卡片；每行：键、白话说明、当前值、默认值、作用域、生效状态、**消费方**、最后修改（人/时间）、"影响面"图标（点开显示哪些服务/接口在用） |
| **搜索** | 按 key/中文名/owner/消费方/状态；支持"只看死键""只看待审" |
| **编辑** | 按 `type` 渲染控件（开关/数字带单位/下拉/JSON 编辑器带 Schema 提示）；实时校验 + 示例值 |
| **diff** | 发布前展示"旧 → 新"，json/数组结构化 diff |
| **审批** | 待审队列、批准/驳回（必填意见）、P0 键高亮 |
| **回滚** | 版本时间线，一键回滚到任意版本，二次确认 + 影响面提示 |
| **敏感值** | 默认 `******`；"查看明文"需 `sys:config:reveal` 且**记录一次审计**；**不支持在线编辑密钥**（改密走运维） |
| **生效状态** | 每个键显示"已生效实例 x/y"（来自 evict ack 上报） |

**复用**：现有 `admin-ui/src/views/system/config/index.vue`（裸表格）升级为上述页面；`views/system/site/index.vue` 保留为"品牌"专用表单。

---

## 10. 安全边界

| 边界 | 规则 |
|---|---|
| **不执行任意代码** | 禁止在配置里存 SQL、Groovy、SpEL；`type=dsl` 仅允许白名单 DSL（见 §7.2 的权重结构） |
| **不执行任意 SQL** | 配置值不得参与表名/列名拼接；只做参数替换 |
| **不做密钥明文** | 13 个凭据 + 2 个地图 AK：配置中心只存**引用名**（如 `pay.wechat.api-key` → `vault://wechat/api-key`），实际值仍在 Nacos/环境变量；现表内明文需 1 次专项清理 |
| **P0 键审批** | `secret=1`、资金域、`scope≠GLOBAL` 的键：强制双人（提交 + 审批） |
| **灰度** | `status=3` + `gray_instances`；默认 0% → 1 实例 → 全量 |
| **kill switch** | 每个规则/DSL 类型键必须有 `enabled` 哨兵；异常自动回退上一版（`DynamicConfigService` 已有"库不可用回落 Environment"的先例，`:170-173`） |
| **越权防护** | 后台改配置 ≠ 改权限：配置项不得包含"是否校验权限"这类开关（D5 见前序文档） |
| **导出防护** | 批量导出脱敏；敏感键导出需二次审批 |

---

## 11. 迁移分期

### 11.1 Phase 0：骨架 + 首批 12 键（24–39 人日）

| 任务卡 | 内容 | 交付物 | 人日 |
|---|---|---|---|
| **T0-1** 注册表落库 | `sys_config` 扩 8 列 + `sys_config_version` 建表 + 39 行存量回填（`default_value/consumer/description`）+ deploy 侧迁移脚本 | DDL + 回填脚本 + 注册表实体 | 3–4 |
| **T0-2** 租户作用域修复 | `DynamicConfigService` 去 `PLATFORM_TENANT_ID` 硬编码；`resolveScope()` 支持 GLOBAL/TENANT；无上下文 fail-fast；离线任务显式声明平台上下文 | 改造类 + 单测 + 4 个任务类适配 | 3–5 |
| **T0-3** 强类型读取 SDK | `@BizParam` + `BizKeys` 常量 + 校验（`type/validation`）+ 默认值统一走 `default_value` | SDK + 首批键常量 | 3–5 |
| **T0-4** 发布后 evict 广播 | auth `ConfigEvictDispatcher`（Nacos 实例清单 + 并发 POST + 2 次重试 + ack 汇总）；新增 `/internal/config/evict` | 广播器 + 接口 + 指标 | 3–4 |
| **T0-5** 版本/审计/回滚 | 版本表读写、发布/回滚事务、traceId、原因必填 | 服务 + 接口 | 3–5 |
| **T0-6** 后台 UI | 总览/搜索/编辑/diff/回滚/掩码/影响面/生效状态 | 页面 + API | 5–8 |
| **T0-7** 首批 12 键迁移 | 见 11.2 | 12 键上线 + 验收 | 4–8 |
| | | **合计** | **24–39** |

**Phase 0 不动的东西（重要）**：不改 `service-state`、不改 `service-api` Feign 契约、不改网关鉴权、不改 `DESIGN.md`。全部改动落在 `common` + `auth` + `web-manager` + `admin-ui`。

### 11.2 首批 12 键

| # | 键 | 来源 | 类型 |
|---|---|---|---|
| 1 | `display.customer.statusTabs` | D-16 硬编码 4 档 | json |
| 2 | `display.order.statusLabels` | D-13~15 三端 7 档 | json |
| 3 | `gps.alert.enabled` | A 类已有 | boolean |
| 4 | `gps.alert.speed-limit-kmh` | A 类已有 | int |
| 5 | `gps.alert.stay-threshold-minutes` | A 类已有 | int |
| 6 | `gps.alert.deviate-threshold-km` | A 类已有 | decimal |
| 7 | `gps.alert.heartbeat-timeout-minutes` | A 类已有 | int |
| 8 | `gps.trace.retention-days` | A 类已有 | int |
| 9 | `kpi.courier.overtime-minutes` | B 类 @Value | int |
| 10 | `kpi.sigma-threshold` | B 类 @Value | decimal |
| 11 | `loadplan.weight-safety-factor` | D-4 硬编码 0.98 | decimal |
| 12 | `loadplan.volume-fill-factor` | D-5 硬编码 0.85 | decimal |

> 选择理由：#1/#2 直接命中客户投诉最多的"状态看不懂"；#3–#8 验证"热更新 + 作用域 + 版本"闭环；#9–#12 验证"硬编码 → 配置"路径与装载率回归。

### 11.3 Phase 1/2/3

| 期 | 内容 | 人日 | 依赖 |
|---|---|---|---|
| **Phase 1** 业务阈值全量迁移 | B 类 29 项业务阈值迁入注册表（KPI/限流/验证码/理赔/授信/提醒/调度/短信文案）；`@Value` 删除 | 18–28 | Phase 0 |
| **Phase 2** 规则与模板配置化 | Drools 发布广播 + 沙箱试算；OR-Tools 7 权重 JSON 化 + 约束校验 + 灰度；消息模板版本化 | 22–34 | Phase 1 |
| **Phase 3** 多级作用域 + 审批流 | ORG/CUSTOMER 作用域（需 `org_id/customer_id` 上下文）、审批流（复用或轻量自建）、灰度实例名单、全量迁移收尾 | 30–45 | Phase 2 |
| **合计** | | **94–146** | |

### 11.4 验收标准（CFG-01 ~ CFG-10）

| 编号 | 验收项 | 判据 |
|---|---|---|
| CFG-01 | 键注册表完整 | 173 项中 A/B/D/E 全部有条目；`consumer` 非空率 100% |
| CFG-02 | 死键清零 | 4 个死键停用或在页面明确标注 |
| CFG-03 | 租户不回落 0 | 单测覆盖"有租户/无租户/离线线程"三态；无静默读 0 |
| CFG-04 | 快档生效 | 发布后 3 秒内 100% 实例新值（压测 3 实例 × 50 次发布） |
| CFG-05 | 兜底生效 | 屏蔽 evict 后 30 秒内收敛 |
| CFG-06 | 审计完备 | 每次发布/回滚有 diff + 操作人 + 原因 + traceId，可查 90 天 |
| CFG-07 | 回滚 | 任意版本回滚 ≤10 秒生效，且产生新版本记录 |
| CFG-08 | 敏感保护 | 列表/详情/导出全打码；明文查看触发审计；密钥不可在线编辑 |
| CFG-09 | 规则一致 | Drools 发布后所有 oms 实例 `active_rule_version` 一致（后台可查漂移） |
| CFG-10 | 零重启 | Phase 0 范围内 12 键全部可在线改；改完业务指标可观测变化 |

---

## 12. 风险与待拍板项

### 12.1 风险

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | 租户不回落 0 后，离线线程读不到配置 | 4 类后台任务（调度/重试/提醒/GPS）异常 | 显式平台上下文 + 注册表标 `scope=GLOBAL` + 灰度 |
| R2 | 29 项 `@Value` 迁出后忘记删原注解，双源 | 改了不生效 | 迁移后强制删除 `@Value`，CI 加规则（`grep` 门禁） |
| R3 | OR-Tools 权重放开后装载率波动 | 派车方案/成本变化 | 灰度 + 新旧对比报表 + kill switch |
| R4 | Drools 规则广播失败 | 同单不同价 | 实例版本上报 + 漂移告警 + 强制重载按钮 |
| R5 | 配置中心变密钥库 | 一次导出即泄密 | 密钥只存引用名（§10） |
| R6 | 前端 3 份状态常量未统一 | 配置改了前端不读 | Phase 0 键 #1/#2 必须同时改三端 |
| R7 | evict 依赖 Nacos 实例清单 | Nacos 抖动时降级为 30s | 已设计兜底；需监控 ack 成功率 |
| R8 | 物理删除（现状 `SysConfigService.java:154-159`） | 审计断链 | Phase 0 改逻辑停用 |

### 12.2 待拍板（产品/架构）

| # | 问题 | 备选 | 建议 |
|---|---|---|---|
| P1 | "所有参数"的边界 | ① 含部署参数 ② 仅业务参数 | ② 仅业务参数（173 项口径） |
| P2 | 无租户上下文的离线任务读谁的配置 | ① 平台默认 ② 报错 ③ 逐任务指定 | ③ 逐任务指定，注册表标 GLOBAL |
| P3 | 敏感值是否进配置中心 | ① 进（加密） ② 只存引用 | ② 只存引用，现有明文专项清理 |
| P4 | 哪些键必须审批 | ① 全部 ② 仅 P0（密钥/资金/租户级） ③ 不审批 | ② |
| P5 | 灰度粒度 | ① 按实例 ② 按租户 ③ 按线路 | ① 先实例，Phase 3 再按租户 |
| P6 | Drools 规则作者工作流 | ① 继续写 DRL ② 表单化 | ① 保持 DRL + 沙箱试算 |
| P7 | OR-Tools 权重是否需要"业务可调" | ① 是 ② 仅运维 | ② 仅运维 + 灰度（业务影响太大） |
| P8 | 回滚是否允许跨版本 | ① 任意版本 ② 仅上一版 | ①（版本表已支持） |

---

## 附件

- `全参数盘点.csv`：173 项全量清单（分类、键、类型、位置、建议作用域、Owner）
- `键注册表模板.csv`：注册表 12 字段模板 + 首批 12 键示例
- 前序文档：《心飞物流TMS-业务口径配置化调研.md》（D1–D8 可行性）
