# 心飞物流 TMS · 本地启动差距清单

> 检查范围：`README.md`、`CONTRIBUTING.md`、`pom.xml`、`.nvmrc`、`deploy/**`、15 个后端模块 `application*.yml`、`itxinfei-logistics-admin-ui-vue3`、`itxinfei-logistics-mobile`、`docs/**`、`deploy/xinfei_tms_full_dump_20261213.sql`
> 检查方式：**只读**（读文件、grep、`git ls-files`、解析 SQL）。未启动任何中间件/服务，未修改文件，未提交。
> 结论口径：凡标「实测」的是本次读文件/跑命令验证过的；标「推断」的是基于配置注释与代码的合理推论，未跑通验证。

---

## 1. 结论

**现在这台机器跑不起来**：不是代码缺失，而是**工具链没装 + 三处仓库外依赖没到位**。

| 判断 | 事实 | 依据 |
| --- | --- | --- |
| 工具链不具备 | `java`、`mvn`、`docker`、`mysql`、`redis-server` 均未安装；`node v22.23.4`、`pnpm 10.12.4` 中 Node 低于仓库要求 | 本次实测 `java/mvn/node/pnpm/docker --version`；要求见 `.nvmrc:1`、`package.json:134-137` |
| 代码可构建 | 15 个模块源码齐全（`src/main/java` 下 1,219 个 `.java`），根 `pom.xml` 聚合完整 | `pom.xml:18-37`；本次实测 `find . -path '*/src/main/java/*' -name '*.java' \| wc -l` |
| 数据可自给 | 建库 SQL 已在仓库里，94 张表 + 66 万行区划数据，**不需要向作者索取建库脚本** | `deploy/xinfei_tms_full_dump_20261213.sql`（73,600,002 字节） |
| Nacos 配置不可自给 | 11 份 dataId 的内容不在仓库，仓库只有「校验脚本」没有「发布脚本」 | `deploy/ci/nacos-config-check.py:32-44`、`deploy/ci/deploy-check.sh:84-113` |
| 管理端缺开发态环境文件 | `vite.config.ts` 读 `VITE_APP_PORT` / `VITE_PROXY_TARGET`，但仓库只有 `.env.demo` 与 `.env.production` | `itxinfei-logistics-admin-ui-vue3/vite.config.ts:47,52,57` |
| 单体版口径冲突 | README 推荐「方式一 单体版」，`pom.xml` 注释写「monolith 已停用」 | `README.md:249-259` vs `pom.xml:35` |

### 1.1 必须有（缺一不可）

| 项 | 说明 | 仓库内对应物 |
| --- | --- | --- |
| JDK 25 | `maven-enforcer-plugin` 硬卡 `[25,)`，JDK 21 在 `validate` 阶段直接失败 | `pom.xml:41`、`pom.xml:342-344` |
| Maven 3.9+ | 无 `mvnw`（实测不存在），只能用系统 Maven | `pom.xml:339-341` |
| MySQL 8.4 | 库名 `xinfei_tms`，排序规则 `utf8mb4_0900_ai_ci`；表结构依赖 MySQL 8 | `deploy/middleware/docker-compose.infra.yml:24,29`、`deploy/mac/my.cnf:10` |
| Redis | 各服务连 `db0`，`sa-token` 会话与 Same-Token 共享；默认带口令 `123456` | `itxinfei-logistics-gateway/src/main/resources/application.yml:121-127` |
| Nacos v3.3.1 | 注册中心是网关 `lb://` 路由的前提；**配置内容需自行补齐或从配套镜像迁** | `deploy/middleware/docker-compose.infra.yml:87-94` |
| 网关 8760 | 前端所有请求固定走 `/prod-api` → 网关 `/api/**`；且网关负责剥离伪造头后重新注入 `tenantId/userid` | `deploy/apps/nginx/admin-h5.conf:96-107`、`itxinfei-logistics-gateway/src/main/java/com/itxinfei/logistics/gateway/filter/ForwardSameTokenFilter.java:28-56` |
| Node 24.16.0 + pnpm 10+ | 管理端与移动端 `engines` 与 `.nvmrc` 一致；管理端 `preinstall` 用 `only-allow pnpm` 拦 npm/yarn | `.nvmrc:1`、`itxinfei-logistics-admin-ui-vue3/package.json:25,134-137` |

### 1.2 可跳过（不影响「下单 → 调度 → 签收」主链路）

