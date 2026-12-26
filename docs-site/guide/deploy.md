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
| Nacos | 8848 / 9848 / 9849 | 3.x 必须同时放通 9848 与 9849（gRPC） |
| RabbitMQ | 5672 / 15672 | 管理台不要暴露公网 |
| XXL-Job | 执行器 9998 / 8999 | base 执行器 :9998、dispatch 执行器 :8999；调度中心按需另部署 |
| 对象存储 | 默认 9000（可改） | MinIO（MinIO SDK 8.6.0，S3 协议）；endpoint 由 `MINIO_ENDPOINT` 指定。**与 auth 服务端口 9000 不是一回事**，对象存储地址按实际部署填。RustFS 属 S3 兼容备选，仓库未验证实装 |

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
# 按服务实际端口暴露：file-server 8195、网关 8760、base 8185、oms 8186 …
EXPOSE 8195
ENTRYPOINT ["sh","-c","java $JAVA_OPTS -jar /app/app.jar"]
```

> `EXPOSE` 按镜像所属服务填写，上例用文件服务 :8195 作示范。8080 是**单体版**（独立仓库 `itxinfei-logistics-monolith`）的进程端口，单体版已于 2026-12-16 移出本仓库，微服务镜像不要再沿用 8080。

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

### H5 容器与端口

生产部署用 4 个静态托管容器承载前端，合计 19 个容器（15 个应用 + 4 个 H5）：

| 容器 | 宿主端口 | 反代目标 | 产物 |
| --- | --- | --- | --- |
| `itxinfei-logistics-admin-h5` | 8081 | `web-manager:8161` | 管理端 Vue3 `dist/` |
| `itxinfei-logistics-driver-h5` | 8082 | `web-driver:8162` | uni-app 司机端 |
| `itxinfei-logistics-courier-h5` | 8083 | `web-courier:8163` | uni-app 快递员端 |
| `itxinfei-logistics-customer-h5` | 8084 | `web-customer:8164` | uni-app 客户端 |

容器内监听 80，nginx 托管静态产物并把 `/prod-api` 反代到网关 `/api`。真源 `deploy/apps/docker-compose.app.yml`。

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

## 八、官网与演示站发布

前面各节讲的是**应用部署**（后端服务、中间件、前端产物上自有服务器）。官网与各端演示站的发布是另一条链路，**不要混为一谈**：

| 站点 | 地址 | 触发 |
| --- | --- | --- |
| Cloudflare Pages（主） | `https://itxinfei-logistics.pages.dev/` | GHA 在 `docs/**` 变更时 `wrangler pages deploy docs` 直传 |
| GitHub Pages（镜像） | `https://itxinfei.github.io/itxinfei-logistics/` | push 到 GitHub `master`，读 `docs/` 整站 |

- 两条链路读的都是 `docs/`；**推 Gitee 不触发任何部署**，Gitee 仅作镜像。
- 产物在本地构建好并提交进 `docs/` 才会更新；只改 `src/` 不重新构建，两站都不会变。
- 一键发布用 `pwsh itxinfei-logistics-admin-ui-vue3/scripts/deploy-demo.ps1`（构建 + 同步 + 提交 + 双推）。

完整流程、Cloudflare 构建额度与回滚细节见仓库根目录 `PUBLISHING.md`（站点发布的唯一真源）；本文不重复其内容。
