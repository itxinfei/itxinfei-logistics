# M3 智能路径重算 验收清单

配套 `README.md`（变更说明与执行清单）。本清单假设 **DDL 已在 dev 执行完毕**、**dispatch 与 web-manager 已用新包重启**。

## 0. 数据准备（dev 库，验收后还原）

现有演示排线 `disp_route_plan.id=9800000000300` 是 `status=2`（已指派），但起终点 `100→201` 在 `base_transport_line` 里没有候选线路，直接测会返回 `NO_CANDIDATE`。需临时把它改到有候选的一对起终点：

| 线路 id | 起→终 | 距离 km | 耗时 min |
|---|---|---|---|
| 303 | 202→205 | 830 | 660 |
| 322 | 202→205 | 830 | 620 |

距离相同、耗时少 40 分钟（> 阈值 10min），应被选中。

```sql
-- 备份原值（整表备份已在 deploy/run/backup_m3_disp_route_plan_20261230.sql）
SELECT id, plan_no, start_org_id, end_org_id, status, line_id, total_distance, route_version, recalc_status
  FROM xinfei_tms.disp_route_plan WHERE id = 9800000000300;

-- 临时改造：指向有候选的起终点，生效线路设为较差的那条
UPDATE xinfei_tms.disp_route_plan
   SET start_org_id = 202, end_org_id = 205, line_id = 303,
       total_distance = 830.00, recalc_status = 0, pending_line_id = NULL,
       pending_time = NULL, recalculate_count = 0, route_version = 1
 WHERE id = 9800000000300;
```

验收完成后按上面 SELECT 的原值还原（或从整表备份恢复该行）。

## 1. 服务与任务检查

1. dispatch、web-manager 重启后日志无 `BeanCreationException` / `APPLICATION FAILED`。
2. RabbitMQ 队列已声明（服务启动自动建）：
   - `xinfei.domain.event.queue.route.recalc.required`
   - `xinfei.domain.event.queue.route.recalculated`
3. XXL-Job 已建 `routeRecalcApplyJob`（Cron `0 */2 * * * ?`），手动触发一次，日志应有扫描记录（无待确认时 0 条属正常）。

## 2. 接口验收

先取 token（管理端 admin/xinfei，tenantCode=xinfei），经网关 `http://192.168.20.88:8760/api`：

```bash
# ① 手动重算
curl -X POST "http://192.168.20.88:8760/api/manager/dispatch-ops/routePlan/9800000000300/recalculate" \
     -H "Authorization: <token>"
# 期望：status=PENDING，pendingLineId=322，pendingDistance=830，pendingEstimatedTime=620

# ② 看版本历史（此时应为空）
curl "http://192.168.20.88:8760/api/manager/dispatch-ops/routePlan/9800000000300/versions" \
     -H "Authorization: <token>"

# ③ 确认建议
curl -X POST "http://192.168.20.88:8760/api/manager/dispatch-ops/routePlan/9800000000300/recalc/confirm" \
     -H "Authorization: <token>"
# 期望：生效成功

# ④ 再看版本历史（应多一条：oldLineId=303，newLineId=322，routeVersion=2）
curl "http://192.168.20.88:8760/api/manager/dispatch-ops/routePlan/9800000000300/versions" \
     -H "Authorization: <token>"
```

驳回路径单独验：再改 `line_id=303`、`recalc_status=0`，重算出 PENDING 后调 `/recalc/reject?reason=验收驳回`，期望 `recalc_status=3`、`line_id` 保持 303 不变。

超时自动生效：制造 PENDING 后等 `routeRecalcApplyJob` 一个周期（≤2 分钟），期望无需人工即切到 322、`recalc_status=2`。

## 3. 落库复核

```sql
SELECT id, line_id, route_version, recalc_status, recalculated_at, recalculate_reason,
       recalculate_count, pending_line_id, pending_time
  FROM xinfei_tms.disp_route_plan WHERE id = 9800000000300;

SELECT route_plan_id, route_version, old_line_id, new_line_id, old_distance, new_distance,
       old_estimated_time, new_estimated_time, reason, triggered_by, operator_id, create_time
  FROM xinfei_tms.disp_route_plan_version_history
 WHERE route_plan_id = 9800000000300 ORDER BY route_version;
```

期望：生效后 `line_id=322`、`route_version=2`、`recalc_status=2`、`recalculate_count=1`；历史表对应一行，`triggered_by=DISPATCHER`，`operator_id` 为确认人。

## 4. 管理端 SSE（可选）

生效瞬间管理端调度视图应收到 `route_updated` 帧。验证方式：浏览器登录管理端并保持排线页打开，另开终端确认一次建议，观察前端提示条/列表刷新。若收不到，先确认该环境是单实例部署（多实例下见 `README.md` 已知边界）。

## 5. 失败对照

| 现象 | 含义 | 处理 |
|---|---|---|
| 404 | 端点不存在 | 服务未用新包重启，或网关路由未更新 |
| `NOT_ASSIGNED` | 排线 status≠2 | 换已指派排线 |
| `NO_PLAN` | 排线不存在 | 查 id |
| `NO_CANDIDATE` | 同起终点无直达候选 | 起终点在 `base_transport_line` 无匹配 |
| `NOT_IMPROVED` | 新线路未达阈值 | 候选与基线差距不够 |
| `RATE_LIMITED` | 10 分钟内已重算 2 次 | 等窗口过去或清 Redis 频控键 |
| 历史表无记录 | outbox 未发出或被降级 | 看 dispatch 日志 `[路线变更] 事件发布失败` |

## 6. 收尾

- 还原第 0 步改动的排线。
- 生产库执行 `10_apply.sql` 与 `20_route_plan_version_history.sql`（顺序同上，执行前先跑幂等自检）。