| 组件 | 端口 | 跳过的代价 | 依据 |
| --- | --- | --- | --- |
| RabbitMQ | 5672 / 15672 | 订单交付事件 `ORDER_DELIVERED` 不触发结算；轨迹消息不消费 | `itxinfei-logistics-oms/.../application.yml:79-91`、`itxinfei-logistics-monolith/.../application.yml:91-98`（注释：连接失败后台重试、不阻断启动） |
| XXL-Job 调度中心 | 8086（yml 口径） | 定时生成运输任务不跑，只能手工触发调度接口 | `itxinfei-logistics-dispatch/.../application.yml:172-184`、`itxinfei-logistics-base/.../application.yml:120-131` |
| `itxinfei-logistics-optimizer` | 8193 | 智能配载/排线不可用；默认引擎本来就是 `RULE`，不是 OR-Tools | `itxinfei-logistics-optimizer/.../application.yml:44-51` |
| `itxinfei-logistics-netty` | 8192(HTTP) + 8194(TCP) | 设备轨迹接入、轨迹回放不可用 | `itxinfei-logistics-netty/.../application.yml:6,12-13` |
| `itxinfei-logistics-aggregation` | 8191 | 部分看板/聚合查询 503 | `itxinfei-logistics-aggregation/.../application.yml:6` |
| `itxinfei-logistics-file-server` | 8195 | 附件上传/回单照片不可用；且默认 `storage-type=minio`，本机无对象存储时必须改 `local` | `itxinfei-logistics-file-server/.../application.yml:94-108`、`.../controller/AttachmentController.java:40,65`（`@Value("${xinfei.file.storage-type:minio}")`） |
| `itxinfei-logistics-monolith` | 8080 + 8192(TCP) | 无代价，**本来已停用** | `pom.xml:35` |
| SpringReport 报表引擎 | 18085 | 管理端报表页 iframe 打不开，需把 `XINFEI_REPORT_ENABLED` 置 false | `itxinfei-logistics-auth/.../application.yml:101-114`、`deploy/apps/springreport/**` |

### 1.3 仓库里缺失（必须外部补，或按本文档自建）

| 缺失项 | 现象 | 证据 |
| --- | --- | --- |
| **Nacos 11 份 dataId 的内容** | 启动不报错（`optional:nacos:` 静默回落本地 yml），但用的是本地默认值，端口/限流/生产参数与 88 不一致 | `deploy/ci/nacos-config-check.py:32-44` 列了 11 个 dataId；`itxinfei-logistics-gateway/.../application.yml:9-13` 用 `optional:` |
| **XXL-Job 编排 + `xxl_job_*` 库表** | 仓库 `deploy/**` 无 xxl-job 服务定义；dump 中无 `xxl_job_` 前缀表（实测 grep 为 0） | `grep -rln "xxl-job-admin" deploy` 只命中 env/compose 的**引用**，无服务定义 |
| **管理端 `.env.development`** | `pnpm dev` 时 `port: +undefined` → `NaN`，`VITE_PROXY_TARGET` 为空 → 代理规则不生效 | `vite.config.ts:47,49-59`；`ls .env*` 只有 `.env.demo`、`.env.production` |
| **MinIO / rustfs 编排** | file-server 默认 `storage-type=minio`，`endpoint` 默认指向 `192.168.20.88:9000` | `grep -rln "minio\|rustfs" deploy` 无编排文件 |
| **Linux/Windows 通用本机编排** | `deploy/middleware/docker-compose.infra.yml` 写死 `/data/mysql`、`/home/pdwl/mysql-conf`、`external` 网络 | 该文件 `volumes:` 段；只有 `deploy/mac/*` 是参数化（数据目录 `$HOME`） |
| **`docs/05-部署文档.md`、`docs/sql/区划数据/`** | README 指过去是死链（`docs/` 现只剩 `需求文档/`、`wiki/` 与静态站产物） | `README.md:290,301`；`ls docs` |
| **授权密钥** | 未激活按机器指纹给 7 天试用，不影响开源跑通 | `itxinfei-logistics-auth/.../application.yml:88-98`、`README.md:322-337` |

---

## 2. 环境清单（版本 / 端口 / 仓库是否有配置 / 口径冲突）

### 2.1 工具链

| 组件 | 仓库要求 | 仓库内落点 | 本机实测 | 冲突与备注 |
| --- | --- | --- | --- | --- |
| JDK | **25** | `pom.xml:41`；enforcer `[25,)` `pom.xml:342-344` | 未安装 | ⚠️ `CONTRIBUTING.md:9` 写 **JDK 21**，与 pom 冲突；按 pom 为准，JDK 21 会在 `validate` 阶段被 enforcer 打死 |
| Maven | 3.9+ | `pom.xml:339-341`；**无 `mvnw`**（实测） | 未安装 | `deploy/ci/Dockerfile:19` 用 `maven:3.9-eclipse-temurin-25` 镜像，可佐证口径 |
| Node | 24.16.0 | `.nvmrc:1`；`admin-ui/package.json:135`、`mobile/customer/package.json` engines `>=24.16.0` | v22.23.4 | ⚠️ `CONTRIBUTING.md:11` 写 **20+**，与本仓库前端 `engines` 冲突；pnpm 默认只告警不阻断 |
| pnpm | 10+ | `CONTRIBUTING.md:11`；`admin-ui/package.json:25` `preinstall: npx only-allow pnpm` | 10.12.4 ✅ | 用 npm/yarn 安装会被 `only-allow` 拦下 |
| Docker | 24+ | `CONTRIBUTING.md:12`；`deploy/**` 全部 compose | 未安装 | 不装 Docker 就只能手工装 4 个中间件 |

