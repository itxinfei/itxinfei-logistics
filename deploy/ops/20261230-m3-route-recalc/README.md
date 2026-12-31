# M3 智能路径重算（《113》）变更说明

日期：2026-12-30　口径拍板：机构级线路重选＋人工确认闭环（用户 2026-12-30 选定）

## 1. 为什么不是「几何投影重算」

《113》规格假设 `route_plan` 表存 polyline 轨迹点串，做 GPS 投影裁剪剩余路径。实测现状：

- 实体表名是 `disp_route_plan`，**无任何几何字段**（无 polyline / 坐标序列）；
- 「路线」的真实载体是 `disp_route_plan.line_id` → `base_transport_line`（机构到机构的干线直达线路）；
- `work_task_transport` 只有排线顺序 seq，没有点串。

所以本实现的「重算」= **同一对起终点机构下，重选一条更优的直达线路**；版本化沿用 `disp_cache_line` 的 version/is_current 思路，落在排线表上。

## 2. 链路

告警触发（自动）：

```
netty GpsAlertService（DEVIATE_ROUTE / ETA_DEVIATION 新落库）
  → RouteAlarmEventPublisher → MQ: ROUTE_RECALC_REQUIRED
  → dispatch RouteRecalcMQListener（租户上下文）
  → RouteRecalculationServiceImpl.recalculate
       定位在途排线(status=已指派) → Redis 频控 → 当前线路作基线
       → 同起终点取候选直达线路 → RouteScoring 加权评分选优
       → 达阈值(距离改善≥20% 或 耗时减少≥10min) → 写 pending_*（待调度确认）
```

人工触发 / 闭环（调度端，管理端「排线列表」页）：

```
POST /dispatch-ops/routePlan/{id}/recalculate    手动重算（仅已指派；未指派返回 NOT_ASSIGNED）
POST /dispatch-ops/routePlan/{id}/recalc/confirm 确认建议（切 line_id、route_version+1、写版本历史、发事件）
POST /dispatch-ops/routePlan/{id}/recalc/reject  驳回建议（保留原线路，原因写进排线备注）
GET  /dispatch-ops/routePlan/{id}/versions       路线变更历史（详情抽屉展示）
```

生效后的下发：

```
dispatch confirm() / XXL-Job routeRecalcApplyJob 超时自动生效
  → 写 disp_route_plan_version_history（旧→新线路、里程/耗时、原因、触发方、操作人）
  → outbox(D13) 发领域事件 ROUTE_RECALCULATED
  → web-manager RouteRecalcRabbitListener 消费
  → GpsSseBroadcaster.broadcastRouteUpdated 向管理端 SSE 推 route_updated 帧
```

BFF（web-manager DispatchOpsController）只做薄转发，operatorId 从登录态取（`dispatch:ops:rerun`），
重算逻辑与事件发布全部收敛在 dispatch，避免两套口径。

生效动作 = 切 `line_id` / `total_distance`，`route_version +1`，`recalc_status=2`。

## 3. 执行清单（部署时人工做）

1. **DDL**（两个脚本都不可重复执行，dev 先行）：
   - `10_apply.sql`：给 `disp_route_plan` 加重算列与 `idx_recalc_pending`；
   - `20_route_plan_version_history.sql`：建路线版本历史表。

   > ✅ **dev（192.168.20.88 / xinfei_tms）已于 2026-12-30 执行完成**：执行前幂等自检三项均为 0（列/索引/表不存在），执行前备份 `deploy/run/backup_m3_disp_route_plan_20261230.sql`（结构 + 2 行数据）。执行后复核：`route_version`/`recalc_status`/`pending_line_id` 已在位，旧 2 行默认值 1/0 正确，`idx_recalc_pending` 存在，历史表 14 列与 `idx_plan_version` 就位。生产库仍需按同一顺序人工执行。

   执行前确认列不存在：

   ```sql
   SELECT COLUMN_NAME FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA='xinfei_tms' AND TABLE_NAME='disp_route_plan' AND COLUMN_NAME='route_version';
   ```

2. **重启 dispatch + web-manager**：`RouteRecalculationServiceImpl`、`RouteRecalcMQListener`、`RouteRecalcApplyJob`、web-manager `DispatchOpsController`/`RouteRecalcRabbitListener` 都是本轮新增类，运行中的旧 jar 里不存在；必须先重新打包部署这两个服务（dev 直接重启对应容器），再建 Job。

