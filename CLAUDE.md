# 心飞物流TMS — Claude Code 项目入口（精简版）

> 本文件每次会话自动加载，只放"必须最先知道"的路由与硬事实；细节一律下沉到 `docs/需求文档/` 子文档，勿内联重复内容。

## 0. 开工前必读（先读后写）
0. 🔴 **先读 `.ai/ENTRY.md`**——按任务查该读哪几份；`docs/` 下 91 份 md **不要遍历**；史料（`_archive/`、`docs/new/`、`docs/architecture/` 等，共 110 份）已于 2026-12-23 清理，备份在仓库外 `D:\MyCode\_docs-backup-20261223\`。
1. `06-开发规范与需求规格说明书.md`（SRS）第 1 章——宪法级红线，最高优先级。
2. `12-ClaudeCode开发纪律与红线.md`——摘要 + 七条硬事实 + §8 横切基线红线 **9 条**（§8.1~8.4、8.6~8.10 有效；§8.5 已撤回，必读）。
3. `00-索引.md`——需求文档总入口，按需检索其余文档。
4. 写管理端页前：`14-管理端UI规范与页面模板.md` + `58-管理端菜单与路由开发规范.md` + `59-管理端技术栈保留与整合策略.md`。（旧《16-Vue3升级专项》已随 2026-12-23 文档清理删除，迁移早已完成）
5. 写移动端页前：`13-UI设计规范与页面模板.md`（uni-app）。
6. 改后端前：`08-后端接口文档.md`（字段契约唯一真源，字段实名查附录 A.1）+ `07-数据字典与枚举口径.md`（枚举禁硬编码；状态码查 §〇之二，订单=紧凑 1~12，旧码已清理）。
7. 写/改管理端菜单、路由、布局前：`58-管理端菜单与路由开发规范.md`。
8. 删/改管理端依赖、组件、views 前：`59-管理端技术栈保留与整合策略.md`（预置栈全保留，防误删）。
9. 写技术选型 / 新增依赖前：`60-技术栈评估与演进路线.md`（Seata 不引入；Flowable/Debezium/Doris/JimuReport/快递100/Spring AI 全预留）。
10. 修 bug / 补功能前：测试策略查 `docs/测试/65-全量测试计划_v2.md`，与《12》§8 红线对照——P0~P2 横切缺陷（D-01~07/X-01~04/F-01~11）先对号入座，勿重新发现。（原 66 基础横切 / 67 全链路E2E 两份执行快照已随 2026-12-23 文档清理删除，现行测试口径只看 65）

> 与权威文档冲突的"优化"默认无效，须先修订文档并经人工确认。

> **入口文件分工（2026-12-23 订正）**：本文件＝**项目事实唯一真源**（技术栈/端口/中间件/站点/硬事实/文档索引），已纳版本控制；根 `GEMINI.md`＝**通用编码规范快照**（真源在 `~/.aiglobal/.rulesync/rules/`），项目事实不以其为准；根 `AGENTS.md`＝规则注入产物，由 `init-project.ps1`（注入 UI 硬约束/文档入口节）与 `sync-rules.ps1`（刷新项目层）共同维护，**勿手改**，且刻意不入库（可由脚本重新生成）。

> 发布演示站（后台 admin + 三端 H5，两站同步）前必读根目录 `PUBLISHING.md`：两站均为 Git 集成、推 GitHub 才触发部署、推 Gitee 不触发；构建产物必须提交进 `docs/`。一键脚本 `pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1`。


## 1. 语言
中文（简体）交互；代码注释中文优先。

## 2. 技术栈定调（2026-10 决议，全栈升级为准）
- **后端**：JDK 25 LTS + Spring Boot 4.0.10 + Spring Cloud 2025.1.5 + Alibaba 2025.1.0.0（jakarta.*）；根 pom 已落地，`mvn compile` 全模块通过（2026-10-22 实测 BUILD SUCCESS / release 25）。
- **管理端 `itxinfei-logistics-admin-ui-vue3`**：Vue ^3.5 + Vite ^8 + TS ^6 + Pinia ^4 + Vue Router ^5 + Element Plus ^2.14 + ECharts ^6。版本以 package.json 为准。预置技术栈（vxe-table/WangEditor/bpmn-js/@form-create/exceljs 及 demo 页）全保留，禁删。
- **移动端**：uni-app（Vue3/Vite）+ uview-plus；pnpm monorepo 三独立子工程 `driver/courier/customer`，构建 `pnpm -F itxinfei-logistics-mobile-<端> build:h5`。
- **服务间容错**：Resilience4j 2.2.0（替代 Hystrix/Sentinel）；MapStruct 1.6.3（替代 BeanUtils）、ArchUnit 1.4.2（为 JDK25 class 69 选配）、JDK25 虚拟线程。
- ⚠️ 旧"JDK 锁死 1.8 / 不升级依赖 / 管理端 Vue3 不做"已废止，AI 不得据此拒绝升级任务。

## 3. 文档索引（权威源，改动前先读对应文档）
| 文档（`docs/需求文档/`） | 用途 |
|---|---|
| `06-开发规范与需求规格说明书.md`（SRS v3） | 总纲：红线/技术栈/架构/资产/交付/验收 |
| `55-功能需求详细规格.md` | 功能需求详细规格唯一真源（103 条/26 前缀，2026-12-09 实测） |
| `12-ClaudeCode开发纪律与红线.md` | 红线摘要 + 七条硬事实 + §8 基线红线 10 条 |
| `14-管理端UI规范` / `13-UI设计规范` | 管理端 / 移动端样式模板（旧《16-Vue3 迁移专项》已随 2026-12-23 文档清理删除，Vue3 迁移早已完成，无需回看） |
| `08-后端接口文档.md` | 接口全量 + 附录 A.1 字段实名字典（契约唯一真源） |
| `07-数据字典与枚举口径.md` | 状态枚举（禁硬编码）+ §〇之二 状态码反幻觉闸 |
| ~~`29`~~/ ~~`53`~~（**两份均已于 2026-12-23 清理，仓库内无归档件**） | 升级排期已作废；**重构授权与范围看 `03` 的 D-61，技术演进看 `60`**（原《53-全量重构总体规划》的 R1-R8 序号不再作为可读真源） |
| `54-审查台账` | BA/EC/Q 审查编号唯一定义源 |
| `57-账号密码与凭据总表.md` | 全环境账号/口令/密钥唯一真源（查密码先查此） |
| `58-管理端菜单与路由开发规范` | 菜单/路由/布局硬规则 |
| `59-管理端技术栈保留与整合策略` | 预置技术栈全保留 + 整合新栈三步 |
| `60-技术栈评估与演进路线` | 演进与预留项真源（Seata 不引入等） |
| `03-全局定案与待确认项清单.md` | D-01~D-63 定案源；D-63 = 文档五大真源锚点体系 |
| `../测试/65-全量测试计划_v2.md` | 测试策略唯一真源；§L0 = 《12》§8 红线↔检测点对应表 |
| `69/71/73/74-安全文档簇`（+ 原《72》已清理） | 安全职能唯一入口：69=安全母文档（防什么，攻击矩阵 §11 + 闸门 D1~D6）、71=P0 实施卡 T-SEC-01~11、73=安全测试与渗透计划（怎么验，ST-01~32 用例）、74=P1 实施卡 T-SEC-12~14（上线后 30 天；T-SEC-14 属 P2 勿提前）；**原《72》依赖扫描 SCA 任务卡已于 2026-12-23 清理**，现行扫描口径见 73；上线前安全工作/渗透验收按此簇执行 |
| `118-中国市场合规基线清单` / `119-P0合规整改派单卡` | 合规真源：四域 29 条基线 + P0 七张整改卡（面单脱敏/展示脱敏/实名补漏/验视留痕/数据分级/轨迹留存/日志 180 天） |
| `120-124` | 由仓库根迁入并编号（2026-12-22）：120=C 系列编号总来源（业务优化方案）｜121=C19 客服工单实现侧｜122=C20 部分签收实现侧 v2｜123=结算调整记录（PRORATE 二期）｜124=网点 level 语义治理 |
| `00-索引.md` | 需求文档总入口 |

## 4. 七条硬事实（违反即失败）
1. **所有请求走网关** `http://<host>:8760/api`+端前缀；直连 `itxinfei-logistics-web-*` 8161~8164 被 `TokenAuthInterceptor`（`itxinfei-logistics-common/.../interceptor/`，各 `itxinfei-logistics-web/*/ConfigurationSupport` 注册）401 拒绝。
2. **JWT 头字段是 `token`**（非 `Authorization`），有效期 7200s，**无 refreshToken** → 401 清 token 重登。
3. **轨迹查询只认 `businessId`+`type`**（无 `orderId`）；前端不得伪造参数。
4. **接口鉴权只到登录态，不再有资源级关卡**：网关 `itxinfei-logistics-gateway`（Sa-Token）校验登录 + `ForwardSameTokenFilter` 防直连。旧 `pd-authority` 的 `AccessFilter`/`pd_auth.pd_auth_resource` 关卡已随模块删除（2026-10-10）；`xinfei_tms.sys_resource` 表仍在（原 `sql/auth/01_sys.sql`，该脚本已随 2026-12-23 收口归档，表结构见 `sql/` 全量包）但全仓无代码消费（仅出现在 `itxinfei-logistics-auth/config/MybatisPlusConfigure.java:40` 的多租户忽略清单），**勿再按"新接口须注册资源表"下指令**。权限实际模型＝`sys_user_role → sys_role` + `sys_role_menu → sys_menu`（`StpInterfaceImpl`），新增受 `@SaCheckPermission` 保护的接口须绑到角色授权菜单才可见。
5. **菜单动态下发（D-42）已实现**：后端 `itxinfei-logistics-auth/controller/v1/MenuController.java` `GET /menus/routes`（按角色授权菜单过滤，超管全量），前端 `itxinfei-logistics-admin-ui-vue3/src/api/system/menu/index.ts:13` 已消费。菜单为空先查角色是否绑了 `sys_role_menu`，勿当缓存问题排查。
6. **严禁新建/重写状态机**：`StateTransitionValidator` 已在用；真实缺口是跨端同步桥。
7. **环境**：Docker 网 `172.21.0.x`；宿主 `192.168.20.88`；Nacos `8848`（ns `1cb93ce4…`，group `xinfei-tms`，鉴权已开，无 token 403）。14 个后端服务（2026-10-15 新增 `itxinfei-logistics-file-server`）。CI 凭据真源 `/data/ci/apps.env` 已切命名空间级账号 `xinfei`（口令见《57》；角色 `ns-xinfei-tms`，2026-10-15 由 `ns-pinda-tms` 改现名）；2026-10-15 全量收敛后 14 个在跑容器注入的 `NACOS_USERNAME` 实测已全为 `xinfei`。⚠️ 构建目录 `/home/pdwl/xinfei-build/deploy/apps/.env` 仍写 `pinda`，手工拿它 compose 会把凭据刷回旧值。