### 2.2 中间件

| 组件 | 版本 | 端口 | 仓库是否有配置/脚本 | 冲突与备注 |
| --- | --- | --- | --- | --- |
| MySQL | `mysql:8.4.13` | 3306 | ✅ `deploy/middleware/docker-compose.infra.yml:24,29`；✅ 本机参数 `deploy/mac/my.cnf`；✅ 建库 dump | 数据目录写死 `/data/mysql`（88 专用）；本机改用 `deploy/mac/docker-compose.infra.mac.yml:31` 的 `${XINFEI_DATA_DIR}` |
| Redis | `redis:8.10.3` | 6379 | ✅ `deploy/middleware/docker-compose.infra.yml:55,60`；口令走 `.env` | `volatile-lru` + `--requirepass`；口令不一致 → 登录态与 Same-Token 直接失效 |
| Nacos | `nacos/nacos-server:v3.3.1` | 8848（+9848/9849 gRPC） | ✅ 服务端编排：`deploy/middleware/docker-compose.infra.yml:87-94`；❌ **客户端配置内容**；✅ 校验脚本 `deploy/ci/nacos-config-check.py` | namespace `1cb93ce4-dc0e-4730-b759-d35fd7ed93c3`、group `xinfei-tms` 在 yml 里共硬编码 **30 处**（如 `itxinfei-logistics-oms/.../application.yml:27-28`），只能对齐不能改 |
| RabbitMQ | `rabbitmq:4.4.1-management` | 5672 / 15672 | ✅ `deploy/middleware/docker-compose.infra.yml:131-139` | ⚠️ **用户名三处不一致**：yml 默认 `xf`（`oms/.../application.yml:85`）、`deploy/mac/.env.infra` 是 `admin`、服务器口径 `xinfei`（`deploy/middleware/.env.example:68` 注释） |
| XXL-Job | 3.5.0 | 8086（yml） | ❌ 无服务端编排、无库表 | ⚠️ **端口口径冲突**：`dispatch/.../application.yml:176` 默认 `http://192.168.20.88:8086`（context path `/`），而 `deploy/middleware/.env.example:64` 写 `8090/xxl-job-admin` |
| MinIO / rustfs | 未声明版本 | 9000 | ❌ 无编排 | file-server 默认走它，本机需 `--xinfei.file.storage-type=local` |

### 2.3 应用端口总表（全部来自各模块 `application.yml`）

| 模块 | 端口 | 出处 |
| --- | --- | --- |
| `itxinfei-logistics-gateway` | 8760 | `gateway/.../application.yml:2` |
| `itxinfei-logistics-auth` | 9000 | `auth/.../application.yml:2` |
| `itxinfei-logistics-base` | 8185（+ XXL 执行器 9998） | `base/.../application.yml:6,129` |
| `itxinfei-logistics-oms` | 8186 | `oms/.../application.yml:6` |
| `itxinfei-logistics-work` | 8187 | `work/.../application.yml:6` |
| `itxinfei-logistics-user` | 8189 | `user/.../application.yml:6` |
| `itxinfei-logistics-dispatch` | 8190（+ XXL 执行器 8999） | `dispatch/.../application.yml:6,183` |
| `itxinfei-logistics-aggregation` | 8191 | `aggregation/.../application.yml:6` |
| `itxinfei-logistics-netty` | 8192 HTTP + **8194 TCP** | `netty/.../application.yml:6,12-13` |
| `itxinfei-logistics-optimizer` | 8193 | `optimizer/.../application.yml:2` |
| `itxinfei-logistics-file-server` | 8195 | `file-server/.../application.yml:6` |
| `itxinfei-logistics-web-manager` | 8161 | `web-manager/.../application.yml:2` |
| `itxinfei-logistics-web-driver` | 8162 | `web-driver/.../application.yml:6` |
| `itxinfei-logistics-web-courier` | 8163 | `web-courier/.../application.yml:6` |
| `itxinfei-logistics-web-customer` | 8164 | `web-customer/.../application.yml:6` |
| `itxinfei-logistics-monolith`（已停用） | 8080 + TCP 8192 | `monolith/.../application.yml:2,131-132` |
| 管理端/三端 H5 容器 | 8081 / 8082 / 8083 / 8084 | `deploy/apps/docker-compose.app.yml:534,554,572,590` |

---

## 3. 数据初始化

### 3.1 dump 能不能直接导入

**能，但必须先手工建库**（本次实测结论）：

