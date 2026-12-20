# 数据库设计

## 总体

| 项 | 值 |
| --- | --- |
| 数据库 | MySQL 8.4.13 |
| 库名 | `xinfei_tms`（单库多租户） |
| 表数 | **86 张**（2026-12-09 开发库实测；建表脚本未入库，待复核） |
| 字符集 | `utf8mb4` / `utf8mb4_0900_ai_ci` |
| 分库策略 | 起步单库，表前缀即未来垂直拆库的边界 |

## 域划分

| 前缀 | 域 | 归属服务 | 主要内容 |
| --- | --- | --- | --- |
| `sys_` | 系统与权限 | auth | 用户、角色、菜单、机构、岗位、租户、日志 |
| `dict_` | 公共字典 | auth | 全局字典与枚举 |
| `oms_` | 订单 | oms | 订单主表、货物明细、费用 |
| `work_` | 作业 | work | 运单、运输任务、车次、司机作业、取派件、签收 |
| `base_` | 基础数据 | base | 车辆、司机、线路、车队、车型、作业范围 |
| `disp_` | 调度 | dispatch | 调度批次、路径方案 |
| `iot_` | IoT 与轨迹 | netty / oms | 轨迹点、设备、告警 |
| `member_` | 会员 | user | 会员、地址簿 |

## 命名与约定

- 表名、字段名统一 `snake_case`
- 每张业务表带主键与创建/更新时间字段
- 逻辑删除统一用删除标记字段，不做物理删除（业务流水类除外）
- 金额使用 `decimal`，不用浮点
- 枚举落地为字典编码，中文名称走 `dict_` 或前端映射

> 具体字段定义、索引与外键关系，以 `docs/需求文档/45-数据库表结构设计_大模型专用.md` 与源码实体类为准。

## 如何拿到建表脚本

仓库**不包含**建表 SQL（`docs/sql/` 下只有数据导入脚本与行政区划 CSV）。可选途径：

```bash
# 1. 从已有库导出结构（推荐）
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

- `docs/需求文档/45-数据库表结构设计_大模型专用.md`：表结构详细设计
- `docs/需求文档/07-数据字典与枚举口径.md`：枚举与字典口径
- `docs/SQL脚本目录结构_20261213.md`：脚本组织方式