> 历史机制已删（2026-10-10）：旧 `pd-authority` 的 `AccessFilter` 资源关卡随模块删除不复存在；新网关口径见硬事实 4。

## 4.1 架构口径变更（2026-10-10 拍板）
- 旧 `pd-authority` 已废弃删除，禁再基于它开发/引用；认证由新建 `itxinfei-logistics-auth`（Sa-Token+多租户+验证码，端口 9000）承担，网关为新建 `itxinfei-logistics-gateway`（Spring Cloud Gateway）。
- **旧代码参照物（2026-10-15 二次收口）**：仓库内 `codeback/` 备份目录**已由用户删除、不再作为参照物**；上游旧权限项目 `D:\MyCode\xfqx`（2026-10-15 实测目录**仍在磁盘上**）已由用户拍定**废弃、不再依赖**，本仓库不引用它、不把它的文件当路径来源。⇒ 旧实现的结论**一律以《52-旧代码独占知识固化_计费事件与异常上报契约》为真源**（含 §六 逐条出处索引），日常开发**不需要访问任何旧代码**；只有在《52》明确缺项时，才从 git 历史改名前提交 `54261db6` 取局部对照（`git show 54261db6:pd-oms/pom.xml`）。**严禁把旧代码复制进业务模块**，禁在文档/脚本里新增指向 `codeback/` 或 `xfqx` 的取路指引。
- 全量重构已立项（D-61）：以上一条口径（《52》为旧知识真源）为参考、按《08》契约 / 《07》编码 / 《27》目标断言，全面重设计开发业务 Java/中间件/数据库（允许重设计表结构与内部分层，走 create-migration；禁夹带未拍板业务口径变更）。顺序与 DoD 见《94-核心功能全景盘点》§路线与《103-扩展路线图》（原《53》已于 2026-12-23 清理）。