| 检查点 | 结果 |
| --- | --- |
| 文件 | `deploy/xinfei_tms_full_dump_20261213.sql`，73,600,002 字节，`mysqldump 10.13 / Server 8.4.13` |
| 是否含 `CREATE DATABASE` | ❌ 无（大小写不敏感 grep 为 0） |
| 是否含 `USE` | ❌ 无 → 导入时必须显式指定库名 |
| 视图 / 触发器 / 存储过程 / `DEFINER` | ❌ 全为 0 → 不需要 `SUPER` 权限，普通账号可导 |
| 表数量 | **94 张**（README 口径 86 张，`README.md:97`，dump 更新后未同步） |
| 有数据的表 | 70 张 |
| 仅建表、无数据 | 24 张：`base_carrier`、`base_carrier_driver`、`base_carrier_truck`、`base_license_reminder`、`ems_handover_record`、`ems_intake_record`、`ems_sort_result`、`ems_sort_rule`、`oms_order_exception`、`oms_order_fee`、`oms_price_agreement`、`pd_schedule_exception_order`、`sys_app`、`sys_menu_legacy_20261013`、`sys_notice`、`sys_notice_read`、`sys_resource`、`sys_role_resource`、`sys_tenant_menu`、`sys_tenant_plan`、`sys_tenant_plan_menu`、`work_driver_settlement_detail`、`work_task_cost`、`work_transport_split_merge_log` |
| 冗余表 | `_bak_sys_org_vlg03`、`sys_menu_legacy_20261013`、`payment_order_legacy` 属备份/历史表，不影响启动 |

### 3.2 包含哪些种子数据（实测）

| 数据 | 内容 |
| --- | --- |
| 租户 | `sys_tenant`：`(1,'xinfei','心飞物流总公司')` → 登录 `tenantCode=xinfei` |
| 账号 | `sys_user` 28 行，含 `admin(1000)`、`xinfei(1001)`、`demo(9000)`；口令为 BCrypt（README 声明 `admin/123456`，本次只读检查**未验证**哈希） |
| 角色 | `sys_role` 8 行：`ADMIN / OPS_DISPATCHER / ROLE_DRIVER / ROLE_COURIER / WAREHOUSE / CUSTOMER_SERVICE / FINANCE / FLEET_MANAGER` |
| 角色绑定 | `sys_user_role` 25 行，只绑了 role 1(ADMIN)、3(ROLE_DRIVER)、4(ROLE_COURIER) |
| 菜单权限 | `sys_menu` 255 行、`sys_role_menu` 477 行 |
| 行政区划 | `dict_area` **665,552 行**：省 31 / 市 343 / 县 3,255 / 镇 41,351 / 村 620,572（0~4 级全覆盖，**不需要额外区划数据**） |
| 业务演示数据 | `oms_order` 70 行、`work_task_transport` 42 行、`base_truck` 21 行、`event_outbox` 有数据 |
| 迁移台账 | `schema_migrations` 21 条（最新到 `V20261209_1400`） |

### 3.3 还缺什么

| 缺 | 影响 | 处理 |
| --- | --- | --- |
| `xxl_job_*` 表 | 起 XXL-Job 调度中心无库可用 | 按需自建，或跳过（见 1.2） |
| Nacos 配置 11 份 | 用本地默认值跑，功能可用但与 88 行为不同 | 从配套镜像 `/data/nacos` 迁移，或按 `deploy/ci/nacos-config-check.py` 逐个补 |
| `sys_tenant_menu` / `sys_tenant_plan*` 空 | 租户套餐与租户级菜单为空（多租户菜单若读此表会空） | 先按单租户跑，或补种子 |
| `CUSTOMER` 角色缺失 | 客户端 BFF 要求 `CUSTOMER,ADMIN`（`web-customer/.../application.yml:132`），但 `sys_role` 无 `CUSTOMER` 编码、`sys_user_role` 也未绑 | 本地联调**统一用 `admin/123456`**（ADMIN 通吃四端：四个 BFF 的 `required-roles` 都含 ADMIN） |
| 演示数据（截图/大屏） | 大屏与报表页数据稀疏 | 不影响主链路 |

---

## 4. 配置与启动顺序

### 4.1 每个角色要改什么

