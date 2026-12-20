# 部署

## 部署形态

| 形态 | 适用 | 说明 |
| --- | --- | --- |
| 微服务 | 生产、需要按域扩容 | 本仓库，11 个服务 + 4 个 BFF 端 |
| 单体 | 单机、低资源、演示 | 独立仓库 `itxinfei-logistics-monolith`，功能一致 |

## 一、中间件

生产建议独立部署 MySQL / Redis / Nacos / RabbitMQ，不要和业务容器抢资源。

| 中间件 | 端口 | 备注 |
| --- | --- | --- |
| MySQL | 3306 | 单库 `xinfei_tms`，建议开启 binlog 与慢日志 |
| Redis | 6379 | 设密码，禁用公网直连 |
| Nacos | 8848 / 9848 | 3.x 必须同时放通 9848（gRPC） |
| RabbitMQ | 5672 / 15672 | 管理台不要暴露公网 |
| XXL-Job | 调度端口 | 按需 |
| 对象存储 | 9000 | RustFS / MinIO，存 POD 照片 |

## 二、后端

### 打包

```bash
mvn -DskipTests clean package
```

产出各模块 `target/*-exec.jar`。

### Dockerfile 模板

```dockerfile
FROM eclipse-temurin:25-jre
WORKDIR /app
COPY app.jar /app/app.jar
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh","-c","java $JAVA_OPTS -jar /app/app.jar"]
```

### 启动顺序

```text
auth → base → oms → work → user → dispatch → aggregation → netty → optimizer → file-server → web-* → gateway
```

网关最后起，避免路由指向未注册的服务。

### 环境变量

| 变量 | 用途 |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | 激活环境（`prod` 等） |
| `NACOS_ADDR` | Nacos 地址 |
| `MYSQL_HOST` / `MYSQL_PASSWORD` | 数据源 |
| `REDIS_HOST` / `REDIS_PASSWORD` | 缓存 |
| `RABBITMQ_HOST` | 消息 |
| `JAVA_OPTS` | JVM 参数 |

密码不要写进镜像，用环境变量或配置中心注入。

## 三、前端

### 管理端

```bash
cd itxinfei-logistics-admin-ui-vue3
pnpm install
pnpm build          # 产物 dist/
```

nginx 反代示例：

```nginx
server {
    listen 80;
    server_name _;
    root /usr/share/nginx/html;
    index index.html;

    # SPA 路由回退
    location / {
        try_files $uri $uri/ /index.html;
    }

    # API 反代到网关
    location /prod-api/ {
        proxy_pass http://gateway:8760/api/;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    }

    # 附件
    location /files/ {
        proxy_pass http://file-server:8195/;
    }
}
```

前端 API 基址配 `/prod-api`，由 nginx 重写到网关的 `/api`。

### 移动三端

```bash
cd itxinfei-logistics-mobile
pnpm -F itxinfei-logistics-mobile-customer build:h5
pnpm -F itxinfei-logistics-mobile-courier build:h5
pnpm -F itxinfei-logistics-mobile-driver build:h5
```

产物是静态 H5，可直接挂 nginx 子路径，或后续打包成 App / 小程序。

## 四、健康检查

| 检查 | 期望 |
| --- | --- |
| Nacos 服务列表 | 全部服务在线，无 `DOWN` |
| `GET /api/auth/anno/captcha?key=health` | 200，返回图片 |
| 前端登录页 | 能取码、能登录 |
| 登录后菜单 | 动态菜单渲染正常 |

## 五、升级与回滚

- 镜像按版本号打 tag，**不要用 `latest` 覆盖**
- 升级前备份数据库
- 保留上一版镜像，回滚时直接切回旧 tag
- 配置变更走 Nacos 的话，回滚时同步回滚配置版本

## 六、AGPL 合规提醒

本项目默认 AGPL-3.0。**通过网络向用户提供服务**（包括 SaaS、私有化后对外运营）时，按协议第 13 条需要公开修改后的完整源码。

不想开源就走商业许可，条款见仓库 `LICENSE-COMMERCIAL.md` 与 `COMMERCIAL-FAQ.md`。

## 七、安全清单

- [ ] 数据库、Redis、RabbitMQ、Nacos 不对公网开放
- [ ] 所有默认密码已改
- [ ] Swagger 在生产关闭或加鉴权
- [ ] 网关开启限流
- [ ] 附件目录不可执行脚本
- [ ] 日志不落敏感信息（密码、token、身份证）
- [ ] 备份策略与恢复演练
- [ ] **数据库 dump 与任何 `.sql` 文件不提交进仓库**（`.gitignore` 已全局忽略 `*.sql`；确需入库的迁移脚本要逐条加白名单，且入库前先脱敏：去真实手机号、地址、账号、密钥）

最后一条不是形式要求。历史上本仓库曾误提交 73 MB 全库 dump 与多份建库脚本到公开分支和 tag，删除分支后 Git 对象仍能被按 commit hash 拉取，必须联系平台清理缓存才能彻底消除。含真实业务数据的 SQL 一旦公开，只能按数据泄露处置。
