# 快速开始

## 前置条件

| 依赖 | 版本要求 | 用途 |
| --- | --- | --- |
| JDK | 25（Temurin） | 后端编译运行 |
| Maven | 3.9+ | 多模块构建 |
| Node.js | **24.16.0**（管理端 `engines` 要求 ≥ 24.16.0） | 前端构建 |
| pnpm | 9+ | 管理端与移动端包管理 |
| Docker | 24+ | 起中间件 |
| MySQL | 8.4 | 业务库 |
| Redis | 8.x | 会话与缓存 |
| Nacos | 2.x / 3.x | 注册与配置中心 |
| RabbitMQ | 4.x | 消息总线 |

## 第一步：起中间件

```yaml
# docker-compose.middleware.yml
services:
  mysql:
    image: mysql:8.4.13
    environment:
      MYSQL_ROOT_PASSWORD: <改成你的密码>
    ports: ["3306:3306"]
    volumes: ["mysql-data:/var/lib/mysql"]

  redis:
    image: redis:8.10.3
    command: ["redis-server", "--requirepass", "<改成你的密码>"]
    ports: ["6379:6379"]

  nacos:
    image: nacos/nacos-server:v3.3.1
    environment:
      MODE: standalone
    ports: ["8848:8848", "9848:9848"]

  rabbitmq:
    image: rabbitmq:4.4.1-management
    ports: ["5672:5672", "15672:15672"]

volumes:
  mysql-data:
```

```bash
docker compose -f docker-compose.middleware.yml up -d
```

可选中间件（按需）：XXL-Job（分布式定时任务）、RustFS / MinIO（对象存储，默认 9000）、InfluxDB（时序指标）。

## 第二步：初始化数据库

::: tip 建表脚本已入库
截至 2026-12-21 复核，建表 SQL 已随仓库发布：根 `sql/` 下有 181 个 `.sql`，其中 54 个含 `CREATE TABLE`，并有 `00_create_database.sql` → `09_seed.sql` 的完整编号体系（按域分子目录，如 `sql/infra/`、`sql/auth/`、`sql/base/` 等）。目录组织见 `docs/SQL脚本目录结构_20261213.md`。`docs/sql/` 下是 16 个 `.py` 探针/修复脚本、1 个 CSV 与区划数据目录，不是建表脚本。
:::

按编号顺序执行：

```bash
mysql -h127.0.0.1 -uroot -p < sql/infra/00_create_database.sql
# 之后按 sql/ 各域目录的编号顺序执行建表与迁移脚本
```

库名默认 `xinfei_tms`（单库多租户）。

## 第三步：导入 Nacos 配置

各服务从 Nacos 拉取配置，需要导入：

- `application.yaml`（公共配置：数据源、Redis、RabbitMQ）
- 各服务的 `<服务名>.yaml`
- 分组通常为项目自定义（例如 `xinfei-tms`），以你导入时的分组为准

配置里需要改的项：

| 配置项 | 说明 |
| --- | --- |
| `spring.datasource.url` | 指向你的 MySQL |
| `spring.data.redis.host` / `password` | 指向你的 Redis |
| `spring.rabbitmq.host` | 指向你的 RabbitMQ |
| `nacos.discovery.server-addr` | 指向你的 Nacos |

## 第四步：编译后端

```bash
# 先装支撑库（common / service-api / service-state），其他模块依赖它们
mvn -pl itxinfei-logistics-common,itxinfei-logistics-service-api,itxinfei-logistics-service-state -am install -DskipTests

# 再打包业务服务
mvn -DskipTests package
```

## 第五步：按顺序启动

启动顺序不能乱，否则注册与配置拉取会失败：

```text
1. itxinfei-logistics-auth        :9000   认证中心
2. itxinfei-logistics-base        :8185   基础数据
3. itxinfei-logistics-oms         :8186   订单
4. itxinfei-logistics-work        :8187   作业
5. itxinfei-logistics-user        :8189   用户与会员
6. itxinfei-logistics-dispatch    :8190   智能调度
7. itxinfei-logistics-aggregation :8191   数据聚合
8. itxinfei-logistics-netty       :8192   轨迹接入
9. itxinfei-logistics-optimizer   :8193   智能配载
10. itxinfei-logistics-file-server :8195  附件服务
11. itxinfei-logistics-web-*      :8161~8164  BFF（manager / customer / driver / courier）
12. itxinfei-logistics-gateway    :8760   网关（最后起）
```

本地开发可以在 IDEA 里逐个 Run，也可以 `java -jar` 启动打好的 jar。

## 第六步：启动前端

```bash
cd itxinfei-logistics-admin-ui-vue3
pnpm install
pnpm dev
```

默认访问 `http://localhost:5173`，前端 API 基址需指向网关（`http://localhost:8760`）。

移动三端：

```bash
cd itxinfei-logistics-mobile
pnpm install
pnpm -F itxinfei-logistics-mobile-driver dev:h5
```

## 验证清单

| 检查项 | 期望 |
| --- | --- |
| Nacos 控制台服务列表 | 11 个业务服务 + 网关 8760（网关另计）已注册；其中 web BFF 内含 4 个端 |
| `GET http://localhost:8760/api/auth/anno/captcha?key=test` | 返回验证码图片 |
| 前端登录页 | 能拿到验证码并登录成功 |
| 登录后菜单 | 动态路由菜单正常渲染，不是空白 |

## 只想看界面（不需要后端）

管理端支持纯前端演示模式，用打包好的静态资源跑：

```bash
cd itxinfei-logistics-admin-ui-vue3
pnpm install
node node_modules/vite/bin/vite.js build --mode demo
node node_modules/vite/bin/vite.js preview --mode demo --port 4173
```

打开 `http://localhost:4173` 即可看界面，数据是演示数据。线上演示见 [官网演示入口](https://itxinfei.github.io/itxinfei-logistics/demo/admin/)。

## 常见问题

- **Nacos 起不来**：确认 8848 与 9848 都放通（3.x 需要 9848 gRPC 端口）
- **服务注册不上**：检查 `spring.cloud.nacos.discovery` 配置与命名空间是否一致
- **登录 401**：token 头名是 `token`，不是 `Authorization: Bearer`
- **前端 404**：API 基址要带网关前缀 `/api`，不是直连业务服务端口

更多见 [常见问题](/guide/faq)。