| 角色 | 必须改的项 | 出处 / 说明 |
| --- | --- | --- |
| 网关 8760 | `NACOS_SERVER_ADDR`、`REDIS_HOST`、`REDIS_PASSWORD`；**不需要 MySQL**（`deploy/docker-compose.min.yml:100` 显式排除了 DataSource 自动装配） | `gateway/.../application.yml:19,26,124-127` |
| auth 9000 | `NACOS_ADDR`（⚠️ **变量名与其它模块不同**）、`MYSQL_HOST`、`REDIS_HOST`；关闭报表：`XINFEI_REPORT_ENABLED=false` | `auth/.../application.yml:24,31,38-41,46-49,103,110` |
| 其余业务服务 | `NACOS_SERVER_ADDR`、`MYSQL_HOST`、`REDIS_HOST`（`MYSQL_DATABASE` 默认 `xinfei_tms`） | 例：`oms/.../application.yml:26,33,52-54,96-99` |
| 有 MQ 的服务（oms / netty / dispatch / monolith） | `RABBITMQ_HOST`、`RABBITMQ_USERNAME`、`RABBITMQ_PASSWORD`（默认 `xf`，需与 broker 实际账号一致） | `oms/.../application.yml:82-87`、`netty/.../application.yml:26-31` |
| 4 个 BFF | `NACOS_SERVER_ADDR`、`REDIS_HOST`；**`sa-token.token-name` 必须为 `token`**，否则 `token:var:same-token` 键名不一致 → 恒 401 | `web-manager/.../application.yml:24,31,64-67,112-119` |
| 管理端 | 新建 `.env.development`：`VITE_API_BASE=/prod-api`、`VITE_APP_PORT`、`VITE_PROXY_TARGET=http://127.0.0.1:8760`、`VITE_PROXY_MANAGER_TARGET=http://127.0.0.1:8760` | `vite.config.ts:47-59`（两份代理规则，一份给 `/prod-api/api/manager`，一份给其余 `/prod-api`） |
| 移动三端 H5 | 开发态代理**硬编码**直连本端 BFF（8162/8163/8164，不可用环境变量覆盖），故 BFF 必须以 `standalone` profile 启动 | `mobile/customer/vite.config.js:37`、`mobile/courier/vite.config.js:37`、`mobile/driver/vite.config.js:37`；`web-*/.../config/StandaloneModeConfig.java:44`（`@Profile("standalone")`） |
| 移动端非 H5 端 | `GATEWAY` 写死 `http://192.168.20.88:8760/api`（条件编译），本机调试小程序/App 需改这一个常量或走真机同网段 | `mobile/customer/src/common/config.ts:5-10` |

### 4.2 Same-Token 与请求头（本地必守）

| 事实 | 出处 |
| --- | --- |
| token 头名统一 `token`（**不是** `Authorization`） | `gateway/.../application.yml:131`、`CONTRIBUTING.md:27` |
| 网关先**删除**客户端自带的 `tenantId`/`userid`，再按 token-session 重新注入 | `gateway/.../filter/ForwardSameTokenFilter.java:28-56` |
| 下游缺失 `tenantId` 会回落租户 `0` → 字典/档案查询恒空 | `common/.../interceptors/RequestHeaderInterceptor.java:17-19`、`common/.../context/AsyncRequestHeaders.java:19-20` |
| 网关只做登录态校验，角色校验下沉到 BFF（`xinfei.auth.required-roles`） | `gateway/.../config/SaTokenConfigure.java:54-60`、`web-manager/.../application.yml:124-126` |

### 4.3 建议启动顺序

与仓库部署脚本的固定顺序一致（`deploy/deploy-be.sh:44-45`，网关永远最后切）：

1. **中间件**：MySQL → Redis → Nacos →（RabbitMQ）
2. **auth 9000**（签发 token，其它服务都依赖它的共享会话）
3. **base 8185**、**user 8189**（基础数据与人员，被 oms/work/dispatch 依赖）
4. **oms 8186** → **work 8187** → **dispatch 8190**
5. 按需：**netty 8192/8194**、**aggregation 8191**、**file-server 8195**、**optimizer 8193**
6. **4 个 BFF**：web-manager 8161、web-driver 8162、web-courier 8163、web-customer 8164
7. **gateway 8760**（最后起，避免前端提前打到半就绪的链路）
8. **前端**：管理端 5173 →（移动三端按需）

---

## 5. 最小可跑路径

### 5.1 只看核心链路（下单 → 调度 → 签收）需要 7 个后端进程

| 必需 | 理由 |
| --- | --- |
| MySQL + Redis + Nacos | 数据、会话、服务发现 |
| `auth` 9000 | 登录拿 token；无 token 时网关除白名单外全部 401 |
| `base` 8185 | 机构/车辆/线路/货物字典，订单与调度都要查 |
| `oms` 8186 | 下单、运单、计费 |
| `work` 8187 | 取派任务、签收（POD） |
| `dispatch` 8190 | 调度生成运输任务 |
| `web-manager` 8161 | 管理端 BFF（网关路由 `/api/manager/**`） |
| `gateway` 8760 | 前端唯一出口；同时负责 `tenantId/userid` 注入 |

> 若改用移动端页面走链路，把 `web-manager` 换成对应的 `web-customer/courier/driver` 即可，业务侧服务不变。

### 5.2 明确可以跳过

`optimizer`、`netty`、`aggregation`、`file-server`、`monolith`、SpringReport、XXL-Job、RabbitMQ（结算与轨迹推送会静默不触发）。跳过 `file-server` 时，管理端「附件/回单照片」相关按钮会 404 或报错，属预期。

### 5.3 只验证界面（完全不启后端）

管理端自带演示模式（`VITE_DEMO=true` 时由 `src/demo` 适配器返回假数据）：`README.md:271-278`、`admin-ui/.env.demo:1-5`。

---

## 6. 风险与坑