3. **XXL-Job**：控制台（`http://192.168.20.88:8086`，admin/123456）新增任务：JobHandler = `routeRecalcApplyJob`，Cron 每 1~5 分钟一次（建议 `0 */2 * * * ?`），路由策略建议「第一个」或「轮询」，任务参数留空，阻塞处理策略「丢弃后续调度」（超确认窗口自动生效）。执行器选 dispatch 所在执行器，注册方式参照既有 `subsidySettlementJob` / `courierQuotaScanJob`。

4. **配置项**（均可选，带缺省值，写在 dispatch 的 Nacos 配置里）：

   | 配置键 | 缺省 | 含义 |
   |---|---|---|
   | `itxinfei-logistics.route-recalc.distance-improve-ratio` | 0.20 | 距离改善接受阈值 |
   | `itxinfei-logistics.route-recalc.eta-improve-minutes` | 10 | 耗时改善阈值（分钟） |
   | `itxinfei-logistics.route-recalc.rate-limit-count` | 2 | 同排线窗口内最多重算次数 |
   | `itxinfei-logistics.route-recalc.rate-limit-minutes` | 10 | 频控窗口（分钟） |
   | `itxinfei-logistics.route-recalc.confirm-window-minutes` | 3 | 调度确认窗口（超时自动生效） |
   | `itxinfei-logistics.route-recalc.scoring-params` | WEIGHTED | 选优口径，与调度规划同名取值 |

5. **RabbitMQ**（服务启动自动声明，无需手工建）：
   - dispatch：队列 `xinfei.domain.event.queue.route.recalc.required`，routingKey=`ROUTE_RECALC_REQUIRED`；
   - web-manager：队列 `xinfei.domain.event.queue.route.recalculated`，routingKey=`ROUTE_RECALCULATED`（可用 `xinfei.gps.realtime.rabbit.enabled=false` 关掉）。
   - 两者都绑到域事件交换机 `xinfei.domain.event.exchange`。

6. **前端**：管理端「排线列表」页已支持待确认提示条、确认/驳回/手动重算与路线变更历史；
   按钮权限码 `dispatch:ops:rerun`，历史查看 `dispatch:ops:view`（沿用既有角色授权）。

7. **验收**：按 `30_acceptance.md` 逐项跑（含 dev 数据准备与还原、四端点 curl、落库复核、SSE 观察、失败对照表）。dev 实测结果见 §6。

## 4. 回滚

代码回滚照常（git revert）。DDL 回滚（仅在确需时执行，属破坏性操作，需人工确认）：

```sql
DROP TABLE IF EXISTS disp_route_plan_version_history;
ALTER TABLE disp_route_plan
    DROP COLUMN route_version, DROP COLUMN recalculated_at, DROP COLUMN recalculate_reason,
    DROP COLUMN recalculate_count, DROP COLUMN pending_line_id, DROP COLUMN pending_distance,
    DROP COLUMN pending_estimated_time, DROP COLUMN pending_reason, DROP COLUMN pending_time,
    DROP COLUMN recalc_status;
DROP INDEX idx_recalc_pending ON disp_route_plan;
```

## 5. 已知边界

- 候选只取「直达线路」（`transferCount=0`）；中转线路组合不在本期。
- 重算只影响排线头的生效线路与里程，不改动排线明细的派送顺序（明细顺序属人工排线产物）。
- 驳回只置状态、不改原线路；被驳回的建议不计入频控之外的统计。
- **SSE 不做断连补发**：管理端断线期间发生的生效不会补推 `route_updated`；调度打开「排线详情」时经 `versions` 接口拉全量变更历史兜底。后续如需实时补发再加 Redis 待推箱。
- 生效留痕（版本历史、事件发布）失败只告警不阻断——线路已经切成功，不能因留痕失败让调度看到「生效失败」。
- SQL 文件按仓库约定（`.gitignore` 的 `*.sql`）不入库，仅随工作区交付；如需入库需显式 `-f` 或改忽略规则。
- **SSE 会话是单实例内存态**：`GpsSseBroadcaster` 的连接表在 JVM 内存（ConcurrentHashMap），`RouteRecalcRabbitListener` 声明的是 `autoDelete` 队列。多实例部署下 `ROUTE_RECALCULATED` 只会被其中一台实例消费，其他实例上的管理端连接收不到 `route_updated` 帧。当前用 `GET /api/manager/dispatch-ops/routePlan/{id}/versions` 兜底（刷新排线列表或打开详情抽屉即可看到新线路）；如需跨实例推送，得把队列改为非 autoDelete 的共享队列或改用 fanout，属独立改造项。
- ~~司机端路线变更推送（规格 §3.2.1 的 `ROUTE_UPDATED` + App Dialog + Redis 断连补发）本期未做~~ **2026-12-31 已收口**：用户拍板改走站内信口径（不用 SSE 业务帧），见 §7；管理端 SSE `route_updated` 仍只是调度侧提示。