## 5. 关键纪律
- 🔴 **代码必须走 Git**：本地改 → 编译自测 → `git diff` 给用户确认 → commit（中文 `type: 简述`）→ push 双远端（Gitea+Gitee）→ 服务器 `/data/xinfei-tms` 内 `git pull` → ci 构建 → compose 滚动部署。**严禁** scp 上传源码或 ssh 直改服务器文件（使工作区分叉、无审计）。仅仓库链路不可用时经用户同意可临时直改，事后立即回填并在《99》台账登记。dev 库 `UPDATE/INSERT` 修正也须先报完整语句 + `WHERE` 经确认再执行，并在改库后重新导出 `sql/` 全量包防复发。
- **多会话并行**：开工前读 `99-任务认领台账.md`，只改自己认领的模块/文件；"进行中"条目禁止其他会话动手，收工销账。
- 先读后写；复用既有 API；禁止过度设计（YAGNI）；禁硬编码（cron/阈值/地图 Key/状态数字）；前端请求过 `src/utils/request` 拦截器。
- **严禁跨模块写业务**：订单→itxinfei-logistics-oms、调度→itxinfei-logistics-dispatch、作业→itxinfei-logistics-work、基础→itxinfei-logistics-base、轨迹→itxinfei-logistics-netty。
- 管理端前端只有 `itxinfei-logistics-admin-ui-vue3`（旧 Vue2 工程 `pd-admin-ui` 已下线删除）；第三方库替换须经专项规范决策，禁"顺手"引第二个同类库/新中间件。
- 🔴 **数据库脚本已收口为单一全量包（2026-12-23 定，取代原按域分目录）**：`sql/` 下只有一个 `xinfei_tms_full_<日期>.sql`（建库头 + 129 张表 + 13 视图 + 全量数据 + 存储过程/触发器/事件，一条 `mysql -h<host> -uroot -p < 文件` 即可导入新环境）。原 219 份按 `auth/base/oms/dispatch/work/member/iot/settlement/seed/infra/patch` 分域的脚本**已归档到仓库外** `D:\MyCode\_docs-backup-20261223\sql-全部-219份-20261223.zip`，`.claude/skills/create-migration` 的按域迁移目录当前不适用。改库方式：内网 dev 库直接执行 DDL/DML（见下条授权），交付或迁移时重新 `mysqldump` 导出全量包。`sql/` 整体仍被 `.gitignore` 忽略、**不入库**；禁在任何会被 git 跟踪的目录新增 `.sql`（`docs/sql/` 同样被忽略；放错位置会触发 CI DB 门禁 `deploy-backend.yml`，diff 含 `*.sql` 须 `db_approved=true` 放行）。
- 🔴 **dev 库含中文 SQL 必须显式 utf8mb4 通道**：Windows 命令行/客户端默认 GBK 通道会把 UTF-8 文本双重编码入库（2026-10-16 事故：demo 账号 name 显示"æ¼"ç¤ºè´¦å·"乱码，已修复并固化种子（该脚本已随 2026-12-23 收口并入 `sql/` 全量包））。手工执行含中文 SQL 一律带 `mysql --default-character-set=utf8mb4`；批量/种子数据走 `sql/` 脚本不手敲；乱码检测一招：`HEX(col) LIKE 'C3%'`（正常汉字 UTF-8 三字节首字节 E4~E9，C3 开头=双重编码脏数据）。sys_* 表 collation 已统一 `utf8mb4_0900_ai_ci`（sys_dept 曾混 general_ci 致跨表 UNION 报 Illegal mix of collations，已 ALTER 收口；新建表须显式带此 collation）。