| # | 坑 | 详细 | 依据 |
| --- | --- | --- | --- |
| 1 | **租户回落 0** | 不经网关直连 BFF/业务服务时没有 `tenantId` 头，多租户插件回落租户 0 → 列表全空、关联名为 null。本地调试**必须**走 8760 | `common/.../RequestHeaderInterceptor.java:17-19`、`web-manager/.../application.yml:47-53`（注释记录了 Feign 线程池丢租户头的实案） |
| 2 | **网关鉴权注入** | token 头名必须是 `token`；网关会剥掉客户端伪造的 `tenantId`，所以「自己加 tenantId 头」无效 | `ForwardSameTokenFilter.java:28-36`、`SaTokenConfigure.java:44-53` |
| 3 | **路由前缀** | 网关 `StripPrefix=2`，BFF 控制器本身**不带** `/api/manager` 前缀（如 `@RequestMapping("dispatch")`）。直连 BFF 8161 一定 404，除非加 `--spring.profiles.active=standalone` | `gateway/.../application.yml:61-66`、`web-manager/.../controller/DispatchBoardController.java:68`、`StandaloneModeConfig.java:44` |
| 4 | **路由清单已漂移** | `deploy/apps/route-inventory.md` 标题写「路由清单（8 条）」，网关 yml 实际 **10 条**（多出 `/api/dispatch-service/**`、`/api/share/**`） | `route-inventory.md:7`、`route-inventory.md:9-19` vs `gateway/.../application.yml:104-120` |
| 5 | **JDK 版本** | pom 要求 25，CONTRIBUTING 写 21；用 21 编译会在 enforcer 阶段报错，不是"能编过但警告" | `pom.xml:342-344`、`CONTRIBUTING.md:9` |
| 6 | **Node 版本** | `.nvmrc` 24.16.0，本机 22.23.4；低于 `engines` 时 pnpm 只告警，但 uni-app 3.x / Vite 8 在 Node 22 上未经验证 | `.nvmrc:1`、`admin-ui/package.json:135` |
| 7 | **pnpm 强制** | 管理端 `preinstall` 用 `only-allow pnpm`，npm/yarn 装不上；这是设计如此，别当成 bug | `admin-ui/package.json:25` |
| 8 | **端口冲突** | ① netty 服务 HTTP 8192 与 monolith 的内嵌 TCP 8192 同机撞车；② 移动三端 `uni` dev 默认都抢 5173，三端同开必冲突；③ XXL 执行器 9999 已被注释说明占用（dispatch 改 8999） | `monolith/.../application.yml:131-132`、`dispatch/.../application.yml:180-183` |
| 9 | **Nacos 配置缺失** | 缺 dataId 不报错（`optional:`），但端口/限流/白名单参数与 88 不同；**重发配置时不能保留 `spring.config:` 键**，否则 `ConverterNotFoundException` 启动失败 | `gateway/.../application.yml:9-13`、`docs/需求文档/69-全系统端到端测试执行报告.md:363-365` |
| 10 | **Nacos 变量名不统一** | only `auth` 用 `NACOS_ADDR`，其余 14 个用 `NACOS_SERVER_ADDR`。只设后者会让 auth 继续连 `192.168.20.88` | `auth/.../application.yml:24,31` vs `oms/.../application.yml:26,33` |
| 11 | **RabbitMQ 账号三种口径** | yml 默认 `xf`、`deploy/mac/.env.infra` 是 `admin`、服务器是 `xinfei`。用仓库自带 Mac 编排起 broker 而不设 `RABBITMQ_USERNAME` → 认证失败 | 见 2.2 表 |
| 12 | **XXL-Job 端口自相矛盾** | yml 是 `8086` + context path `/`，`.env.example` 写 `8090/xxl-job-admin`。按注释，带 `/xxl-job-admin` 前缀会 404 | `dispatch/.../application.yml:175-176`、`deploy/middleware/.env.example:64` |
| 13 | **默认口令遍地** | yml 里 `123456` 是默认值（MySQL/Redis/Nacos/RabbitMQ 全一样）；改口令要同步 Nacos 配置，否则服务连不上 | `auth/.../application.yml:41`、`gateway/.../application.yml:127` |
| 14 | **凭据已被 git 跟踪** | `deploy/mac/.env.infra`、`deploy/mac/.env.apps` 都在 `git ls-files` 里（含 Nacos 签名 `NACOS_AUTH_TOKEN`），与文件头注释「不会进仓库」相反 | 实测 `git ls-files \| grep .env` |
| 15 | **报表 iframe 死链** | `ui-base-url` 默认 `http://192.168.20.88:18085/report/`，本机没引擎时报表页空白 | `auth/.../application.yml:110` |
| 16 | **附件存储默认 minio** | 本机无 MinIO/rustfs，上传会失败；改 `--xinfei.file.storage-type=local` 并保证 `upload-root`（默认 `/data/attachments`）可写 | `file-server/.../application.yml:94-108`、`AttachmentController.java:40,65` |
| 17 | **单体版口径冲突** | README 推荐单体版最快，但 pom 注释写"已停用（2026-12-13 定：拓扑只留微服务）"。团队口径以微服务为准，单体版只作历史参考 | `README.md:249-259` vs `pom.xml:35` |
| 18 | **演示模式会骗人** | `--mode demo` 下所有写操作只弹提示、不落库（`VITE_DEMO=true`），看着能跑其实没后端 | `admin-ui/.env.demo:1-2`、`README.md:361` |
| 19 | **README 死链** | `docs/05-部署文档.md`、`docs/sql/区划数据/` 在仓库里不存在；区划数据实际在 dump 的 `dict_area` 表里 | `README.md:290,301`、`ls docs` |
| 20 | **验证码不能跳过** | 登录必须带 `key`+`code`（都 `@NotBlank`），服务端必调 `captchaService.verify`；用 curl 直接 `admin/123456` 一定失败，冒烟要么走浏览器，要么读 Redis 里的 `xinfei:captcha:<key>` | `auth/.../dto/LoginParamDTO.java:21-25`、`auth/.../service/AuthLoginService.java:78`、`CaptchaService.java:40,75-90` |

