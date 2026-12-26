# 这是什么

心飞物流 TMS 是一套**运输管理系统**（Transportation Management System），覆盖从寄件下单到签收结算的完整链路。

它不是一个后台模板，也不是把第三方页面套个皮：订单、调度、作业、运单、轨迹、告警都有真实的状态机与实现，规则写在 Drools 里，轨迹由 Netty 自己承接。

## 覆盖哪些业态

运输行业四种业态的作业形态不同，共用的是同一套底座：

| 业态 | 特征 | 系统怎么支持 |
| --- | --- | --- |
| 快递 | 小件、高频、网点中转 | 网点出库、派送、签收、POD 回单 |
| 快运 | 中大件、干线+末端 | 车次、装车、运输任务、末端派送 |
| 专线 | 点对点、按票计费 | 线路、车次、计费规则 |
| 三方 | 多客户、多承运商 | 多租户、客户门户、承运商结算 |

## 四个端

| 端 | 目录 | 技术 | 面向谁 |
| --- | --- | --- | --- |
| 管理端 | `itxinfei-logistics-admin-ui-vue3/` | Vue 3.5 + Element Plus + Vite | 调度、客服、财务、管理员 |
| 客户端 H5 | `itxinfei-logistics-mobile/customer/` | uni-app（Vue 3） | 寄件人 / 收件人 |
| 快递员端 | `itxinfei-logistics-mobile/courier/` | uni-app（Vue 3） | 末端派送员 |
| 司机端 | `itxinfei-logistics-mobile/driver/` | uni-app（Vue 3） | 干线 / 支线司机 |

四个端共用同一套后端 API 契约与领域模型，不存在四套独立后端。

## 关键数字

以下数字取自仓库实测，不是估算：

| 指标 | 数值 | 口径 |
| --- | --- | --- |
| Maven 模块 | **15 个** | 根 `pom.xml` `<module>` 实测（2026-12-19） |
| 管理端视图 | **167 个** | `src/views/**/*.vue` 实测（2026-12-21，含所有层级） |
| 数据表 | **129 张业务表** | 运行库 `information_schema` 实测（2026-12-23）：BASE TABLE 129 + 视图 13，备份/旧代号残留已清理；建表脚本私有，不随仓库发布 |
| 功能需求 | **117 条** | 《功能需求详细规格》§6.29（📌 2026-12-24 同步 Q-O27）：✅69 / 🟡27 / ❌15 / 🔲2 / ⏸4（P0 条目单独口径 26 条：✅23 / 🟡3）；原拆分 🟡26/❌16 为旧值已作废 |
| 技术栈 | 后端 / 中间件 / 前端三类 | 逐项版本见下方「技术栈」各表 |

## 技术栈

### 后端

| 组件 | 版本 | 说明 |
| --- | --- | --- |
| JDK | 25 (Temurin) | 根 `pom.xml` `<java.version>25</java.version>` |
| Spring Boot | 4.0.10 | |
| Spring Cloud | 2025.1.5 | |
| Spring Cloud Alibaba | 2025.1.0.0 | |
| 网关 | Spring Cloud Gateway (WebFlux) | 端口 8760，入口 `/api` |
| 鉴权 | Sa-Token 1.46.0 | Redis 持久化会话，token 头名 `token` |
| ORM | MyBatis-Plus 3.5.18.1 | 传递依赖 mybatis-spring 4.1.0 |
| 连接池 | Druid 1.2.28 | Boot 4 专用 starter |
| 规则引擎 | Drools 8.38.0.Final | 调度分类与运费计费 |
| API 文档 | springdoc-openapi 3.2.1 | Swagger UI |

### 前端

| 端 | 核心依赖 |
| --- | --- |
| 管理端 | Vue 3.5.46 / Element Plus 2.14.9 / Pinia 4.1.0 / vue-router 5.6.0 / ECharts 6.1.0 / Vite 8.4.1 / TypeScript 6.0.3（要求 Node ≥ 24.16.0） |
| 移动三端 | uni-app（Vue 3.5）+ Vite 8 + TypeScript 6 + uview-plus 3.8.130 + Pinia 2.1.7，pnpm workspace |

### 中间件

| 中间件 | 版本 | 用途 |
| --- | --- | --- |
| MySQL | 8.4.13 | 业务库（单库多租户 `xinfei_tms`） |
| Redis | 8.10.3 | 会话、缓存、验证码、限流 |
| Nacos | 3.3.1 | 注册中心 + 配置中心（`deploy/middleware/docker-compose.infra.yml` 镜像 tag） |
| RabbitMQ | 4.4.1 | 跨域事件、轨迹异步分发 |
| XXL-Job | — | 分布式定时调度 |
| MinIO | SDK 8.6.0 | 对象存储（附件、POD 照片），S3 协议；RustFS 为兼容备选（规划中，未验证） |

> 版本以根 `pom.xml` 与各端 `package.json` 实测为准；中间件版本以实际部署的镜像 tag 为准。

## 适合谁

- 想**自己掌控**运输全链路数据、不想被第三方轨迹平台和 SaaS 绑定的团队
- 需要**四端齐备**（管理端 + 客户 + 快递员 + 司机）而不是只有后台的业务
- 能接受**微服务 + 单库起步**、后续按域拆库的架构路线
- 需要**规则可配置**（调度、计费）不改代码就能调的场景

## 不适合什么

- 只要一个通用后台管理模板：这套系统的价值在于物流领域模型，不在 CRUD
- 只想开箱即用的 SaaS：这是可私有化部署的源码，需要自己维护服务器与数据库
- 期望零学习成本：15 个模块、四端联动，二次开发需要先读架构文档

## 协议

AGPL-3.0 与商业许可**双许可**：

- 默认 AGPL-3.0，可免费使用、修改、分发，包括商业用途
- 通过网络向用户提供服务时，须按协议第 13 条公开修改后的完整源码
- 闭源商用（私有化交付不公开源码、二次开发转售、闭源 SaaS、嵌入自有产品对外销售）需购买商业许可

详见仓库根目录 `LICENSE`、`LICENSE-COMMERCIAL.md`、`COMMERCIAL-FAQ.md`。