## 5.1 已生效变更与约束（2026-10-10 起，勿回退）
> 以下为已落地生效的约束与参考事实；详细变更历史见 git log，不赘述。

- **前端 API 前缀（2026-11-28 核实部署配置）**：**网关侧只认 `/api`**；浏览器层仍用 `/prod-api`（管理端 `.env.production`、移动三端 H5 构建），由容器 nginx（`deploy/apps/nginx/*.conf`）rewrite 到 `/api`，开发期 `vite.config.ts` proxy 把 `/dev-api` 剥掉后直转 `VITE_PROXY_TARGET`。改动前缀前先读这两处 nginx 配置，别只改一边。
- **i18n**：界面文案走 zh-cn/en 语言包，写死中文视为缺陷；品牌名/英文 slogan 不翻译。
- **favicon 换版**：改 `index.html` 引用加 `?v=版本号` query 绕过缓存。
- **移动三端登录**：提交体必须带 `tenantCode`（统一 `xinfei`）。
- **管理端菜单**：平级铺开，不做前端归组；无 title 的 `/` 根 Layout 壳须在侧边栏/顶栏取数时拍平（`useLayout.ts` 的 `flattenSidebarRoutes`），禁直接 filter 原始树；**禁止单独开动态路由开关**（4 前提缺一不可，见《58》）。