---

## 7. 命令块（可照抄）

> 所有命令均在仓库根 `/workspace/itxinfei-logistics-0yoe3ypz` 下执行；`.env` 请自建，不要提交。

### 7.0 版本自检（不达标就先装）

```bash
java -version    # 需要 25
mvn -v           # 需要 3.9+
node -v          # 需要 v24.16.0
pnpm -v          # 需要 10+
docker version   # 起中间件才需要
```

### 7.1 起中间件（用仓库里唯一可参数化的编排）

`deploy/middleware/docker-compose.infra.yml` 写死了 88 的 `/data` 与 `/home/pdwl` 路径，本机请用 Mac 副本（数据目录走 `$HOME`，其它与 88 同版本）：

```bash
export XINFEI_DATA_DIR="$HOME/xinfei-data"
mkdir -p "$XINFEI_DATA_DIR"/{mysql,redis,nacos,nacos-logs,rabbitmq}

docker compose --env-file deploy/mac/.env.infra \
  -f deploy/mac/docker-compose.infra.mac.yml up -d

docker ps --format '{{.Names}}\t{{.Status}}'   # 等 mysql8 / redis / nacos / rabbitmq 全部 healthy
```

> 只跑核心链路时，可以只起 `mysql8 redis nacos` 三个：
> `docker compose --env-file deploy/mac/.env.infra -f deploy/mac/docker-compose.infra.mac.yml up -d mysql8 redis nacos`

### 7.2 建库 + 导入 dump（dump 内无建库语句，必须先建）

```bash
docker exec -i mysql8 mysql -uroot -p123456 -e \
  "CREATE DATABASE IF NOT EXISTS xinfei_tms DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"

docker exec -i mysql8 mysql -uroot -p123456 xinfei_tms \
  < deploy/xinfei_tms_full_dump_20261213.sql

# 校验：应为 94 张表，dict_area 665552 行
docker exec -i mysql8 mysql -uroot -p123456 -N -e \
  "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='xinfei_tms';
   SELECT COUNT(*) FROM xinfei_tms.dict_area;
   SELECT id,code FROM xinfei_tms.sys_tenant;"
```

### 7.3 构建（最小链路 6 个后端 + 网关）

```bash
mvn -B -DskipTests -am package -pl itxinfei-logistics-auth,itxinfei-logistics-base,itxinfei-logistics-oms,itxinfei-logistics-work,itxinfei-logistics-dispatch,itxinfei-logistics-web/itxinfei-logistics-web-manager,itxinfei-logistics-gateway
```

全量构建（15 模块）：

```bash
mvn -B -DskipTests clean package
```

### 7.4 启动后端（每个 jar 一个终端；jar 名 = `artifactId-1.0.0.jar`）

```bash
export MYSQL_HOST=127.0.0.1 MYSQL_PORT=3306 MYSQL_USERNAME=root MYSQL_PASSWORD=123456 \
       MYSQL_DATABASE=xinfei_tms \
       REDIS_HOST=127.0.0.1 REDIS_PORT=6379 REDIS_PASSWORD=123456 REDIS_DATABASE=0 \
       NACOS_SERVER_ADDR=127.0.0.1:8848 NACOS_ADDR=127.0.0.1:8848 \
       NACOS_USERNAME=nacos NACOS_PASSWORD=123456 \
       RABBITMQ_HOST=127.0.0.1 RABBITMQ_PORT=5672 \
       RABBITMQ_USERNAME=admin RABBITMQ_PASSWORD=123456 \
       XINFEI_REPORT_ENABLED=false SPRING_PROFILES_ACTIVE=dev

java -jar itxinfei-logistics-auth/target/itxinfei-logistics-auth-1.0.0.jar
java -jar itxinfei-logistics-base/target/itxinfei-logistics-base-1.0.0.jar
java -jar itxinfei-logistics-oms/target/itxinfei-logistics-oms-1.0.0.jar
java -jar itxinfei-logistics-work/target/itxinfei-logistics-work-1.0.0.jar
java -jar itxinfei-logistics-dispatch/target/itxinfei-logistics-dispatch-1.0.0.jar
java -jar itxinfei-logistics-web/itxinfei-logistics-web-manager/target/itxinfei-logistics-web-manager-1.0.0.jar
java -jar itxinfei-logistics-gateway/target/itxinfei-logistics-gateway-1.0.0.jar   # 最后起
```

