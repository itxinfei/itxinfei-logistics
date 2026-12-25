# 网关路由清单（T-SEC-03 影子 API 防控）

> 版本：v1.0 | 日期：2026-10-16 | 真源：`itxinfei-logistics-gateway/src/main/resources/application.yml` routes 段
> 用途：《71-生产发布安全P0实施任务卡》T-SEC-03（A20 路由核对）——固化"路由清单 = 实际服务"的发布检查项。
> **每次发布前核对一次**：本清单与网关 yml 是否一致、清单与实际部署服务是否一致；发现清单外路由（影子 API）立即下线并登记《99》台账。

## 1. 路由清单（12 条）

| # | 路由 id | 匹配路径 | 目标服务 | 前缀剥离 | 说明 |
|---|---|---|---|---|---|
| 1 | itxinfei-logistics-auth | `/api/auth/**` | lb://itxinfei-logistics-auth (9000) | StripPrefix=2 | 认证服务；`/api/auth/anno/**` 为匿名白名单（登录/验证码，T-SEC-01 按 IP 严限） |
| 2 | itxinfei-logistics-auth-v1 | `/api/v1/**` | lb://itxinfei-logistics-auth (9000) | StripPrefix=2 | 系统管理 youlai 契约（controller.v1 包）。**⚠️ 当前 404 属 SYS 任务预留，勿当 bug 修**（见《71》附 B），清单标注"预留，待 SYS-01/02" |
| 3 | itxinfei-logistics-web-manager | `/api/manager/**` | lb://itxinfei-logistics-web-manager (8161) | StripPrefix=2 | 管理端 BFF |
| 4 | itxinfei-logistics-web-driver | `/api/web-driver/**` | lb://itxinfei-logistics-web-driver (8162) | StripPrefix=2 | 司机端 BFF（前端 H5 经容器 nginx rewrite /prod-api/web-* → /api/web-*） |
| 5 | itxinfei-logistics-web-courier | `/api/web-courier/**` | lb://itxinfei-logistics-web-courier (8163) | StripPrefix=2 | 快递员端 BFF |
| 6 | itxinfei-logistics-web-customer | `/api/web-customer/**` | lb://itxinfei-logistics-web-customer (8164) | StripPrefix=2 | 客户端 BFF |
| 7 | itxinfei-logistics-netty | `/api/netty-service/**` | lb://itxinfei-logistics-netty (8192) | StripPrefix=2 | 轨迹/定位服务（HTTP 8192；设备 TCP 接入 8194，不经网关） |
| 8 | itxinfei-logistics-file-server | `/api/file/**` | lb://itxinfei-logistics-file-server (8195) | StripPrefix=2 | 文件服务；`/api/file/view/**` 匿名放行（img src 无法带 token，URL 末段随机 uuid 不可枚举） |
| 9 | itxinfei-logistics-dispatch | `/api/dispatch-service/**` | lb://itxinfei-logistics-dispatch (8190) | StripPrefix=2 | 调度/通知服务；消息模板、定时调度与通知，非预留路由（compose 实际部署，application.yml :109） |
| 10 | itxinfei-logistics-share | `/api/share/**` | lb://itxinfei-logistics-oms (8186) | StripPrefix=2 | 运单只读分享；仅 `/api/share/public/**` 匿名放行，其余需登录（路由 id 为 share，实际转发至 oms，application.yml :118） |
| 11 | itxinfei-logistics-geo | `/api/geo/**` | lb://itxinfei-logistics-web-manager (8161) | **StripPrefix=1** | 地图服务代理（《100》A-02），下游 `GeoController("geo")` 落 `/geo/route`；需登录，无权限码。StripPrefix=1 的路由之一（规格定名 `/api/geo/route`，与 `/api/manager/**` 不同段） |
| 12 | itxinfei-logistics-staff | `/api/staff/**` | lb://itxinfei-logistics-auth (9000) | **StripPrefix=1** | 网点员工端（《110》§2.5），两个下游同挂本路由：`StaffOfflineController` → `/outlet/offline-sync`（权限码 `sys:outlet:offline-sync`）、`StaffRouteController` → `/outlet/route-snapshot/{date}`（权限码 `sys:outlet:route-snapshot`）；两者均 2026-12-21 入库 sys_menu 并加 `@SaCheckPermission`。StripPrefix=1 的路由之一（规格定名 staff 域，与 auth 既有 `/api/auth/**` 的 StripPrefix=2 不同段） |