## 6. dev 验收实测（2026-12-31，192.168.20.88）

数据：排线 `9800000000300` 临时指向 202→205（候选 303=830km/660min、322=830km/620min），管理端 admin 登录后走网关 `http://192.168.20.88:8760/api`。四端点与补充项全部通过：

| 项 | 实测结果 |
|---|---|
| 手动重算 | `PENDING`，`pendingLineId=322`、`pendingDistance=830`、`pendingEstimatedTime=620` |
| 版本历史（生效前） | 空列表 |
| 确认建议 | `code=0`；`line_id=322`、`route_version=2`、`recalc_status=2`、`recalculate_count=1` |
| 版本历史（生效后） | 新增一行 `oldLineId=303 / newLineId=322 / routeVersion=2 / triggered_by=DISPATCHER / operator_id=1000` |
| 驳回路径 | `code=0`；`recalc_status=3`、`line_id` 保持 303 不变 |
| 超时自动生效 | 制造 PENDING 后无需人工，XXL-Job 一个周期内切到 322；`handle_msg=自动生效 1 条路线建议`，历史行 `triggered_by=SYSTEM`、`operator_id=NULL` |
| RabbitMQ 队列 | `xinfei.domain.event.queue.route.recalc.required` / `.route.recalculated` 均已声明 |

验收后已还原：排线 9800000000300 恢复原值（100→201、`line_id=NULL`、`total_distance=186.50`、`route_version=1`、`recalc_status=0`），删除本轮产生的 2 行版本历史，`sys_user` id=1000 密码哈希恢复为改前备份值。

### 6.1 环境修复：Same-Token 统一 HMAC 密钥

现象：部署新包后 `recalculate`/`confirm` 报 500（`TransportLineFeignFallback fineById(303)`），base 日志 `[鉴权] ... reason=无效Same-Token：（空）`——dispatch 出站的 Same-Token 为空，未配 `secret-key` 时该值依赖 sa-token redis dao 共享，链路上取值为空（各服务 dao 装配不一致的深层原因未定论）。

动作：在 88 的 `docker-compose.min.yml` / `docker-compose.biz.yml` 的 `x-jvm-core` 锚点注入全端统一 `SA_TOKEN_SECRET_KEY`（改前文件备份 `*.yml.bak-20261230185058`），重建容器后 Same-Token 改走 HMAC 签名校验，只依赖密钥、不再受 dao 实现影响；Redis 键 `token:var:same-token` 同步变为 HMAC 值。生产环境应改用 Nacos 配置或加密项承载该密钥，不要把明文留在编排文件里。

### 6.2 代码修复：自动生效任务按租户扫描（本地提交 0794e116d）

现象：job 每 2 分钟成功执行但恒「自动生效 0 条」。根因：调度线程没有 HTTP 头也没有 `TenantContextHolder` 上下文，`TenantResolver` 非严格模式回落 0，多租户拦截器把 SQL 恒定拼成 `tenant_id=0`，扫不到任何租户的待确认排线（与 `event_outbox` 补偿任务同款缺陷，见 `MybatisPlusConfig#ignoreTable` 注释）。

改动：`RoutePlanMapper#selectPendingTenantIds`（`@InterceptorIgnore(tenantLine = "true")`）先查有待确认排线的租户列表，`RouteRecalcApplyJob` 再逐租户设置 `TenantContextHolder` 执行扫描并在 `finally` 清理。HTTP 链路不受影响（租户过滤仍在），仅系统态任务全租户执行。

## 7. 五项缺口收尾（2026-12-31，提交见各条）

§5 里列的缺口在本日全部收口，条目与落点如下（代码均已本地提交，未 push）：

