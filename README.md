<p align="center"><img src="docs/brand/banner.png" alt="心飞物流 · XINFEI LOGISTICS" width="100%"/></p>

<h1 align="center">心飞物流 TMS</h1>

<p align="center">
  <b>从寄件下单到签收结算，一套能跑通全链路的运输管理系统</b><br/>
  管理端 + 客户端 + 快递员端 + 司机端，四个端共用同一套后端
</p>

<p align="center">
  <b>Cloudflare（主站）</b>　
  <a href="https://itxinfei-logistics.pages.dev/"><b>🌐 官网</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/guide/"><b>📚 开发文档</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/demo/admin/"><b>🖥 后台演示</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/demo/app/customer/"><b>📱 客户端 H5</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/demo/app/courier/"><b>📦 快递员端</b></a> ·
  <a href="https://itxinfei-logistics.pages.dev/demo/app/driver/"><b>🚚 司机端</b></a>
</p>

<p align="center">
  <b>GitHub Pages（镜像）</b>　
  <a href="https://itxinfei.github.io/itxinfei-logistics/"><b>🌐 官网</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/guide/"><b>📚 开发文档</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/admin/"><b>🖥 后台演示</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/app/customer/"><b>📱 客户端 H5</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/app/courier/"><b>📦 快递员端</b></a> ·
  <a href="https://itxinfei.github.io/itxinfei-logistics/demo/app/driver/"><b>🚚 司机端</b></a>
</p>

<p align="center">
  <a href="https://gitee.com/itxinfei/itxinfei-logistics" target="_blank">Gitee</a> ·
  <a href="https://github.com/itxinfei/itxinfei-logistics" target="_blank">GitHub</a>
</p>

<p align="center">
  <a href="https://gitee.com/itxinfei/itxinfei-logistics/stargazers"><img src="https://gitee.com/itxinfei/itxinfei-logistics/badge/star.svg?theme=gvp" alt="star"></a>
  <a href="https://gitee.com/itxinfei/itxinfei-logistics/members"><img src="https://gitee.com/itxinfei/itxinfei-logistics/badge/fork.svg?theme=gvp" alt="fork"></a>
</p>

<p align="center">
  <img src="docs/badges/jdk.svg" alt="JDK 25"/> <img src="docs/badges/spring-cloud.svg" alt="Spring Cloud"/> <img src="docs/badges/gateway.svg" alt="Spring Cloud Gateway"/> <img src="docs/badges/nacos.svg" alt="Nacos"/> <img src="docs/badges/sa-token.svg" alt="Sa-Token"/> <img src="docs/badges/mysql.svg" alt="MySQL 8.4"/> <img src="docs/badges/redis.svg" alt="Redis"/> <img src="docs/badges/druid.svg" alt="Druid"/> <img src="docs/badges/netty.svg" alt="Netty"/> <img src="docs/badges/xxl-job.svg" alt="XXL-Job"/> <img src="docs/badges/drools.svg" alt="Drools"/> <img src="docs/badges/or-tools.svg" alt="OR-Tools"/>
  <br/>
  <img src="docs/badges/vue.svg" alt="Vue 3"/> <img src="docs/badges/uniapp.svg" alt="uni-app"/> <img src="docs/badges/spring-ai.svg" alt="Spring AI"/> <img src="docs/badges/flowable.svg" alt="Flowable"/> <img src="docs/badges/jimu-report.svg" alt="积木报表"/> <img src="docs/badges/kuaidi100.svg" alt="快递100"/> <img src="docs/badges/debezium.svg" alt="Debezium"/> <img src="docs/badges/resilience4j.svg" alt="Resilience4j"/> <img src="docs/badges/mapstruct.svg" alt="MapStruct"/> <img src="docs/badges/zipkin.svg" alt="Zipkin"/> <img src="docs/badges/baidu-map.svg" alt="百度地图"/>
</p>

<p align="center"><b>简体中文</b> · <a href="README.en.md">English</a></p>

---

