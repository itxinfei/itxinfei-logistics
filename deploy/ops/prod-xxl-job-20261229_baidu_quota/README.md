# 生产变更包 · 百度配额监控任务注册（2026-12-29）

对应《TMS 深度调研与对标报告_20261229》修复计划批 1B.1（M1 收尾）。

## 背景（实测口径）

`itxinfei-logistics-dispatch` 的 `BaiduApiQuotaMonitorJob`（`@XxlJob("baiduApiQuotaMonitorJob")`）代码已在仓库，功能是：按日读 Redis `baidu:api:calls:yyyyMMdd` 计数，与动态配置 `baidu.map.daily-quota` 比较，达线后①给管理员推站内信、②写 Redis 闸 `baidu:api:quota-open` 让路线走直线降级。

dev 库（192.168.20.88）已有该任务（id=96、job_group=14、启用中），但**生产库未注册**，所以线上永远不会触发——这正是本包要补的缺口。仓库内没有对应注册脚本（dev 那条是人工建的）。

## 包含内容

| 文件 | 作用 |
|---|---|
| `10_apply.sql` | 在 `xxl_job.xxl_job_info` 登记 `baiduApiQuotaMonitorJob`（执行器组取 `xinfei-dispatch`），并按 §2 收口口径设 `executor_timeout=300`、`executor_fail_retry_count=1` |
| `20_verify.sql` | 回读任务行 + 校验 `baidu.map.daily-quota` / `baidu.map.quota.alert-percent` / `baidu.map.quota.alert-user-id` 三个动态配置是否已录 |
| `99_rollback.sql` | 删掉本包登记的任务行 |

全部语句幂等（先删同名 handler 再插），对象写全限定名，不依赖默认库；两库须在同一 MySQL 实例。

> 说明：`.sql` 被根 `.gitignore` 的 `*.sql` 规则排除（与既有 `prod-xxl-job-20261224` 只跟踪 `00_backup.sh`/`README.md` 一致），所以三个 SQL 文件只在本地磁盘、不入库；本 README 是唯一入库产物，变更时请连同 SQL 一起归档到内部文档。

## 频率取值理由

取 **每 30 分钟**（`0 0/30 * * * ?`），不是 dev 那条的每日 23:50：日配额要在当天用满前就告警并打开降级闸，一天只在 23:50 看一次等于漏掉整个白天的超额窗口。若嫌频繁可在 XXL-Job 控制台直接改 `schedule_conf`。

## 执行步骤（生产服务器上）

```bash
mysql -h127.0.0.1 -P3306 -uroot -p'生产库密码' --default-character-set=utf8mb4 < 10_apply.sql
mysql -h127.0.0.1 -P3306 -uroot -p'生产库密码' --default-character-set=utf8mb4 --table < 20_verify.sql
```

执行前建议先备份 `xxl_job.xxl_job_info`（参照 `../prod-xxl-job-20261224/00_backup.sh` 的写法）。异常时跑 `99_rollback.sql`。

## 验收标准

`20_verify.sql` 输出满足：任务行存在且 `trigger_status=1`、`executor_timeout>0`、`executor_fail_retry_count=1`、执行器组为 `xinfei-dispatch`；`missing_config_keys` 为 0（三个配置键齐全）。执行器在线、`XXL_JOB_ACCESS_TOKEN` 已配（同 `xxl_job_group.access_token`）后，手动触发一次应得到 `handle_code=200`。

## 配套动作（不在本包内，不做则只记录不告警）

`baidu.map.daily-quota`（账号中心实查的日配额）、`baidu.map.quota.alert-percent`（默认 80）、`baidu.map.quota.alert-user-id`（默认 1）需由运维在管理端「系统配置」里录入，仓库不硬编码真实配额。缺 `daily-quota` 时代码只记日志、不告警（刻意设计，避免把个人档配额当系统口径）。

## 已知遗留（本包不修，留待拍板）

降级闸 `baidu:api:quota-open` 的 TTL 固定 24 小时，跨过零点也不会自动恢复，可能在配额重置后仍让路线降级一整天。建议后续把过期时间改为「当日 24:00」或按日重置，属代码改动，本次只做注册。
