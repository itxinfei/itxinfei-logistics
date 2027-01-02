# 心飞物流 TMS 中间件与数据库（本机参考资料——⚠️ 已被 .gitignore 排除出 git，非开源分发件）

本目录包含心飞物流 TMS 运行所需的全部**中间件配置**和**数据文件**，
供开源用户在新机器上用 Docker 快速还原完整运行环境。

> **导出时间**：2026-10-21
> **来源环境**：Ubuntu Server 24.04 / Docker 29.x
> **适用版本**：心飞物流 TMS 开源版

---

## 一、中间件版本清单

| 中间件 | 镜像版本 | 端口 | 用途 |
|---|---|---|---|
| MySQL | `mysql:8.4.13` | 3306 | 业务数据库（单库 `xinfei_tms`） |
| Redis | `redis:8.10.3（compose 实测）` | 6379 | 缓存 + 登录会话 |
| Nacos | `nacos/nacos-server:v3.3.1（compose 实测）` | 8848 / 9848 / 9849 | 注册中心 + 配置中心 |
| RabbitMQ | `rabbitmq:4.4.1-management（compose 实测）` | 5672 / 15672 | 消息队列 |
| XXL-Job | 3.5.0（端口 8086 实测；镜像由服务器中间件栈提供） | 8086 | 分布式任务调度（库在 MySQL `xxl_job`） |

> 执行器注册口径：应用侧 `xxl.job.executor.appname` 必须与 `xxl_job_group.app_name` 一致；
> 3.x 起 accessToken 为执行器维度，须与分组 `access_token` 同值（不一致会注册被拒、地址列表恒为空）；
> admin 跨 Docker 网回调要求执行器注册成宿主 IP（compose 里 `XXL_JOB_EXECUTOR_IP`），否则调度一直"回调超时"。
> 本仓两个执行器：`xinfei-base`（回调端口 9998）、`xinfei-dispatch`（8999）。

---

## 二、目录结构

```
中间件和数据库/
├── docker-compose.infra.yml    # 中间件编排文件（MySQL/Redis/Nacos/RabbitMQ）
├── .env.example                # 口令变量模板（开发环境默认 123456）
├── mysql-xinfei.cnf                      # MySQL 运行参数
├── rabbitmq-20-xinfei.conf     # RabbitMQ 内存/磁盘水位配置
├── README.md                    # 本文件
└── data/                       # 数据文件（※ 标记的未随仓库分发，见第三节）
    ├── mysql-all-databases.sql.gz   # MySQL 全库备份（xinfei_tms + xxl_job）  ※未分发
    ├── redis-data.tar.gz             # Redis 数据目录（AOF/RDB）             ※未分发
    ├── nacos-data.tar.gz             # Nacos Derby 配置库（快速还原用）      ※未分发
    ├── rabbitmq-defs.json            # RabbitMQ 拓扑定义（交换机/队列/绑定）  ※未分发
    └── nacos-configs/               # Nacos 配置文件（yaml，逐条导入用）
        ├── MANIFEST.txt             # 配置清单
        ├── itxinfei-logistics-gateway.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-auth.yaml.xinfei-tms.yaml
        ├── itxinfei-logistics-base.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-oms.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-work.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-dispatch.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-user.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-netty.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-optimizer.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-aggregation.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-file-server.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-web-manager.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-web-driver.yml.xinfei-tms.yaml
        ├── itxinfei-logistics-web-courier.yml.xinfei-tms.yaml
        └── itxinfei-logistics-web-customer.yml.xinfei-tms.yaml
```

---

## 三、数据文件说明

> ⚠️ **先说清楚：本节提到的 4 个备份文件都没有随仓库分发。**
>
> | 文件 | 状态 |
> |---|---|
> | `data/mysql-all-databases.sql.gz` | 未分发（`.gitignore`: `*.sql.gz`） |
> | `data/redis-data.tar.gz` | 未分发（`.gitignore`: `*.tar.gz`） |
> | `data/nacos-data.tar.gz` | 未分发（`.gitignore`: `*.tar.gz`） |
> | `data/rabbitmq-defs.json` | 未分发（`.gitignore`: `/docs/**/*.json`） |
>
> 原因：这 4 个是**运行环境的实数据导出**，含真实业务数据（手机号、地址、运单）与运行态口令，公开即泄露。
>
> **随仓库分发的只有 `data/nacos-configs/` 下的 15 个 yaml**，且口令已全部脱敏为 `${VAR}` 占位（2027-01-02 起连内联默认值一并去掉，缺变量直接报错，不再有弱口令兜底）；非凭据项保留 `${VAR:默认值}` 兜底。
>
> 需要备份数据时，请按下面各节给出的「导出方式」从**你自己的运行环境**生成对应文件，再放回 `data/`。

### 3.1 MySQL 全库备份

| 项目 | 值 |
|---|---|
| 文件 | `data/mysql-all-databases.sql.gz` |
| 体积 | ~8.4 MB |
| 内容 | `xinfei_tms` 库（基表 129 + 视图 13 = 142，含 1 张迁移记账表 `schema_migrations`）+ `xxl_job` 库（8 张表） |
| 导出方式 | `mysqldump --single-transaction --routines --triggers --events` |
| 字符集 | utf8mb4 / utf8mb4_0900_ai_ci |