- **数据库执行口径（2026-10-16 用户明确授权）**：**内网 IP 与测试/开发环境的数据库，允许直接执行 DDL/DML**（即 `sql/` 下的全量包应用，改前先 `mysqldump` 备份被改表），执行前先 `mysqldump` 备份被改表即可，不再逐次请示；**公网 IP 服务器 与 生产数据库仍属红线，一律禁止**。判据 = 目标地址是否为公网可达 + 是否承载真实用户/生产数据，两者任一为"是"即禁止。项目现行开发库 = `xinfei_tms`（`192.168.20.88:3306`，笔记本虚拟机的 dev 单库，非生产）。
- **CI/CD**：`.gitea/workflows/build-check.yml` push 自动编译门禁；`deploy-backend.yml` 仅手动 Run workflow；前端统一 `bash /data/xinfei-deploy/deploy-fe.sh <admin|customer|courier|driver>`；门禁绿后 auto-deploy 变更感知自动部署（2026-10-16 恢复，原"自动部署已停"口径作废；判定上没上线看 `/data/m2/.xinfei-deploy.revision`）；`deploy-backend.yml` 手动兜底。
- **品牌色（取值只认一处）**：颜色 token 的**取值唯一真源 = 根 `DESIGN.md` §2.1**，本文件不复述 hex。执行要点：品牌主色承载白字（对比度需 ≥4.5:1），高饱和亮红**只做 ≤1% 面积点缀、禁做按钮底色**；改色只改 `DESIGN.md` → 再同步管理端 `element-plus-vars.scss` 与三端 `shared/styles/tokens.scss`，禁止逐页改色。**废止不得回退**：`#FF0033` 不得再作主色、`#E15536` 神领橙红、`#2B6CFF` 管理端蓝（见《03》D-10、《13》§2.1、《14》§3）。
- **dev 账号（口令见《57》，tenantCode=xinfei；2026-12-15 实测库内真实账号）**：管理端 `admin`；司机端 `driver01~03`、`demo01~07`（ROLE_DRIVER）；快递员端 `demo08~12`（ROLE_COURIER）；客户端 `customer01`；统一演示 `demo`。注意 `driver01~03` 与 `customer01` 另绑 ADMIN，故它们可通四端；跨端越权拦截要用 `demo01~07`/`demo08~12` 这类纯角色账号验证。业务表非空：`base_truck_driver` 17 行、`member_info` 18 行（旧口径"仍空"已作废）。
- **Logo 落地**：唯一清单与命名规范见 `docs/品牌物料清单与修复记录.md`；品牌资产库 `docs/brand/`（透明优先，白底图一律 `-white-bg` 后缀，反白用 `*-white-transparent.png`）；管理端 `public/favicon.ico` + `public/apple-touch-icon.png` + `src/assets/images/`（logo-full.png 220×73 侧栏展开横标 / logo-mark.png 折叠图形标 / login-hero.png），登录页用 logo-full.png；移动三端 `src/static/`（logo-mark-transparent.png / logo-full-login.png / logo-app.png / favicon.ico / logo-<48~1024>.png 供 manifest / empty|error|avatar-default|placeholder.png 占位素材），登录页 `/static/logo-full-login.png`。
- **Nacos 分组迁移 xinfei-tms（2026-10-14 已生效）**：13 个后端服务 yml（含 `itxinfei-logistics-web/itxinfei-logistics-web-*` 嵌套目录，迁移时目录名为 `pd-web/`，共 42 处 `group:`）+ Nacos 服务端 14 个配置已从 `pinda-tms` 组迁至 `xinfei-tms` 组，滚动部署后全部服务已验证注册新分组；旧组已清空——2026-10-15 以 `xinfei` 账号 OpenAPI 实读：`xinfei-tms` 组 14 条（`itxinfei-logistics-auth.yaml` + 13 个 `itxinfei-logistics-*.yml`，含新增 `itxinfei-logistics-file-server.yml`）、`pinda-tms` 组 0 条、public 0 条。
- **服务器品牌文案（2026-10-14 已改）**：Gitea `APP_NAME = 心飞物流`（已重启生效，配置备份 `.bak-xinfei`）、宝塔 `pinda-fronts.conf` 与 `/data/pinda-deploy/deploy-fe.sh` 注释已替换；`/data/pinda-tms/deploy/` 10 个文件的"品达TMS"注释已改（均带 `.bak-xinfei` 备份）。镜像/容器/库名等运行时标识符由 `0c41133` 停机迁移统一处理，勿散改。
- **CI 前端部署哨兵值修复（2026-10-14，提交 72463356）**：`build-check.yml` 全量收敛路径曾把 `APPS=ALL` 直拼镜像名导致 `pinda/pd-ALL-h5` 非法标签，已改为真实四端列表 `admin driver courier customer`；后端 `SERVICES=ALL→$ORDER` 翻译逻辑不变。
- **Git 历史重写瘦身（2026-10-15）**：全历史移除 `**/target/**`、`docs/讲义`、zipkin jar、ip2region.db 等（292→133 MiB，-54%），**SHA 全变**并强推三远端对齐 `fdc82c5b`（Gitea/Gitee/GitHub）；服务器部署基线已重播种 `/data/m2/.xinfei-deploy.revision=fdc82c5b`；各文档/台账中的旧 SHA（如 `8bf0ea69` 及更早）仅作史料，引用一律以新历史为准；回退备份 `%TEMP%\xinfei-rewrite.git` 暂留。
- **xinfei/xinfei-tms 仓库已建（2026-10-14）**：Gitea 新组织 `xinfei`（full_name: Xinfei Logistics）+ 公开仓库 `xinfei/xinfei-tms`，master 已推送；workflow 的 clone URL 从此仓库拉取，`check_only` 门禁与 fe-compile 已验证跑绿。本地 remote 共四个：`gitea`/`xinfei`（均指 `xinfei/xinfei-tms`，凭据见《57》）、`origin`（Gitee）、`github`（GitHub）；旧 `pinda/pinda-tms` 已归档，去留待停机迁移收口后再定。
- **Gitea 账号改名收口（2026-10-15）**：管理员账号由 `pinda` 改名 **`xinfei`**、口令见《57》（API 不支持改名，经 sqlite 直改 user 表+repository.owner_name+user_redirect 转移实现，DB 备份 `/data/backup/gitea.db.bak-rename-20261015`；原 id2 占名空用户 xinfei 已删、其名下 xinfei-tms 仓库已转 id1，仓库 URL 不变）。配套：`/etc/xinfei-gitea-cred`（凭据见《57》）、本地 remote 与 `/data/xinfei-tms` checkout origin 已切新凭据、act_runner 重注册为 **`xinfei-host`**（镜像 `ci/xinfei-ci:latest`，旧离线 runner 已清）。验证：API 认证/推送/run#22-24 全绿。注：run#19-21 的 auto-deploy 失败是连续 push 间基线文件未就绪→门禁回退根提交 diff 误命中历史已删 .sql 的**暂态**，非账号问题；批次7（Nacos 凭据口径/pd-net 换名/DEPLOY_HOST 参数化/恢复自动部署）由用户并行完成。
- **pd→xf 停机迁移全面收口（2026-10-15）**：唯一权威库=`xinfei_tms`（旧 `pinda_tms` 已备份 `/data/backup/pinda_tms_final_20261015.sql.gz` 后删除）；Nacos 仅存 `xinfei-tms` 组 14 条 `itxinfei-logistics-*.yml`（旧 `pd-*.yml` 与 `pinda-tms` 组已删，备份在 `/data/backup/nacos_20261015/`，注：仅 1 份落盘备份，其余内容可从 git 历史找回）；旧 `pinda/*` 镜像 35 个已清；宿主 `/data/pinda-*` 已全部改名 `/data/xinfei-*`（deploy 脚本/巡检脚本/systemd timer/cron/OS 配置同步更名）；Gitea 旧仓库 `pinda/pinda-tms` 已**归档**（未删除）；本地 remote `gitea`/`xinfei` 均指 `xinfei/xinfei-tms`，Gitee/GitHub 为 `itxinfei/xinfei-tms`。验证：17 容器全 healthy、登录+核心端点冒烟通过、CI build-check 绿、基线 `/data/m2/.xinfei-deploy.revision`。遗留收口（2026-10-15 全部完成）：Gitea 账号已由 `pinda` 改名 `xinfei`（凭据轮换见《57》，`/etc/xinfei-gitea-cred` 与本地 remote 同步更新），runner 镜像 `ci/pinda-ci`→`ci/xinfei-ci` 已重建，改名后 CI compile 已跑绿；Gitee 仓库 `itxinfei/xinfei-tms` 已本机推送同步（`68ecc7a7`）。详见《57》《99》。
- **RabbitMQ 迁移收口（2026-10-15）**：唯一用户 `xinfei`（口令见《57》；administrator、vhost `/`）；旧 `pinda` 用户已删除（3 条连接全部走 xinfei 后清理）；Nacos `itxinfei-logistics-netty.yml`/`itxinfei-logistics-dispatch.yml` 与 `/data/ci/apps.env` 凭据均为 xinfei。
- **SCG 5.0 路由前缀迁移（2026-10-22 事故修复 `ef798673`）**：SC 2025.1 列车将网关属性前缀 `spring.cloud.gateway.*` **静默**迁移为 `spring.cloud.gateway.server.webflux.*`（旧前缀不绑定、不报错、路由表全空——白名单路径 404 / 非白名单 401，当日验证码 404 实案）。网关路由现已配置在 `itxinfei-logistics-gateway/application.yml` 的 `server.webflux` 层级；**SC 大版本升级后必须冒烟任一 `/api/<端>/anno/*` 接口验证路由**（编译通过≠升级完成）。

