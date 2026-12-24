# 生产变更包 · XXL-Job / work_biz_seq（2026-12-24）

把本批 4 个变更合并成一份可重复执行的脚本，用于**生产库**人工执行。全部语句幂等，对象写全限定名，不依赖默认库。

## 包含内容

| 文件 | 作用 |
|---|---|
| `00_backup.sh` | 变更前备份 `xxl_job.xxl_job_info`/`xxl_job_group` 与 `xinfei_tms.work_biz_seq`（若已存在），带二次确认 |
| `10_apply_all.sql` | 主变更：§1 建 work_biz_seq、§2 timeout/重试收口、§3 启用证照提醒 + 补建 5 个 dispatch 任务、§4 按机构生成 dispatchTask |
| `20_verify.sql` | 回读校验：表/唯一键、任务参数、机构 cron 与业务配置一致性、执行器在线状态 |
| `99_rollback.sql` | 异常回滚：删掉本批任务、还原参数 |

## 执行步骤（在生产服务器上）

```bash
# 1) 备份（会要求输入 YES 确认是生产库）
MYSQL_PASS='生产库密码' bash 00_backup.sh

# 2) 执行变更
mysql -h127.0.0.1 -P3306 -uroot -p'生产库密码' --default-character-set=utf8mb4 < 10_apply_all.sql

# 3) 回读校验
mysql -h127.0.0.1 -P3306 -uroot -p'生产库密码' --default-character-set=utf8mb4 --table < 20_verify.sql
```

校验时对照：`work_biz_seq` 存在且 `uk_biz_type_date` 唯一键在；物流两组启用任务的 `executor_timeout>0`、`executor_fail_retry_count=1`；dispatch 组任务数 = 7 个固定 handler + N 条「机构智能调度-*」（N = `disp_schedule_job` 中 `status=1 AND deleted=0 AND bean_name='dispatchTask'` 的机构数）；第 4 节 `cron_match` 全为 1。

## 配套动作（不在本包内）

执行器要能真正收到触发，还需生产 `.env` 里有 `XXL_JOB_ACCESS_TOKEN`（与 `xxl_job_group.access_token` 同值），并重新部署 `itxinfei-logistics-base` / `itxinfei-logistics-dispatch` 两个容器，让 `XXL_JOB_EXECUTOR_IP`（宿主 IP）生效——否则 admin 回调不到执行器，任务只会一直失败。dev 环境（192.168.20.88）已按此验证：两执行器心跳在线、dispatch 任务触发 trigger_code=200/handle_code=200。

## 异常处理

```bash
mysql -h127.0.0.1 -P3306 -uroot -p'生产库密码' --default-character-set=utf8mb4 < 99_rollback.sql
```

注意：`work_biz_seq` 建表**不会**自动回滚（表可能被业务使用），需确认无数据后按文件末尾注释手动 DROP。