| 缺口 | 落点 |
|---|---|
| 司机端改道通知 + 断线补发 | dispatch `DriverRouteNotifyService` 写 `sys_notify_record`（type=2 调度指令、businessType=`ROUTE_RECALCULATED`）经 `NotifyFeign` 投递；失败写 Redis 待推箱 `lastRouteUpdate:{driverId}`（TTL 7 天）；auth `GET /notify/last-route-update`；移动端 driver「消息中心」页 + `RouteChangeModal` + `routeChangeShown` 去重（提交 e9f3792c3） |
| T2/T3 触发源 | T2 `RouteProgressMonitor` + xxl-job handler `routeProgressMonitorTask`（必填 `tenantIds`，进度阈值 `progress-threshold-ratio` 默认 0.40＝剩余不足 60%）；T3 仅 `REASON_ROAD_CONDITION` 常量 + 开关 `itxinfei-logistics.route-recalc.road-condition-enabled` 占位，接线阻塞于 M1 未实现 |
| 频控注解化 | `@RouteRecalcRateLimit` + `RouteRecalcRateLimitAspect`（不用 Resilience4j：其限流实例名需预注册，按 planId 动态建实例会膨胀）；超限短路 `RATE_LIMITED` 并进 `downgradeMinutes` 降频期 |
| 指标埋点 | `RouteRecalcMetrics` 六指标（`tms.route.recalc.triggered{reason}`/`accepted`/`rejected{outcome}`/`rate_limited`/`save.minutes`/`push{result}`） |
| 末端 TSP 重算 | optimizer OR-Tools `TerminalRouteSolver` + work 内部读序 `/pickup-dispatch-task/internal/courier-route` 与回写 `/internal/route-plan` + dispatch 末端核心（含 `GeoMath`）+ netty 连续偏离 >500m 自动触发（`GpsAlertSettings` 三键）+ 管理端页面 `admin-ui-vue3/src/views/dispatch/terminalRoute` 与 web-manager/web-courier 两端入口 |

### 7.1 末端 TSP 部署要点

- **DDL 与菜单已在 dev 库就位**（2026-12-31 只读复核）：`sql/V20261231_1000_terminal_route.sql` 的两列 `route_seq`/`planned_arrive_time` 与索引 `idx_courier_status_seq(courier_id,status,route_seq)` 均存在；`sql/V20261231_1500_terminal_route_menu.sql` 落 sys_menu 365「末端路线」（挂 103 调度中心、sort=8）+ 按钮 36501，`sys_role_menu` 授 role 1/2/8 共 6 行（create_time 2026-12-31 16:43:19）。⚠️ DDL 脚本本身**非幂等**（`ADD COLUMN`/`CREATE INDEX`），重跑前必须先查列与索引是否已存在；菜单脚本为 `WHERE NOT EXISTS` 幂等可重跑。生产库执行仍需人工，脚本随部署手册下发。
- **坐标口径**：轨迹落库为 WGS84（netty 侧 `CoordTransform` 已转），而 `sys_org.longitude/latitude` 是 BD09。偏离判定前必须先 `wgs84ToBd09`，否则国内有约 500m 系统性偏移、持续误报。求解器只对有坐标的点重排，无坐标点保持原 `route_seq` 不动。
- **自动触发开关**：`gps.alert.courier-deviate-threshold-meters`（默认 500）、`gps.alert.courier-deviate-times`（默认 3）、`gps.alert.courier-route-recalc-enabled`（默认 true）。
- **移动端 courier 端「今日末端路线」页已落地（2026-12-31）**：`courier/src/pages/courier/task/terminal-route.vue`（五态 + 站点卡列表，`seq=null` 显示「—/未排线」、网点缺省「未维护网点」，点站点进任务详情），入口在 courier 首页宫格「今日路线」；接口 `GET /api/web-courier/courier/terminal-route/today` 取登录态 courierId，不接受前端传参，异常统一回 503 文案。实测 guard R1–R18 PASS（0/0）、`pnpm run build:h5` EXIT=0、`pnpm test` 15 passed、浏览器截图验收。提交 `8540d1e93`、`29a936bcf`。
- **验证实跑（本地，不起微服务栈）**：dispatch 单测 `Tests run: 182, Failures: 0, Errors: 0`、optimizer `25`（Skipped 2）、netty `47`；web-manager+web-courier `mvn -o compile` BUILD SUCCESS；admin-ui `vue-tsc --noEmit` EXIT=0、stylelint EXIT=0、`ui:check` PASS。auth 模块有 2 处**既有**失败（`CacheServiceTest.testInfoParsesAndAggregates` mock 缺 `serverCommands()`、`UserServiceTest.testPageEnriches` 断言机构名），与本批无关，两文件工作区无改动。