## 5.2 当前阶段工作定调（🔴 2026-10-11 拍板，最高优先级）
> 权威全文：SRS《06》§1.6；执行摘要《12》§0/§4。项目处于内网 dev、半成品、无真实用户、不上线；开发一切围绕管理端可见可用展开。

1. **唯一主战场 = 管理端 `itxinfei-logistics-admin-ui-vue3`**：按《55》《14》《16》做全做完、设计好；DoD = 写完 → 提交 → `bash /data/xinfei-deploy/deploy-fe.sh admin` 部署 → 192.168.20.88 浏览器可见可用。后端任务以"打通管理端所需接口/数据"为优先级，不为架构完美阻塞页面。
2. **dev 不做生产级安全功课**：中间件 dev 口令**唯一真源《57》**（MySQL/Redis/RabbitMQ/Nacos；禁止在配置/文档复述取值——《12》§15B），默认值可直接写 yml/compose；不要求密钥外置/0600/轮换。已落地的 Sa-Token/网关/多租户保留运行、不深化不拆除。**例外（2026-12-22 定，合规不豁免）**：个人信息保护（面单/证件/手机号脱敏）、寄递实名收寄与收寄验视留痕、日志留存 ≥6 个月，这三类**不属于 dev 豁免范围**，一律按《118-中国市场合规基线清单》《119-P0合规整改派单卡》执行；与本条其余内容冲突时，以《118》为准。
3. **底线**：真实第三方凭证（地图 AK、微信/支付宝商户密钥、短信密钥）不入库，走环境变量/部署注入；真实用户/公网上线前另立生产加固清单统一收紧。
4. 本条与其他文档/记忆中的旧安全口径冲突时，dev 阶段以本条为准；不构成上线后的永久豁免。
5. **决策边界：用户定方向，实现层不请示**（权威全文 SRS《06》§1.6-5、《12》§0-4）：
   - **问**：业务口径变更、新依赖/新中间件、表结构重设计、跨 3+ 文件架构改动、UI 方向取舍、生产/不可逆操作、红线清单配置文件。
   - **不问直接做**：符合《阿里巴巴 Java 开发手册》的常规实现；符合市场通行规范的选择（RESTful/HTTP 状态码/分页/BCrypt/标准组件）；国家/行业强制合规细节；简单 bug、编译错误、判空边界、文档已明确内容。历史"拍板/待确认"是留痕不是待办，照做不提请；拿不准默认按实现做并注明决策点。