移动端联调时，BFF 必须带 `standalone`（否则 `/api/web-*` 前缀不会被剥离，全 404）：

```bash
java -jar itxinfei-logistics-web/itxinfei-logistics-web-customer/target/itxinfei-logistics-web-customer-1.0.0.jar \
  --spring.profiles.active=standalone
```

### 7.5 冒烟自检

```bash
# 1) 网关健康（白名单放行）
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8760/actuator/health          # 期望 200

# 2) 验证码出图（匿名白名单；能出图说明 网关→auth→Redis 通）
KEY="smoke-$RANDOM"
curl -s -o /tmp/captcha.png "http://127.0.0.1:8760/api/auth/anno/captcha?key=$KEY"      # 期望 200 + png

# 3) 登录拿 token —— 注意：验证码是强制的（LoginParamDTO 的 key/code 均为 @NotBlank，
#    AuthLoginService 里 captchaService.verify 必调），本地冒烟可直读 Redis 里的答案：
CODE=$(docker exec -i redis redis-cli --no-auth-warning -a 123456 get "xinfei:captcha:$KEY")
TOKEN=$(curl -s -X POST 'http://127.0.0.1:8760/api/auth/anno/login' \
  -H 'Content-Type: application/json' \
  -d "{\"tenantCode\":\"xinfei\",\"account\":\"admin\",\"password\":\"123456\",\"key\":\"$KEY\",\"code\":\"$CODE\"}" \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
echo "token=$TOKEN"   # 字段名是 data.token（LoginDTO.token），不是 accessToken

# 4) 带 token 访问管理端 BFF（验证 StripPrefix + Same-Token + tenantId 注入）
curl -s -H "token: $TOKEN" \
  'http://127.0.0.1:8760/api/manager/order/page?pageNum=1&pageSize=1' | head -c 300
```

> 验证码键：`xinfei:captcha:<key>`（有效期 120 秒），见 `itxinfei-logistics-auth/src/main/java/com/itxinfei/logistics/auth/service/CaptchaService.java:40,75-90`、`AnonController.java:87-91`、`auth/.../application.yml:76-82`。


### 7.6 前端

管理端（**仓库缺 `.env.development`，先补**）：

```bash
cd itxinfei-logistics-admin-ui-vue3
pnpm install

cat > .env.development <<'EOF'
VITE_API_BASE=/prod-api
VITE_APP_PORT=5173
VITE_PROXY_TARGET=http://127.0.0.1:8760
VITE_PROXY_MANAGER_TARGET=http://127.0.0.1:8760
VITE_TENANT_ENABLED=false
EOF

pnpm dev      # http://127.0.0.1:5173
```

移动三端（pnpm workspace）：

```bash
cd itxinfei-logistics-mobile
pnpm install

# 客户端 H5：/prod-api/web-customer 已硬编码代理到 8164（BFF 需 standalone 启动）
pnpm dev:customer
# 快递员端 → 8163、司机端 → 8162，命令同上：
# pnpm dev:courier / pnpm dev:driver
```

> 三端 `uni` dev 默认端口相同，需要同时开时给各自加端口，例如 `pnpm dev:customer -- --port 5180`（该透传方式未在本次只读检查中实测）。

### 7.7 只验证界面（不启后端）

```bash
cd itxinfei-logistics-admin-ui-vue3
pnpm install
node node_modules/vite/bin/vite.js build --mode demo
node node_modules/vite/bin/vite.js preview --mode demo --port 4173
```

---

## 8. 一句话行动清单

1. 装 JDK 25 + Maven 3.9 + Docker；把 Node 升到 24.16.0（pnpm 10 已满足）。
2. 用 `deploy/mac/docker-compose.infra.mac.yml` 起 MySQL/Redis/Nacos（RabbitMQ 可选）。
3. 建 `xinfei_tms` 库并导入 `deploy/xinfei_tms_full_dump_20261213.sql`（dump 无建库语句，必须先建）。
4. Nacos 配置可先不补（`optional:` 回落本地 yml），但要知道此时跑的是本地默认值。
5. 按 auth → base/user → oms → work → dispatch → BFF → gateway 顺序起 7 个进程。
6. 管理端新建 `.env.development` 指向 `8760`；移动端 BFF 以 `standalone` 启动。
7. 用 `admin/123456` + 租户 `xinfei` 登录；核心链路只依赖 MySQL+Redis+Nacos，XXL-Job、optimizer、netty、aggregation、file-server、monolith 全部可跳过。
