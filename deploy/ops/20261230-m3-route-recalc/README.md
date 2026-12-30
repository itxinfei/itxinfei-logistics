# M3 智能路径重算（《113》）变更说明

日期：2026-12-30　口径拍板：机构级线路重选＋人工确认闭环（用户 2026-12-30 选定）

## 1. 为什么不是「几何投影重算」

《113》规格假设 `route_plan` 表存 polyline 轨迹点串，做 GPS 投影裁剪剩余路径。实测现状：

- 实体表名是 `disp_route_plan`，**无任何几何字段**（无 polyline / 坐标序列）；
- 「路线」的真实载体是 `disp_route_plan.line_id` → `base_transport_line`（机构到机构的干线直达线路）；
- `work_task_transport` 只有排线顺序 seq，没有点串。

所以本实现的「重算」= **同一对起终点机构下，重选一条更优的直达线路**；版本化沿用 `disp_cache_line` 的 version/is_current 思路，落在排线表上。

## 2. 链路

```
netty GpsAlertService（DEVIATE_ROUTE / ETA_DEVIATION 新落库）
  → RouteAlarmEventPublisher → MQ: ROUTE_RECALC_REQUIRED
  → dispatch RouteRecalcMQListener（租户上下文）
  → RouteRecalculationServiceImpl.recalculate
       定位在途排线(status=已指派) → Redis 频控 → 当前线路作基线
       → 同起终点取候选直达线路 → RouteScoring 加权评分选优
       → 达阈值(距离改善≥20% 或 耗时减少≥10min) → 写 pending_*（待调度确认）
  → 调度确认 confirm() / 驳回 reject()
  → XXL-Job routeRecalcApplyJob：超确认窗口(默认3min)自动生效
```

生效动作 = 切 `line_id` / `total_distance`，`route_version +1`，`recalc_status=2`。

## 3. 执行清单（部署时人工做）

1. **DDL**：在目标库执行 `10_apply.sql`（dev 先行）。脚本不可重复执行，执行前确认列不存在：

   ```sql
   SELECT COLUMN_NAME FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA='xinfei_tms' AND TABLE_NAME='disp_route_plan' AND COLUMN_NAME='route_version';
   ```

2. **XXL-Job**：控制台新增任务，JobHandler = `routeRecalcApplyJob`，Cron 每 1~5 分钟一次，建议轮询调度策略。

3. **配置项**（均可选，带缺省值，写在 dispatch 的 Nacos 配置里）：

   | 配置键 | 缺省 | 含义 |
   |---|---|---|
   | `itxinfei-logistics.route-recalc.distance-improve-ratio` | 0.20 | 距离改善接受阈值 |
   | `itxinfei-logistics.route-recalc.eta-improve-minutes` | 10 | 耗时改善阈值（分钟） |
   | `itxinfei-logistics.route-recalc.rate-limit-count` | 2 | 同排线窗口内最多重算次数 |
   | `itxinfei-logistics.route-recalc.rate-limit-minutes` | 10 | 频控窗口（分钟） |
   | `itxinfei-logistics.route-recalc.confirm-window-minutes` | 3 | 调度确认窗口（超时自动生效） |
   | `itxinfei-logistics.route-recalc.scoring-params` | WEIGHTED | 选优口径，与调度规划同名取值 |

4. **RabbitMQ**：dispatch 启动会自动声明队列 `xinfei.domain.event.queue.route.recalc.required` 并绑定到 `xinfei.domain.event.exchange`（routingKey=`ROUTE_RECALC_REQUIRED`），无需手工建。

## 4. 回滚

代码回滚照常（git revert）。DDL 回滚（仅在确需时执行，属破坏性操作，需人工确认）：

```sql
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
- SQL 文件按仓库约定（`.gitignore` 的 `*.sql`）不入库，仅随工作区交付；如需入库需显式 `-f` 或改忽略规则。