6. **Git 关联铁律（2026-10-26 用户定）**：任何新文件关联进 git（`git add` 或从 `.gitignore` 移除屏蔽规则）**须经用户明确同意**，不得擅自 `git add -A` / 通配加回。与开源项目无关的本地散件（截图 PNG、一次性验证脚本、含第三方厂商 key 的文件、服务器守护进程配置等）一律保持 untracked + `.gitignore` 屏蔽；`docs/` 下的需求文档与部署文档允许入库。第三方厂商 key（Tavily/Firecrawl/地图/短信/支付等）、公网 IP 账号密码、生产环境凭据**严禁推到公开端（Gitee/GitHub）**，仅留内网 Gitea；内网 IP（如 192.168.20.88）不涉密，泄露无妨。**任何推向 Gitee 公开端的动作都必须先提示用户确认，不得擅自推送**（用户原话：以后不要再把其他文件上传到 gitee，如果要上传必须提示我）。

## 5.3 Agent 派单（本项目，2026-12-22 按两级目录实测订正）

> **实测事实（两级目录，勿混淆）**：
> - **全局** `C:\Users\itxinfei\.claude\agents\`（7 个通用 agent）：`java-developer`、`frontend-developer`、`code-reviewer`、`bug-analyzer`、`dev-planner`、`ui-sketcher`、`story-generator`
> - **项目** `.claude/agents/`（2 个项目级）：`arch-guardian`、`vue3-migrator`
> 派单时按类型选：通用开发/审查派全局 agent，架构与迁移派项目 agent。**以为"项目目录下没有就不存在"是错的**（2026-12-22 曾误判一次，已订正）。

- 后端任务优先派 `java-developer`；写完代码立即派 `code-reviewer` 审查；深度调试派 `bug-analyzer`；方案拆解派 `dev-planner`。
- 前端任务派 `frontend-developer`；需要草图/原型派 `ui-sketcher`。
- 跨模块依赖/分层违规守护、新增模块、推广 ArchUnit 架构测试：派项目级 `arch-guardian`。
- `vue3-migrator` 仅在回溯性 Vue2→Vue3 迁移场景启用；迁移已全部完成（旧《16》已随 2026-12-23 文档清理删除），常规管理端页面任务直接处理。
- Subagent 不能提问、不能做 GATE 判断：GATE 决策与最终验收留在主会话。

---

*本文件为入口。任何与 `docs/需求文档/` 权威文档冲突的"优化"默认无效，须先修订文档并经人工确认。*

<!-- open-wot agent instructions start -->
## Wot UI Agent Instructions

Before generating or modifying wot-ui component code, read the project Skill at `.claude/skills/wot-ui-v2/SKILL.md` and query the configured `wot-ui` MCP server for version-accurate APIs and examples.

<!-- open-wot agent instructions end -->

## 中间件地址约定（2026-11-24，禁改回）

dev/local 与共享默认配置统一指向共用中间件栈 **192.168.20.88** + 默认端口：MySQL 3306、Redis 6379、Nacos 8848/9848、MinIO 9000/9001、RabbitMQ 5672/15672、Elasticsearch 9200。

以下历史值已废弃，**禁止改回**：`192.168.20.130`、`192.168.20.131`、`192.168.20.133`、`172.168.20.222`、`192.168.200.128`、`localhost`、`127.0.0.1`；以及端口 `3307`、`3308`、`6380`、`6381`、`8858`、`9858`、`19200`、`9005`、`19005`、`19006`、`9100`、`9101`、`18080`。

原因与地址/端口映射表见 `D:\MyCode\部署手册-中间件与数据.md` §14。prod 配置由环境变量覆盖，不在此约定内。

## 服务端口约定（2026-12-13，禁改回）

权威口径 = 各模块 `src/main/resources/application.yml` 的 `server.port` + 服务器现役编排的 `ports`（2026-12-23 实测：docker-compose.min.yml 主编排 7 服务 + biz/tdengine 分拆；旧 app.yml 已删除、编排迁移中由并行线管理；最终以服务器 `docker ps` 实测为准）（本机实测：15 服务 + 2 executor + netty TCP 全部独占，无冲突）。

| 服务 | 端口 | 备注 |
| --- | --- | --- |
| gateway | 8760 | 统一入口 `/api/<端前缀>` |
| auth | 9000 | 曾让位争议已了结 |
| user | **8189** | 勿用 8182（历史临时覆盖值） |
| base | 8185 | XXL-Job executor **9998** |
| oms | 8186 | |
| work | 8187 | |
| dispatch | 8190 | XXL-Job executor **8999**（原默认 9999 撞呼叫中心 boot、19999 被养老占） |
| aggregation | 8191 | |
| netty | HTTP **8192** / TCP **8194** | 勿用 18192/8899（历史临时覆盖值）；TCP 端口键为 `netty.port`（`@Value` 无默认值，yml 与 Nacos 都必须提供） |
| optimizer | 8193 | |
| file-server | 8195 | 勿写 9999（路由清单旧笔误已修） |
| web-manager / driver / courier / customer | 8161 / 8162 / 8163 / 8164 | BFF |
| 前端 H5（admin/driver/courier/customer） | 8081 / 8082 / 8083 / 8084 | nginx 容器 |

compose 静态校验：19 个服务、22 个宿主端口无重复映射，healthcheck 探测端口与映射逐一相符。改动端口时**同步四处**：模块 yml、compose `ports`、Nacos 对应 dataId、`deploy/apps/route-inventory.md`。

## 站点地址约定（2026-12-23 定，禁改回）

官网和各端演示**同属一个站点**：`docs/` 目录整体发布。**主站 = Cloudflare Pages**（项目 `itxinfei-itxinfei-logistics`，`build_command` 空、直接发布 `docs/`，根路径靠 `docs/_redirects` 抹平前缀），**GitHub Pages 为镜像/过渡**。演示页是站点里的子路径。

| 用途 | Cloudflare Pages（主） | GitHub Pages（镜像，过渡保留） | 目录 |
| --- | --- | --- | --- |
| 官网 | `https://itxinfei-logistics.pages.dev/`（Astro 官网，2026-12-23 实测已在 CF 运行） | `https://itxinfei.github.io/itxinfei-logistics/` | `docs/index.html` |
| 后台管理端演示 | `https://itxinfei-logistics.pages.dev/demo/admin/` | `https://itxinfei.github.io/itxinfei-logistics/demo/admin/` | `docs/demo/admin/`（`vite build --mode demo`） |
| 客户端 H5 | `https://itxinfei-logistics.pages.dev/demo/app/customer/` | `https://itxinfei.github.io/itxinfei-logistics/demo/app/customer/` | `docs/demo/app/customer/` |
| 快递员端 | `https://itxinfei-logistics.pages.dev/demo/app/courier/` | `https://itxinfei.github.io/itxinfei-logistics/demo/app/courier/` | `docs/demo/app/courier/` |
| 司机端 | `https://itxinfei-logistics.pages.dev/demo/app/driver/` | `https://itxinfei.github.io/itxinfei-logistics/demo/app/driver/` | `docs/demo/app/driver/` |