**包含的数据**：
- 系统管理（用户/角色/菜单/权限/字典）
- 基础数据（车辆/司机/线路/车队/区划）
- 订单/运单/作业
- 智能调度
- 轨迹 IoT
- 演示种子数据

### 3.2 Redis 数据

| 项目 | 值 |
|---|---|
| 文件 | `data/redis-data.tar.gz` |
| 体积 | ~210 KB |
| 内容 | `/data/redis` 目录全量（AOF + RDB） |

> **注意**：Redis 是缓存，不导入也不影响系统运行（会自动重建）。
> 导入是为了恢复演示数据和登录会话。

### 3.3 Nacos 配置

两种还原方式，**二选一**：

**方式 A：yaml 文件逐条导入**（推荐，更灵活）
- 目录：`data/nacos-configs/`
- 15 个 yaml（dataId 统一为 `itxinfei-logistics-*`，group 统一为 `xinfei-tms`；2026-12-24 经 Nacos v3 OpenAPI 实读现网为 11 条，缺 4 个 web-* BFF 配置，本目录保留完整 15 条快照供新环境导入），命名空间：`xinfei`（ID 见下方说明）
- ⚠️ 历史包络：本目录文件名早期按旧代号 `xfwl-*` 导出（2026-10-21 快照），2026-12-24 已按现网 dataId 重命名，与 `MANIFEST.txt` 一致。

**方式 B：Derby 库直接还原**（快速）
- 文件：`data/nacos-data.tar.gz`
- 直接覆盖 `/data/nacos` 目录后重启 Nacos

**关键参数**：
```
命名空间名：xinfei
命名空间 ID：1cb93ce4-dc0e-4730-b759-d35fd7ed93c3
配置分组：xinfei-tms
```

### 3.4 RabbitMQ 拓扑

| 项目 | 值 |
|---|---|
| 文件 | `data/rabbitmq-defs.json` |
| 体积 | ~2.8 KB |
| 内容 | 交换机 / 队列 / 绑定定义 |

**交换机**：
- `xinfei.domain.event.exchange`（topic，领域事件）
- `xinfei.gps.exchange`（topic，GPS 轨迹）

**队列**（6 个持久队列）：
- `xinfei.domain.event.queue.order.confirmed`
- `xinfei.domain.event.queue.order.delivered`
- `xinfei.domain.event.queue.pickup.completed`
- `xinfei.oms.queue.order.delivered`
- `xinfei.gps.queue`
- `xinfei.domain.event.queue.dead.letter`（死信队列）

---

## 四、快速还原（3 步）

> 前提：已按 `docker-compose.infra.yml` 启动好中间件容器，且数据目录挂载在 `/data/` 下。
>
> ⚠️ 本节命令用到的 `mysql-all-databases.sql.gz`、`nacos-data.tar.gz`、`rabbitmq-defs.json` **都没有随仓库分发**，
> 需要先从你自己的环境导出（见第三节）。**克隆仓库后开箱即用的只有第 2 步的「方式 A：yaml 逐条导入」**，
> 所以新环境推荐走方式 A，第 1、3 步的备份文件按需自行生成。

### 第 1 步：导入 MySQL

```bash
cd docs/中间件和数据库/data/

# 解压并导入（自动建库建表 + 写入数据）
gunzip -c mysql-all-databases.sql.gz | docker exec -i mysql8 mysql -uroot -p123456

# 验证
docker exec mysql8 mysql -uroot -p123456 -e "SHOW DATABASES; USE xinfei_tms; SHOW TABLES;"
```

**预期结果**：
- `xinfei_tms` 库：基表 129 + 视图 13 = 142（2026-12-23 终核，与全量包 `sql/xinfei_tms_full_20261223.sql` 一致）
- `xxl_job` 库：8 张表

### 第 2 步：导入 Nacos 配置

```bash
# 方式 A：yaml 逐条导入（推荐）
# 先在 Nacos 控制台创建命名空间 xinfei，ID 设为 1cb93ce4-dc0e-4730-b759-d35fd7ed93c3
# 然后运行导入脚本（见部署文档）

# 方式 B：直接还原 Derby 库（快速）
tar xzf nacos-data.tar.gz -C /data
docker restart nacos
```

### 第 3 步：导入 RabbitMQ 拓扑

```bash
docker exec -i rabbitmq rabbitmqctl import_definitions - < rabbitmq-defs.json

# 验证
docker exec rabbitmq rabbitmqctl list_queues name messages
```

---

## 五、开发环境默认口令

> **仅用于开发/测试环境**，生产环境请务必修改！

| 服务 | 账号 | 口令 |
|---|---|---|
| MySQL | root | 123456 |
| Redis | - | 123456 |
| Nacos 控制台 | nacos | 123456 |
| Nacos 应用账号 | xinfei | 123456 |
| RabbitMQ 管理台 | xf | 123456（2026-12-24 实测：现网唯一管理员为 xf，非 xinfei） |
| XXL-Job 控制台 | admin | 123456 |
| 系统登录 | admin | 123456 |

---

## 六、完整部署指南

见同目录下的 `docs/Docker部署指南.md`，包含：
- Docker 安装
- 中间件启动
- 数据导入
- 应用启动
- 验证与排障