## 2. 网关防护基线（与路由配合）

- `discovery.locator.enabled: false`（按服务名自动路由关闭，影子服务无法凭注册名被意外路由）——**发布检查项：确认保持 false**；
- 网关登录态鉴权（SaTokenConfigure）：除下列**已核实 8 条**匿名路径外一律要求登录（📌 2026-12-24 订正 Q-O16：原只登记 4 条，漏 `share/public`、`forms/public`、`stream-manager/gps`、`oms/pay/callback`）——`/api/auth/anno/**`、`/api/file/view/**`、`/api/share/public/**`、`/api/v1/forms/public/**`、`/api/manager/stream-manager/gps`、`/api/oms/pay/callback/**`、`/actuator/health`（含 `/**`）、`/favicon.ico`；来源＝`itxinfei-logistics-gateway` `SaTokenConfigure`（`addExclude` + `SaRouter.match(...).stop()`）；
- 同一 token 透传 + Same-Token 注入（ForwardSameTokenFilter）：下游七服务入站校验（T-SEC-04）；
- 全局过滤器链：RequestSanitizeFilter(-300，URL 过滤/头剥离/真实IP) → SecurityHeadersFilter(-260，安全响应头) → RateLimitFilter(-250，四档限流) → ForwardSameTokenFilter(-100) → RequestLogFilter(-50，traceId+访问日志)。

## 3. 敏感路径检查（发布前 curl 验证全 404/401）

| 路径 | 预期 | 依据 |
|---|---|---|
| `/actuator/env`、`/actuator/beans`、`/actuator/*`（除 health） | 404（网关仅暴露 health） | T-SEC-02/A6 |
| `/druid/*` | 404 | 无路由 |
| `/swagger-ui.html`、`/v3/api-docs` | 404（BFF swagger 默认关） | T-SEC-02/A6 |
| `/env`、`/nacos/*` | 404 | 无路由（Nacos 控制台不经网关） |
| 任意未注册服务名（如 `/api/itxinfei-logistics-base/**`） | 404 | locator 关闭 + 无该前缀路由 |

## 4. 变更登记（改路由必改本清单，随仓库走）

| 日期 | 变更 | 提交 |
|---|---|---|
| 2026-10-16 | 初版：核对 8 条路由与实际服务一致 | — |
| 2026-12-13 | 修正端口标注：netty 8185→8192（8185 实为 base）、file-server 9999→8195；与实测监听逐一核对 | — |
| 2026-12-21 | 补齐网关 yml 实有但清单漏登的两条路由：dispatch(`/api/dispatch-service/**`,8190)、share(`/api/share/**`,→oms 8186)；8 条→10 条，与网关真源一致 | — |
| 2026-12-21 | 新增 `/api/geo/**`（→web-manager 8161，StripPrefix=1）承载《100》A-02 百度地图代理 `/api/geo/route`；10 条→11 条，网关 yml 与本清单同步 | 待提交 |
| 2026-12-21 | 新增 `/api/staff/**`（→auth 9000，StripPrefix=1）承载《110》§2.5 网点离线队列批量提交 `/api/staff/outlet/offline-sync`；11 条→12 条，网关 yml 与本清单同步 | 待提交 |
| 2026-12-21 | 同一 staff 路由下新增只读端点 `/api/staff/outlet/route-snapshot/{date}`（末端路线离线包，数据源 `terminal_route_snapshot` 由《109》写入）；不新增路由，第 12 行说明同步两个下游控制器与权限码；订正第 12 行「权限码未签批」旧表述（offline-sync 已入库并加注解） | 待提交 |