仓库已改名 `itxinfei/xinfei-tms` → `itxinfei/itxinfei-logistics`，GitHub Pages 项目站点前缀随之变为 `/itxinfei-logistics/`；旧地址 `itxinfei.github.io/itxinfei-logistics/` 由 user 站点仓 `itxinfei/itxinfei.github.io` 的 `itxinfei-logistics/index.html` 与根 `404.html` 跳转过渡，**仅作跳转，不承载新内容**。不要再为演示页单开仓库：`github.com/itxinfei/logistics-demo` 仅历史遗留，新内容一律进主仓库 `docs/demo/`。三端与 admin 演示构建统一 `VITE_BASE=./`（三端 `manifest.json` 的 `h5.router.base` 同为 `./`），同一份产物在任意子目录可跑，不需要为路径单独构建——**禁止写死 `/itxinfei-logistics/demo/app/<端>/` 这类绝对前缀**（改名后 GitHub 侧 404 白屏）；官网 Astro 不支持文档相对 base，GitHub 侧用 `/itxinfei-logistics/` 绝对前缀。`docs/demo/` 已在 `.gitignore` 开白名单，否则产物进不了仓库。发布流程真源 = 根 `PUBLISHING.md`。

以下旧值已废弃，**禁止改回**：

- 把 GitHub Pages 当主站：`https://itxinfei.github.io/itxinfei-logistics/` 及 `/itxinfei-logistics/` 下任意路径**仅作镜像与旧地址跳转**，新文档/新链接必须给 CF 主站地址
- 把演示页写回独立站点 `https://itxinfei.github.io/itxinfei-logistics-demo/` / `https://itxinfei-logistics-demo.pages.dev/`
- `https://github.com/itxinfei/xinfei-tms` —— 主仓库旧名（`itxinfei/xinfei-tms` 亦为旧仓名，GitHub 自动 301 到 `itxinfei/itxinfei-logistics`）

> 注：CF 侧 `docs/_redirects` 仍抹平 `/itxinfei-logistics/` 前缀以兼容 GitHub 路径，带前缀与不带前缀两种地址均可访问（2026-12-23 实测均 200）；`/itxinfei-logistics/` 前缀不算废弃值。

涉及地址的文件，改任何一处都要全改，否则会出现新旧混用：`README.md`、`README.en.md`、`CONTRIBUTING.md`、`PUBLISHING.md`、`AGENTS.md`、`CLAUDE.md`、`docs/index.html`（由 astro-sites 仓 `itxinfei-logistics/src/data/site.yaml` 构建生成）、`docs/wiki/项目功能说明书.md`、`itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1`、`itxinfei-logistics-admin-ui-vue3/.env.demo`、`itxinfei-logistics-admin-ui-vue3/vite.config.ts`、三端各自 `.env.demo` / `src/manifest.json`。

自查：`grep -rn "itxinfei-logistics-demo\|github.io/xinfei-tms" README.md README.en.md docs/index.html` 应为 0 命中；新文档/新链接的主站地址一律 `https://itxinfei-logistics.pages.dev/`，`github.io/itxinfei-logistics/` 只允许作为镜像/旧地址跳转出现。