> **⚠️ 先说清楚：克隆下来跑不起来是正常的**
>
> 本仓库**不含 `sql/` 目录**。建库脚本（129 张表 + 13 个视图）与初始化数据属私有资产，随商业授权 / 私有化交付提供，不在开源范围内。没有它，后端启动时连不上业务库——这是刻意设计，不是漏传文件。
>
> - **想先看效果**：直接开[在线演示站](https://itxinfei-logistics.pages.dev/)，静态假数据，不用装任何东西。
> - **想要能真跑的环境**：作者提供预置好的虚拟机镜像（MySQL 全部表与演示数据、Redis、Nacos、RabbitMQ、XXL-Job 均已配好，导入即用），百度网盘分发；另有二次开发、私有化部署、讲解答疑等服务。联系方式见[「授权与联系」](#授权与联系)。
> - **只想读代码、学架构**：完全不受影响，本仓库的源码、文档、演示站都是完整可读的。

## 60 秒看懂

运输行业四种业态（快递、快运、专线、三方）形态不同，麻烦是一样的：车、司机、线路散在各处，运输过程看不见，调度和计费靠人，成本时效没法考核。

| 你头疼的事 | 这套系统怎么处理 |
| --- | --- |
| 车、司机、线路分散，考核没有口径 | 运输资源进统一基础数据，运输量、时效、成本按同一套口径出报表 |
| 调度靠经验，配载凭手感 | Drools 规则引擎做订单分类与配载，XXL-Job 定时生成运输任务，再分车次、车辆、司机 |
| 在途是黑盒，客户问“货到哪了”答不上来 | 车上报位置，Netty 承接 TCP 轨迹，位置可查、轨迹可回放，偏航/超速/离线自动出告警 |
| 运费算错、算不清 | 计费规则写在 Drools 里，改规则不改代码，算过的费用留痕可查 |
| 客户端只能打电话问 | 客户端 App 自己下单、查单、看物流动态，签收留电子回单和 POD 照片 |
| 数据各自成岛 | 单库分域聚到一起，报表自动生成，不用手工拼 Excel |

---

## 三条主线

```text
业务主线   寄件下单 → 订单创建 → 智能调度(Drools) → 司机接单
           → 作业执行 → 轨迹追踪(Netty) → 派送签收 → 对账结算

订单状态   待取件 → 已取件 → 待装车 → 运输中 → 网点出库
           → 待派送 → 派送中 → 已签收   （中途可转 拒收 / 已取消）

权限主线   租户 → 用户 → 角色 → 菜单/按钮 → 接口鉴权
           Sa-Token 统一签发，网关校验，业务侧不重复写权限判断
```

每条线都有状态机、任务流转和操作流水；异常有记录，不是只有 happy path。

---

## 关键数字

| 指标 | 结果 | 口径 |
| --- | --- | --- |
| 模块 | **15 个** | 根 `pom.xml` `<module>` 实测（2027-01-02）：11 个业务服务 + 1 个 BFF 聚合模块（内含 4 个端）+ 3 个支撑库；可部署进程同为 15 个（11 个业务服务 + 4 个 BFF 端），与模块计数口径不同（见「架构」） |
| 管理端视图文件 | **191 个** | `src/views/**/*.vue` 实测（2027-01-02）：含所有层级 .vue；另有 `src/components/` 共享组件 34 个 |
| 数据表 | **129 张** | 2026-12-23 生产库（`xinfei_tms`）实测：129 张表 + 13 个视图；建库脚本私有，不在开源仓库内 |
| 功能需求 | **117 条** | 《55》§6.29「117 条全量状态表」（2027-01-01 时点）：✅88 / 🟡12 / ❌13 / ⏸4；交付口径见《140》三桶清单（A 可直接演示 81 / B 需说明缺口 19 / C 未做 17） |
| 技术栈 | **23 项** | 与下方「技术栈」表一一对应（后端 / 中间件 / 前端合计） |
| 单体版 | **[itxinfei-logistics-monolith](https://gitee.com/itxinfei/itxinfei-logistics-monolith)** | 2026-12-16 起独立成仓。里面只有装配层（19 个 Java 类 + 配置），业务代码不复制一份，直接依赖本仓的 11 个服务模块与 4 个 BFF 端；同一套接口、同一套库表，差别只是跑成 1 个 8080 进程。**功能与本仓同步**：代码靠 Maven 依赖，前端产物（`web-admin`/`web-app`）与 `docs` 站点随发版同步过去 |

<sub>演示站不在上面的数字里：它只证明界面，不证明后端。</sub>

---

## 为什么选它

| 差异点 | 做到什么 |
| --- | --- |
| **四端都在仓库里** | 管理端 + 客户端 + 快递员端 + 司机端，共用一套 API 契约，不用再买第二套 |
| **业务自己实现，不是壳** | 订单、调度、作业、运单、轨迹、告警都有状态机和实现，不是把第三方页面套个皮 |
| **规则外置** | 调度与计费走 Drools，改规则改配置，不用动 Java 代码重新发版 |
| **轨迹自己扛** | Netty 长连接接设备上报，不依赖第三方轨迹平台，费用和数据都在自己手里 |
| **微服务为主，单体独立成仓** | 本仓库只保留微服务；单机部署用的单体装配层在 [itxinfei-logistics-monolith](https://gitee.com/itxinfei/itxinfei-logistics-monolith)（远端同时镜像到 GitHub 同名仓）。装配层只依赖本仓模块、不复制业务代码，**功能与本仓同步**，差别只在部署形态 |
| **技术栈是当前版本** | JDK 25 + Spring Boot 4.0.10 + Vue 3.5，没有 JDK 8 历史包袱，也不用面对二次升级 |

<details>
<summary>展开：完整能力与选型明细</summary>

### 业务模块

| 模块 | 能力 |
| --- | --- |
| 订单管理 | 寄件下单、货物管理、订单全生命周期状态、运费试算、运单分享链接 |
| 全域扫码录单 | PC 扫码枪全局接收、面单拍照本地 OCR（离线 tesseract.js，不上传照片）、三端统一扫码解析（运单号 / 取件码） |
| 智能调度 | 订单分类、路径规划、运输任务创建、车次/车辆/司机分配 |
| 运输管理 | 运输任务执行、司机作业单、在途状态跟踪 |
| 在途监控 | 车辆实时定位、轨迹回放、偏航与异常告警、应急处置闭环 |
| 配送执行 | 取派件任务、运单管理、电子签收（POD）、异常理赔三段式（登记 / 定责 / 赔付） |
| 末端网点 | 三级网点 level 语义治理、村级自提点档案、按村批量派单、客户端网点查询 |
| 运输资源 | 车队、车辆、车型、线路、车次维护 |
| 人员组织 | 司机、快递员、岗位与组织 |
| 客户门户 | 客户端寄件、查单、物流跟踪、申请理赔 |
| 回单结算 | 报价单、费率卡与协议价、客户授信、计费规则与费用项、客户账单、电子发票、承运商应付与对账、司机结算、决策留痕 |
| 数据报表 | 运输量、时效、成本、绩效统计 |
| 平台支撑 | 组织、菜单、权限、字典、多租户认证、审批中心（工作流引擎） |

### 技术选型与理由

| 选型 | 理由 |
| --- | --- |
| Sa-Token 而非 Shiro | 更轻，多租户原生，中文文档全，Boot 4 生态没有兼容包袱 |
| XXL-Job 而非 Quartz | 分布式调度自带管理台，Quartz 调度面要自己写 |
| Drools 而非 if-else | 规则可视、可热更新，调度和计费改配置不发版 |
| 单库分域而非 8 分库 | dev 与中小规模运维成本低，量上去再按域拆、再上时序库 |
| Resilience4j 而非 Hystrix | Hystrix 停更，R4 是 Spring Cloud 官方容错方向（规划中） |
| ES / Doris / RustFS 暂不接入 | 全仓代码零引用，文件走本地/MySQL；搜索与 OLAP 需求出现时再评估（规划中） |

</details>

---

## 界面

<table>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-dashboard.png" alt="工作台仪表盘"/>
  <br/><sub><b>工作台仪表盘</b> · 订单趋势 / 告警 / 任务状态 / 待处理</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-order.png" alt="订单管理"/>
  <br/><sub><b>订单管理</b> · 状态筛选 / 分页列表 / 单条操作</sub>
</td>
</tr>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-dispatch.png" alt="运输任务"/>
  <br/><sub><b>运输任务</b> · 智能调度生成的任务与执行状态</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/admin-alarm.png" alt="告警中心"/>
  <br/><sub><b>告警中心</b> · 超速 / 偏离 / 离线 / 破损分级</sub>
</td>
</tr>
</table>

<p align="center"><b>移动端 · 心飞物流客户端 / 快递员端 / 司机端</b></p>

<table>
<tr>
<td align="center" width="50%">
  <img src="docs/screenshots/mobile-customer-home.png" alt="客户端首页" style="width:82%;border:1px solid #e5e7eb;border-radius:6px;"/>
  <br/><sub>客户端 · 首页与进行中订单</sub>
</td>
<td align="center" width="50%">
  <img src="docs/screenshots/mobile-driver-home.png" alt="司机端首页" style="width:82%;border:1px solid #e5e7eb;border-radius:6px;"/>
  <br/><sub>司机端 · 运输任务与位置上报</sub>
</td>
</tr>
</table>

> 截图取自 2026-10 内网 `192.168.20.88` 真实运行环境；在线可点的完整界面见文首「后台演示 / 客户端 H5 / 快递员端 / 司机端」入口，以及[在线演示站](https://itxinfei-logistics.pages.dev/)。

---

## 架构

```text
展示层   管理端 Vue3 + 移动三端 uni-app
网关层   Spring Cloud Gateway（Sa-Token 鉴权 + Same-Token 防直连）
服务层   15 个可部署进程（11 个业务服务 + 4 个 BFF 端；Nacos 注册与配置），另有 3 个支撑库不单独部署（此 15 为可部署进程口径，与「关键数字」中 15 个 pom 模块口径不同，详见该表）
数据层   MySQL 8.4 单库分域 + Redis 缓存会话 + RabbitMQ 消息
```

<p align="center"><img src="docs/system-arch.png" alt="系统架构" width="92%"/></p>

<details>
<summary>展开：模块划分</summary>

```text
itxinfei-logistics-gateway/      统一网关          itxinfei-logistics-base/      基础数据（机构/车辆/线路/货物）
itxinfei-logistics-auth/         认证中心          itxinfei-logistics-oms/       订单管理
itxinfei-logistics-dispatch/     智能调度          itxinfei-logistics-work/      作业管理
itxinfei-logistics-user/         用户与会员        itxinfei-logistics-file-server/ 附件服务
itxinfei-logistics-netty/        轨迹接入          itxinfei-logistics-aggregation/ 数据聚合
itxinfei-logistics-optimizer/    智能配载          itxinfei-logistics-web/       BFF（4 个端各一层）
```

公共模块：`itxinfei-logistics-common/`、`itxinfei-logistics-service-api/`、`itxinfei-logistics-service-state/`（被各服务依赖，不单独部署）。

> 单体装配层已于 2026-12-16 移出本仓库，独立为 [itxinfei-logistics-monolith](https://gitee.com/itxinfei/itxinfei-logistics-monolith)。业务代码不复制：它直接依赖本仓 11 个服务模块 + 4 个 BFF 端，组装成一个 8080 进程；**功能与本仓同步**（只允许差部署形态，不允许差功能），前端产物与 `docs` 站点随发版同步。

</details>

---

## 技术栈

| 层 | 选型 |
| --- | --- |
| 后端 | JDK 25（LTS）· Spring Boot **4.0.10** · Spring Cloud 2025.1.5 · Spring Cloud Alibaba 2025.1.0.0 |
| 持久 | MyBatis-Plus 3.5.18.1 · Druid 1.2.28 · MySQL 8.4.13 |
| 认证 | Sa-Token 1.46.0（多租户） |
| 规则 | Drools 8.38.0.Final（调度与计费）· OR-Tools 9.12（配载，缺失时降级规则引擎） |
| 调度 | XXL-Job 3.5.0 |
| 中间件 | Nacos · Redis · RabbitMQ · MySQL |
| 前端 | Vue 3.5.48 · Vite 8.4.6 · Element Plus 2.14.9 · TypeScript 6.0.3 · Pinia 4.1.0 · Vue Router 5.6.0 · ECharts |
| 移动 | uni-app（Vue 3.5.48）· Vite 8.4.6 · TypeScript 6.0.3 · uview-plus 3.8.130（三端 pnpm workspace） |

<sub>版本取自 `pom.xml` 与 `package.json` 实测（2027-01-02），不是文档抄写。</sub>

---

## 启动

**方式一：微服务版**

```bash
docker compose -f deploy/middleware/docker-compose.infra.yml up -d   # MySQL / Redis / RabbitMQ / Nacos
# 依次启动 itxinfei-logistics-auth → itxinfei-logistics-gateway → 业务微服务
cd itxinfei-logistics-admin-ui-vue3 && pnpm i && pnpm dev
```

**方式二：只看界面（不需要后端）**

```bash
cd itxinfei-logistics-admin-ui-vue3
pnpm i
node node_modules/vite/bin/vite.js build --mode demo     # 产出 dist-demo
node node_modules/vite/bin/vite.js preview --mode demo --port 4173
```

开发账号：`admin / 123456`（演示站任意账号密码均可登录）；生产必须更换。

---

## 合规参数（sys_config，后台可改）

隐私口径全部落在 `sys_config`（`tenant_id=0`），管理端「参数配置」页可改，经 `DynamicConfigService` 读取，**约 30 秒全网生效、无需发版**。默认值＝当前行为：管理端会员字段保持明文（客服要照号外呼、调度要看地址），靠最小授权 + 查询留痕兜底；机构隔离解析失败时放行并计数。依据《个人信息保护法》第 51 条、GB/T 35273 §6.2/§6.3、等保 GA/T 2380-2026「安全数据处理」核查域。

| config_key | 类型 | 默认 | 含义 |
| --- | --- | --- | --- |
| `privacy.member.idcard.mask` | boolean | `false` | 管理端 `/member/page\|detail` 证件号是否打码 |
| `privacy.member.phone.mask` | boolean | `false` | 同上，手机号 |
| `privacy.member.name.mask` | boolean | `false` | 同上，姓名 |
| `privacy.audit.query.prefixes` | string | `/member/detail/,/member/page` | 查询留痕 URL 前缀（逗号分隔），命中的 GET 落一条「查询」操作日志；留空＝关闭 |
| `privacy.orgscope.fail-policy` | string | `open` | `open`＝机构范围解析失败放行并计数；`strict`＝直接报错拦住请求 |

初始化脚本在本地 `sql/V20261224_1800_privacy_compliance_config.sql`（幂等，按 `config_key` 先删后插）。注意：本仓库约定 **SQL 一律不入库**（`.gitignore` 全局忽略），该文件仅供本地维护与部署时手工执行，换库重装需自己跑一次。对外侧（快递员端、分享链接）的脱敏不受这些开关影响，始终脱敏。

---

## AI 接入（MCP）

仓库内置只读 MCP server（[`mcp-server/`](mcp-server/)），把订单、运单、运输轨迹、人工排线查询暴露成 MCP 工具，可直接接进 Claude Desktop / Cursor / 妙手等客户端，用自然语言查业务数据。

- 7 个工具全部只读，不写库、不改单；
- 配置只需两项：后端地址 + 你的登录 token；
- 安装与客户端配置见 [mcp-server/README.md](mcp-server/README.md)。

**当前从源码构建使用**（npm 包尚未发布，Registry 上还查不到 `itxinfei-logistics-mcp`；发布后才可改用 `npx itxinfei-logistics-mcp`）：

```bash
cd mcp-server
npm install && npm run build
node dist/index.js                      # 或 npm start

# 环境变量：token 必填，地址可选（默认 http://localhost:8760/api）
export XINFEI_TOKEN=<管理端登录后的 token>
export XINFEI_BASE_URL=http://localhost:8760/api
```

Windows PowerShell 写法：`$env:XINFEI_TOKEN="<token>"`、`$env:XINFEI_BASE_URL="http://localhost:8760/api"`；另有可选 `XINFEI_TIMEOUT`（请求超时秒数，默认 15）。

---

## 文档与资源

| 内容 | 位置 |
| --- | --- |
| MCP server（只读订单/运单/轨迹/排线查询） | [`mcp-server/`](mcp-server/) |
| 部署资产（Compose、CI/CD、脚本、脱敏 .env 示例） | [`deploy/`](deploy/) |
| 行政区划数据与坐标/拼音工具链 | 不随开源仓库发布（随私有化交付提供） |
| 品牌资产（Logo / favicon / Banner） | [`docs/brand/`](docs/brand/) |
| 协议与商务 | [`LICENSE`](LICENSE)（AGPL-3.0 全文）· [`LICENSE-COMMERCIAL.md`](LICENSE-COMMERCIAL.md)（双许可与商业授权说明）· [`COMMERCIAL-AGREEMENT.md`](COMMERCIAL-AGREEMENT.md)（商业授权协议模板）· [`COMMERCIAL-FAQ.md`](COMMERCIAL-FAQ.md) |
| 社区文件 | [`CONTRIBUTING.md`](CONTRIBUTING.md) · [`SECURITY.md`](SECURITY.md) · [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md) |

---

## 在线文档

- [API 参考](https://itxinfei-logistics.pages.dev/guide/guide/api.html) — 全量接口清单与调用示例（在线页面；仓库内源文件在 `docs/guide/guide/api.html`）
- [功能说明书](docs/wiki/项目功能说明书.md) — 模块、页面与数据表现状

> 部署手册、接口文档、需求规格等完整设计文档属私有资产，**不随开源仓库发布**，随商业授权 / 私有化交付提供。

## 配套虚拟机镜像

学习与部署都依赖配套镜像：MySQL（全部表与演示数据）、Redis、RabbitMQ、Nacos（各服务配置已发布）、XXL-Job、Nginx、Gitea + Runner 都已预置并持久化，导入即用，不用另外灌数据。

- 内网地址 `192.168.20.88`（VMware NAT），改网段见私有部署文档（随商业授权提供）；
- 镜像通过百度网盘分发，需要请联系作者。

---

## 边界

诚实说清楚，免得你踩坑：

- **财务结算深度待完善**：报价单 / 费率卡与客户协议 / 客户授信 / 计费规则与费用项 / 客户账单 / 电子发票 / 承运商应付与对账 / 司机结算 / 决策留痕均已落地并直连后端（管理端 13 页）；拼车按件运费分摊与全自动对账闭环仍在完善（详见《功能说明书》§6.6、§十一）。
- **演示站不代表后端**：它是静态假数据，验证不了接口、并发、权限与数据一致性。
- **建库脚本私有**：建库 SQL（129 张表 + 13 个视图）与初始化数据不在开源仓库内，随商业授权或私有化交付提供。开源仓库不含 `sql/` 目录，克隆后需先取得建库脚本并初始化数据库，后端才能启动。
- **生产未验证**：仓库提供部署资产与 CI 流程，但没有经过第三方生产压测；上线前请自行做容量与安全评估。
- **截图环境**：截图采集自内网 `192.168.20.88`，外网不可访问，属真实运行环境。

---

## 授权与联系

**双许可**：默认 [AGPL-3.0](./LICENSE)，可免费使用、修改、分发，包括商业用途；通过网络向用户提供服务时，须按协议第 13 条公开修改后的完整源码。闭源商用（私有化交付不公开源码、二次开发转售、闭源 SaaS、嵌入自有产品对外销售）需购买商业许可：授权口径与计费方式见 [LICENSE-COMMERCIAL.md](./LICENSE-COMMERCIAL.md)，可直接填写的协议文本见 [COMMERCIAL-AGREEMENT.md](./COMMERCIAL-AGREEMENT.md)（模板，签署前请律师审核）。

对外提供的服务：二次开发与功能定制、私有化部署交付、项目讲解与毕设答疑、长期技术答疑。建库脚本与初始化数据随私有化交付一并提供。

以下授权激活与体验机制属于商业版本的功能；按 AGPL-3.0 使用开源版可自行编译部署，不需要授权密钥。

- 商务联系 **QQ 747011882** / 邮箱 **itxinfei@gmail.com** / QQ 群 [661543188](https://qm.qq.com/cgi-bin/qm/qr?k=gNgch-wCkfUu-QbI7DZSudrax2BN7vY0)
- 欢迎赞助：服务器、域名、地图 Key、短信通道每个月都在花钱，用得顺手就赞助一点，不必多。渠道见官网 [「赞助支持」](https://itxinfei-logistics.pages.dev/#support)（也可以直接联系作者 QQ 747011882 / 邮箱 itxinfei@gmail.com）
- 公众号「心飞为你飞」（二维码见 `docs/心飞为你飞.jpg`），回复关键词 `心飞物流` 可获取演示入口与文档资料（不提供体验授权码）
- 授权激活：登录 → 系统管理 → 授权管理 → 粘贴密钥 → 激活（RSA-2048 本地验签，不联网）

<details>
<summary>展开：授权与体验细则</summary>

- 未激活状态按机器指纹提供 7 天试用（到期后需购买正式授权，不可续期），页面会提前提醒（每 3 天最多一次）；
- 正式授权密钥绑定付款主体全称，含授权类型、实例数、有效期，公开验真见 [`AUTH-REGISTRY.md`](AUTH-REGISTRY.md)；
- 体验版水印由前端全局组件实现，只提示状态，不阻断业务接口；
- 机制设计与防滥用边界属私有设计文档，不随开源仓库发布，随商业授权说明提供。

</details>

---

## 里程碑

| 时间 | 进展 |
| --- | --- |
| 2026-09 | 四端骨架 + 微服务拆分 + 全链路业务跑通 |
| 2026-10 | JDK 25 / Spring Boot 4 / Vue 3.5 / Sa-Token 多租户 / XXL-Job 落地 |
| 2026-11 | 单体版装配层（零代码复制）+ 在线演示站上线 |
| 2026-12 | MCP server 只读查询 + 平台费率卡 + 财务结算 13 页落地 + 全域扫码录单（PC 扫码枪 / 本地 OCR）+ 村级三级网点；功能现状逐条实测（117 条）；单体装配层移出本仓库独立成仓 |

## FAQ

**克隆下来为什么跑不起来？** 因为建库脚本不在开源范围（见开头提示）。要真跑起来有两条路：拿预置虚拟机镜像，或走私有化交付拿建库脚本。只读代码、看架构、看演示站都不受影响。

**能商用吗？** 可以。AGPL-3.0 下免费，包括商用，条件是履行开源义务；不想开源就走商业许可，见上一节。

**Gitee 显示什么许可证？** AGPL-3.0，Gitee 与 GitHub 都能正常识别，以仓库 `LICENSE` 为准。

**技术栈为什么这么新？** 新项目没有历史包袱，直接上 LTS，省掉一次被迫升级。

**移动端支持小程序吗？** uni-app 三端架构支持，当前以 H5 为主，小程序发布前需配置真实 appid。

**演示站能提交数据吗？** 不能，也不会。所有写操作只弹提示，不落任何存储。

---

## 参与贡献

Issue 与 PR 都欢迎。方向先在 Issue 里聊清楚再动手，避免白做。提交规范、开发红线、PR 流程见 [`CONTRIBUTING.md`](CONTRIBUTING.md)；安全漏洞走 [`SECURITY.md`](SECURITY.md) 的私密渠道，不要开公开 Issue。

---

<p align="center"><sub>心飞物流 TMS · JDK 25 · Spring Boot 4.0.10 · Spring Cloud · Vue 3 · uni-app</sub></p>