# 数据库设计

## 总体

| 项 | 值 |
| --- | --- |
| 数据库 | MySQL 8.4.13 |
| 库名 | `xinfei_tms`（单库多租户） |
| 表数 | **126 张**（2026-12-22 运行库 `information_schema` 实测；dev 库 124 张业务表，缺 `terminal_route_snapshot`） |
| 其中业务/基础表 | 125 张 |
| 其中迁移记账表 | 1 张：`schema_migrations`（create-migration 工具用） |
| 备份/旧代号残留 | 0 张（8 张备份表 + 1 张旧代号残留表已于 2026-12-22 清理，备份见 `D:\MyCode\mysql_backup\cleanup_20261222\`） |
| 字符集 | `utf8mb4` / `utf8mb4_0900_ai_ci` |
| 分库策略 | 起步单库，表前缀即未来垂直拆库的边界 |

## 域划分

| 前缀 | 表数 | 域 | 归属服务 | 主要内容 |
| --- | --- | --- | --- | --- |
| `sys_` | 27 | 系统与权限 | auth | 用户、角色、菜单、机构、站点、租户、套餐、通知、操作日志 |
| `oms_` | 25 | 订单与结算 | oms | 订单、货物、费用、运单账单、发票、异常、理赔、结算 |
| `base_` | 21 | 基础数据 | base | 车辆、司机、承运商、线路、车队、车型、证照、维保、油耗 |
| `work_` | 15 | 作业 | work | 运输任务、司机作业、取派件、装卸计划、签收、状态流水、司机绩效 |
| `disp_` | 9 | 调度 | dispatch | 订单分类、线路缓存、调度批次与日志、调度异常 |
| `iot_` | 3 | IoT 与轨迹 | netty / oms | 实时位置、位置归档、告警记录 |
| `member_` | 2 | 会员 | user | 会员信息、地址簿 |
| `dict_` | 1 | 公共字典 | auth | 行政区划（`dict_area`，61 万行） |
| `attachment` | 1 | 附件元数据 | file-server | 上传文件记录 |
| `event_outbox` | 1 | 事件发件箱 | dispatch | 领域事件可靠投递 |
| 其他前缀 | 6 | 备份 / 遗留 / 迁移 | — | 见上表说明 |

`ems_`（4 张）与 `payment_order`、`customer_credit` 虽然是独立前缀，但实体定义在 `oms` 服务内，因此计入 `oms_` 域的归属服务。

## 命名与约定

- 表名、字段名统一 `snake_case`
- 每张业务表带主键与创建/更新时间字段
- 逻辑删除统一用删除标记字段，不做物理删除（业务流水类除外）
- 金额使用 `decimal`，不用浮点
- 枚举落地为字典编码，中文名称走 `dict_` 或前端映射

> 具体字段定义、索引与外键关系，以源码实体类（`src/main/java/**/entity/`）与建库脚本为准。原《45-数据库表结构设计》已于 2026-12-23 随史料清理删除。

## 如何拿到建表脚本

建库/建表/种子 SQL **不随开源仓库发布**——`.gitignore` 全局忽略 `*.sql`，`git ls-files 'sql/*'` 为空，clone 之后根目录不会出现 `sql/`。

开源仓库提供的是**表清单与域划分**（本页上文）、**表前缀约定**，以及 `src/main/java/**/entity/` 下的实体类定义，可据此推导表结构。需要完整的建库脚本、建表脚本与种子数据，请联系作者获取商业授权（见仓库 `LICENSE-COMMERCIAL.md`、`COMMERCIAL-FAQ.md`）。

如需从已有库补充导出表结构：

```bash
# 1. 从已有库导出结构
mysqldump -h127.0.0.1 -uroot -p --no-data --skip-comments \
  --set-gtid-purged=OFF xinfei_tms > xinfei_tms_schema.sql

# 2. 只导某几个域的表结构
mysqldump -h127.0.0.1 -uroot -p --no-data xinfei_tms \
  oms_order oms_order_item work_waybill > partial_schema.sql

# 3. 导出数据（注意脱敏：用户手机号、地址、真实运单）
mysqldump -h127.0.0.1 -uroot -p --single-transaction \
  --set-gtid-purged=OFF xinfei_tms > xinfei_tms_data.sql
```

::: warning 导出数据前必须脱敏
真实运单里的手机号、地址、客户名称、金额都属于个人信息与商业数据。发布到公开仓库或给外部使用时，务必先脱敏，不要直接 dump 生产库。
:::

## 多租户

- 租户字段落在业务表上，查询由框架统一拼接租户条件
- 系统表（`sys_user`、`sys_role`、`sys_menu`）按租户隔离，租户间数据默认互不可见
- 登录时以 `tenantCode` 定位租户，不是用独立的库或 schema 隔离

## 容量与性能

| 关注点 | 当前做法 |
| --- | --- |
| 大表（轨迹） | 按时间分区/归档，查询走聚合服务 |
| 报表查询 | `aggregation` 服务只读聚合，不压业务库主表 |
| 连接池 | Druid 1.2.28，Boot 4 专用 starter |
| 慢查询 | 开启慢日志，配合 Druid 监控页排查 |

## 相关文档

- `docs/需求文档/_archive/45-数据库表结构设计_大模型专用.md`：表结构详细设计（已归档）
- `docs/需求文档/07-数据字典与枚举口径.md`：枚举与字典口径
- `docs/SQL脚本目录结构_20261213.md`：脚本组织方式
