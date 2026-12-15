# 心飞物流 TMS · Linux 部署手册

> 依据：2026-12-15 在 Debian 13（x86_64，5C9G，无 Docker，仅 sudo 权限）上把「最小验证部署」真实跑通的一次实践。
> 标注约定：**✅ 实测** = 本次真机执行并验证过；**📋 建议** = 按仓库配置/官方文档推导，本次未执行验证。
> 全程目录约定：软件在 `/opt/xinfei/`，运行时数据/日志/PID 在 `/tmp/xinfei-run/`（生产建议换成 `/var/lib/xinfei`、`/var/log/xinfei`）。

---

## 0. 两套部署模式

| 维度 | 最小验证部署（✅ 本次跑通） | 完整部署（📋 未整体验证） |
| --- | --- | --- |
| 进程数 | 7 个后端 + 管理端 | 15 个后端（含 4 个 BFF）+ 管理端 + 移动三端 H5 + 报表引擎 |
| 中间件 | MySQL、Redis、Nacos | + RabbitMQ、XXL-Job、MinIO |
| 可演示能力 | 登录、菜单权限、看板统计、承运商/基础数据、消息模板、订单查询 | 全链路：下单→调度→签收→轨迹→附件→对账→报表 |
| 不可用 | 附件上传、轨迹接入、智能配载、聚合看板、结算事件、定时任务、3 个移动端 BFF | — |
| 内存估算 | 约 4.5G（7×768M 上限 + Nacos 512M + MySQL/Redis） | 约 9~12G（建议 16G 起） |
| 适用 | 首次验收、联调、演示、CI 冒烟 | 客户环境/预生产 |

模式切换的差异全部落在「多起几个 jar + 多起三个中间件 + 打开对应用户端入口」，**代码与构建命令完全一致**。

---

## 1. 前置环境

### 1.1 版本口径（✅ 本机实测版本，可直接对齐）

| 组件 | 本次版本 | 仓库口径 / 约束 | 说明 |
| --- | --- | --- | --- |
| JDK | Temurin **25.0.5.1+2 (LTS)** | `pom.xml:41` `java.version=25`，enforcer `[25,)`（`pom.xml:342-344`） | 低于 25 会在 `validate` 阶段直接失败；`CONTRIBUTING.md:9` 写的 JDK 21 是旧口径，以 pom 为准 |
| Maven | **3.9.16** | `pom.xml:339-341`，仓库无 `mvnw` | 只能用系统 Maven |
| Node | **24.16.0** | `.nvmrc:1`、admin-ui 与 mobile 的 `engines` | 低于要求 pnpm 只告警，但 uni-app/Vite 8 可能编译异常 |
| pnpm | **10.12.4** | `admin-ui/package.json` `preinstall: only-allow pnpm` | 用 npm/yarn 会被拦 |
| MySQL | **8.4.6** | `deploy/middleware/docker-compose.infra.yml` 用 8.4.13；排序规则必须 `utf8mb4_0900_ai_ci` | 8.0 也可以；8.4 是本次实测版本 |
| Redis | **8.0.2** | 仓库口径 `redis:8.10.3` | Debian 13 源里只有 8.0.2；sid 的 8.12.2 要求 `GLIBC_2.43`，Debian 13（2.41）起不来，**不要用** |
| Nacos | **3.3.1 standalone** | `deploy/middleware/docker-compose.infra.yml` v3.3.1 | 3.x 强制要求 JWT secret key，见 §3.3 |
| RabbitMQ | 4.4.1（本轮未装） | `rabbitmq:4.4.1-management` | 完整模式必需，见 §10.1 |
| XXL-Job | 3.5.0（本轮未装） | `dispatch/.../application.yml:176` 端口 8086，context path `/` | dump 里没有 `xxl_job_*` 表，需另建库，见 §10.2 |

### 1.2 目录约定（✅ 本次实际使用）

```
/opt/xinfei/
├── jdk/                 # JAVA_HOME
├── maven/               # MAVEN_HOME
├── node/                # node -v => v24.16.0（含 npm/npx）
├── mysql/               # basedir（含 bin/、share/、usr/lib/ 里补的依赖库）
├── redis/usr/bin/       # redis-server / redis-cli（deb 解包，不装系统包）
└── nacos/               # bin/ conf/ target/ logs/ data/

/tmp/xinfei-run/
├── dl/                  # 安装包缓存
├── logs/                # 每个进程一份 <name>.log
├── pids/                # 每个进程一份 <name>.pid
├── data/mysql/          # MySQL datadir
├── data/redis/          # Redis dir
├── m2repository/        # 本地 Maven 仓库（与 ~/.m2 隔离）
├── env.sh               # 统一环境变量
├── settings.xml         # Maven 私有 settings（含出网代理）
├── start.sh             # 单服务启动脚本（§5.2）
└── publish-nacos-configs.py   # 11 份 dataId 发布（§3.4）
```

### 1.3 安装 JDK 25（✅ 实测）

```bash
sudo mkdir -p /opt/xinfei && sudo chown -R "$USER":"$USER" /opt/xinfei
mkdir -p /tmp/xinfei-run/dl && cd /tmp/xinfei-run/dl
# Temurin 官方 tar；如公司网络有代理，给 curl 加 -x http://proxy:port
curl -sSL -o jdk25.tar.gz https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz
mkdir -p /opt/xinfei/jdk && tar -xzf jdk25.tar.gz -C /opt/xinfei/jdk --strip-components=1
/opt/xinfei/jdk/bin/java -version    # 期望：openjdk version "25.0.5.1"
```

### 1.4 安装 Maven（✅ 实测，含一个坑）

```bash
cd /tmp/xinfei-run/dl
# 坑：archive.apache.org 极慢（本次 2 分钟只下了 1MB），用 Maven Central 的 CDN
curl -sSL -o maven.tar.gz https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.tar.gz
mkdir -p /opt/xinfei/maven && tar -xzf maven.tar.gz -C /opt/xinfei/maven --strip-components=1
JAVA_HOME=/opt/xinfei/jdk /opt/xinfei/maven/bin/mvn -v
```

### 1.5 安装 Node 24.16.0 + pnpm（✅ 实测）

```bash
cd /tmp/xinfei-run/dl
curl -sSL -o node24.tar.xz https://nodejs.org/dist/v24.16.0/node-v24.16.0-linux-x64.tar.xz
mkdir -p /opt/xinfei/node && tar -xJf node24.tar.xz -C /opt/xinfei/node --strip-components=1
export PATH=/opt/xinfei/node/bin:$PATH
node -v          # v24.16.0
npm i -g pnpm@10.12.4 && pnpm -v
```

### 1.6 安装 MySQL 8.4（✅ 实测，本机进程方式，不用 root 安装）

> 关键点：官方 **minimal tar** 缺 `libaio.so.1`、`libncurses.so.6` 两个运行库；Debian 13 里 `libncurses.so.6` 只随 `libncursesw6` 提供，`libaio.so.1` 要从 Debian 12（bookworm）的 `libaio1` 取。

```bash
cd /tmp/xinfei-run/dl
curl -sSL -o mysql.tar.xz https://cdn.mysql.com/archives/mysql-8.4/mysql-8.4.6-linux-glibc2.28-x86_64-minimal.tar.xz
mkdir -p /opt/xinfei/mysql && tar -xJf mysql.tar.xz -C /opt/xinfei/mysql --strip-components=1

# 1) libaio（bookworm 包，提供 libaio.so.1）
curl -4 -sSLO http://deb.debian.org/debian/pool/main/liba/libaio/libaio1_0.3.113-4_amd64.deb
dpkg-deb -x libaio1_0.3.113-4_amd64.deb /opt/xinfei/mysql
# 2) ncurses/tinfo（客户端 mysql 命令用；libncursesw6 内含 libncurses.so.6）
curl -4 -sSLO "http://deb.debian.org/debian/pool/main/n/ncurses/libncursesw6_6.5+20250216-2_amd64.deb"
curl -4 -sSLO "http://deb.debian.org/debian/pool/main/n/ncurses/libtinfo6_6.5+20250216-2_amd64.deb"
dpkg-deb -x libncursesw6_6.5+20250216-2_amd64.deb /opt/xinfei/mysql
dpkg-deb -x libtinfo6_6.5+20250216-2_amd64.deb   /opt/xinfei/mysql

export LD_LIBRARY_PATH=/opt/xinfei/mysql/usr/lib/x86_64-linux-gnu
ldd /opt/xinfei/mysql/bin/mysqld | grep "not found" || echo LIBS_OK

# 3) 初始化 datadir（--initialize-insecure 先给空口令，下一步再设）
mkdir -p /tmp/xinfei-run/data/mysql /tmp/xinfei-run/logs
/opt/xinfei/mysql/bin/mysqld --initialize-insecure \
  --basedir=/opt/xinfei/mysql --datadir=/tmp/xinfei-run/data/mysql --user="$USER" \
  --log-error=/tmp/xinfei-run/logs/mysql-init.log

# 4) 启动（setsid 脱离当前 shell，进程不会被会话回收）
setsid -f /opt/xinfei/mysql/bin/mysqld \
  --basedir=/opt/xinfei/mysql --datadir=/tmp/xinfei-run/data/mysql \
  --port=3306 --bind-address=0.0.0.0 --mysqlx=0 \
  --socket=/tmp/xinfei-run/mysql.sock --pid-file=/tmp/xinfei-run/pids/mysql.pid \
  --log-error=/tmp/xinfei-run/logs/mysql.log \
  --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci

# 5) 设口令 + 放开 127.0.0.1 TCP 登录
M=/opt/xinfei/mysql/bin/mysql
$M -S /tmp/xinfei-run/mysql.sock -u root --skip-password -e "
ALTER USER 'root'@'localhost' IDENTIFIED BY '123456';
CREATE USER IF NOT EXISTS 'root'@'%' IDENTIFIED BY '123456';
GRANT ALL PRIVILEGES ON *.* TO 'root'@'%' WITH GRANT OPTION; FLUSH PRIVILEGES;"
$M -h 127.0.0.1 -u root -p123456 -e "select version(), @@collation_server;"
```

> 生产建议：改用 systemd + 专用 `mysql` 用户 + `mysql_secure_installation` 级别的口令策略，见 §7.2。

### 1.7 安装 Redis（✅ 实测：解包 deb，不污染系统）

```bash
cd /tmp/xinfei-run/dl
curl -4 -sSLO "http://deb.debian.org/debian/pool/main/r/redis/redis-server_8.0.2-3+deb13u3_amd64.deb"
curl -4 -sSLO "http://deb.debian.org/debian/pool/main/r/redis/redis-tools_8.0.2-3+deb13u3_amd64.deb"
curl -4 -sSLO "http://deb.debian.org/debian/pool/main/libl/liblzf/liblzf1_3.6-4+b4_amd64.deb"
for f in redis-server_*.deb redis-tools_*.deb liblzf1_*.deb; do dpkg-deb -x "$f" /opt/xinfei/redis; done
export LD_LIBRARY_PATH=/opt/xinfei/redis/usr/lib/x86_64-linux-gnu   # liblzf.so.1 在这里

mkdir -p /tmp/xinfei-run/data/redis
setsid -f /opt/xinfei/redis/usr/bin/redis-server --port 6379 --bind 0.0.0.0 \
  --requirepass 123456 --dir /tmp/xinfei-run/data/redis \
  --logfile /tmp/xinfei-run/logs/redis.log --save "" --appendonly no
/opt/xinfei/redis/usr/bin/redis-cli -a 123456 ping    # PONG
```

> `liblzf.so.1` 缺失会报 `error while loading shared libraries`，必须带 `LD_LIBRARY_PATH` 启动。

### 1.8 安装 Nacos 3.3.1（✅ 实测，见 §3.3 的必改项）

```bash
cd /tmp/xinfei-run/dl
curl -sSL -o nacos.zip https://github.com/alibaba/nacos/releases/download/3.3.1/nacos-server-3.3.1.zip
unzip -q nacos.zip -d /tmp/xinfei-run/dl/nacos-x
mkdir -p /opt/xinfei/nacos && cp -r /tmp/xinfei-run/dl/nacos-x/nacos/. /opt/xinfei/nacos/
# 先按 §3.3 配置 conf/application.properties，再启动：
setsid -f bash -c 'cd /opt/xinfei/nacos && JAVA_HOME=/opt/xinfei/jdk nohup bash bin/startup.sh -m standalone \
  > /tmp/xinfei-run/logs/nacos-start.log 2>&1'
sleep 40; ss -lntp | grep -E ':8848|:9848|:8080'
```

### 1.9 统一环境变量 `/tmp/xinfei-run/env.sh`（✅ 实测）

```bash
cat > /tmp/xinfei-run/env.sh <<'EOF'
export JAVA_HOME=/opt/xinfei/jdk
export MAVEN_HOME=/opt/xinfei/maven
export NODE_HOME=/opt/xinfei/node
export MYSQL_HOME=/opt/xinfei/mysql
export REDIS_HOME=/opt/xinfei/redis/usr
export NACOS_HOME=/opt/xinfei/nacos
export PATH=$JAVA_HOME/bin:$MAVEN_HOME/bin:$NODE_HOME/bin:$MYSQL_HOME/bin:$REDIS_HOME/bin:$PATH
export LD_LIBRARY_PATH=$REDIS_HOME/lib/x86_64-linux-gnu:$MYSQL_HOME/usr/lib/x86_64-linux-gnu:$LD_LIBRARY_PATH
export PROJECT_DIR=/workspace/itxinfei-logistics-0yoe3ypz     # 换成实际仓库路径
export MYSQL_HOST=127.0.0.1 MYSQL_PORT=3306 MYSQL_USERNAME=root MYSQL_PASSWORD=123456
export REDIS_HOST=127.0.0.1 REDIS_PORT=6379 REDIS_DATABASE=0 REDIS_PASSWORD=123456
export NACOS_ADDR=127.0.0.1:8848 NACOS_SERVER_ADDR=127.0.0.1:8848
export NACOS_USERNAME= NACOS_PASSWORD=      # Nacos 关鉴权时置空，见 §3.3
EOF
source /tmp/xinfei-run/env.sh
```

> 变量名不统一是仓库现状：**auth 读 `NACOS_ADDR`**，其余模块读 `NACOS_SERVER_ADDR`，两个都要导。

---

## 2. 数据初始化

### 2.1 建库 + 导 dump（✅ 实测）

```bash
source /tmp/xinfei-run/env.sh
$MYSQL_HOME/bin/mysql -h 127.0.0.1 -u root -p123456 -e "
CREATE DATABASE IF NOT EXISTS xinfei_tms
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
# dump 里没有 CREATE DATABASE / USE，必须显式指定库名
$MYSQL_HOME/bin/mysql -h 127.0.0.1 -u root -p123456 xinfei_tms \
  < $PROJECT_DIR/deploy/xinfei_tms_full_dump_20261213.sql
```

| 校验点 | 期望值（✅ 本次实测） | SQL |
| --- | --- | --- |
| 表数量 | **94** | `select count(*) from information_schema.tables where table_schema='xinfei_tms';` |
| 区划数据 | **665552** | `select count(*) from dict_area;` |
| 租户 | `1 xinfei 心飞物流总公司` | `select id,code,name from sys_tenant;`（字段是 `code`/`name`，不是 `tenant_code`） |
| 账号 | **29** | `select count(*) from sys_user;` |
| 管理员 | `admin` / `123456` | 口令为 BCrypt，✅ 实测可登录 |

dump 特性（✅ 实测）：73.6MB、无视图/触发器/存储过程/`DEFINER`，普通账号即可导入；24 张表只有结构无数据（含 `sys_role_resource`、`oms_order_fee`、`base_carrier*` 等）。

### 2.2 ⚠️ 已知结构漂移：`oms_freight_bill` 缺 6 列（✅ 本次实测发现）

现象：管理端「账单」页 500，oms 日志

```
java.sql.SQLSyntaxErrorException: Unknown column 'void_by' in 'field list'
### SQL: SELECT id, bill_no, ..., void_by, void_time, void_reason, dispute_reason, diff_reason, diff_note, ...
```

dump 中该表实际列：`id, tenant_id, bill_no, customer_id, period_start, period_end, order_count, total_amount, status, remark, create_by, create_time, update_by, update_time, deleted`。
实体 `itxinfei-logistics-oms/src/main/java/com/itxinfei/logistics/entity/FreightBill.java:92-107` 期望 6 个额外字段。

迁移 SQL（字段类型按实体 `Long / LocalDateTime / String` 推导，📋 未在本次实例执行，建议先在测试库跑）：

```sql
ALTER TABLE xinfei_tms.oms_freight_bill
  ADD COLUMN void_by        BIGINT       NULL COMMENT '作废人'          AFTER status,
  ADD COLUMN void_time      DATETIME     NULL COMMENT '作废时间'        AFTER void_by,
  ADD COLUMN void_reason    VARCHAR(255) NULL COMMENT '作废原因'        AFTER void_time,
  ADD COLUMN dispute_reason VARCHAR(255) NULL COMMENT '争议原因'        AFTER void_reason,
  ADD COLUMN diff_reason    VARCHAR(255) NULL COMMENT '差异原因'        AFTER dispute_reason,
  ADD COLUMN diff_note      VARCHAR(500) NULL COMMENT '差异说明'        AFTER diff_reason;
```

> 同类「dump 落后于实体」的问题可能不止这一张表，上线前建议用 `mvn -pl itxinfei-logistics-oms test` 里的 Mapper 冒烟或 `mybatis-plus` 的 `select *` 逐表探活，📋 未做全量扫描。

### 2.3 `xxl_job_*` 表缺失（✅ 实测：dump 中 0 张）

完整模式起 XXL-Job 需要独立库（不要塞进 `xinfei_tms`）：

```bash
# 📋 未验证：脚本来自 xxl-job 官方仓库 xxl-job/doc/db/tables_xxl_job.sql
$MYSQL_HOME/bin/mysql -h 127.0.0.1 -u root -p123456 -e "
CREATE DATABASE IF NOT EXISTS xxl_job DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
$MYSQL_HOME/bin/mysql -h 127.0.0.1 -u root -p123456 xxl_job < tables_xxl_job.sql
```

最小模式可完全跳过，代价是：`dispatch`/`base` 的执行器每 30s 打一条 `http://127.0.0.1:8086/api/registry` 连接失败日志（无害）。

---

## 3. Nacos

### 3.1 命名约定（✅ 实测，全仓硬编码 30 处，只能对齐不能改）

| 项 | 值 | 出处 |
| --- | --- | --- |
| namespace | `1cb93ce4-dc0e-4730-b759-d35fd7ed93c3` | 各模块 `application.yml` `spring.cloud.nacos.*.namespace` |
| group | `xinfei-tms` | 同上 |
| dataId | `itxinfei-logistics-{gateway,base,user,oms,work,dispatch,aggregation,netty,file-server,optimizer}.yml` + `itxinfei-logistics-auth.yaml` | `deploy/ci/nacos-config-check.py:32-44`（⚠️ auth 是 `.yaml`，其余 `.yml`） |
| 导入方式 | `optional:nacos:...` | 缺配置不阻断启动，但会静默用本地 yml 默认值 |

### 3.2 建 namespace（✅ 实测，v3 管理 API）

```bash
NS=1cb93ce4-dc0e-4730-b759-d35fd7ed93c3
curl -sS -X POST "http://127.0.0.1:8848/nacos/v3/admin/core/namespace" \
  -d "namespaceId=$NS" -d "namespaceName=xinfei-tms" -d "namespaceDesc=Xinfei TMS"
curl -sS "http://127.0.0.1:8848/nacos/v3/admin/core/namespace/list"
```

> 3.x 的 v1 接口（`/nacos/v1/cs/configs`、`/nacos/v1/ns/service/list`）已下线，返回 404/501；一律用 `/nacos/v3/admin/**`。

### 3.3 3.3.1 鉴权口径（✅ 实测，这是本次最大的坑）

现象：不改配置直接 `startup.sh` 会**交互式卡住**，反复打印

```
`nacos.plugin.auth.nacos.token.secret.key` is missing, please set with Base64 string:
```

原因：3.x 强制要求 JWT 密钥，且 `startup.sh:262` 会做兼容性检查与提示。

改 `/opt/xinfei/nacos/conf/application.properties`：

```properties
# 必填：原串 ≥32 字节做 Base64（下面这条用 python 现场生成，勿照抄）
nacos.plugin.auth.nacos.token.secret.key=<BASE64>
# 本次取舍：本地/内网验证环境关闭鉴权，服务端 NACOS_USERNAME 置空即可匿名注册
nacos.core.auth.enabled=false
nacos.core.auth.admin.enabled=false
nacos.core.auth.console.enabled=false
```

```bash
KEY=$(python3 -c "import base64,os;print(base64.b64encode(os.urandom(48)).decode())")
sed -i "s|^nacos.plugin.auth.nacos.token.secret.key=$|nacos.plugin.auth.nacos.token.secret.key=${KEY}|" \
  /opt/xinfei/nacos/conf/application.properties
```

| 取舍 | 关闭鉴权（本次） | 开启鉴权（生产必选，📋 未验证） |
| --- | --- | --- |
| 服务端 | 上表三个 `false` | 三个 `true` + 设 `identity.key/value` + 控制台改 admin 口令 |
| 客户端 | `NACOS_USERNAME=`、`NACOS_PASSWORD=`（空，避免走已变更的 login 接口） | 导 `NACOS_USERNAME`/`NACOS_PASSWORD`，并改 yml 默认值 `nacos/123456` |
| 控制台 | http://IP:8080 匿名可进 | 需登录 |
| 风险 | 任何能连 8848/8080 的人可读写配置 | 需配套 ACL |

### 3.4 发布 11 份 dataId（✅ 实测，脚本化）

原则：**Nacos 侧内容 = 模块 `application.yml` 去掉 `spring.config` 段**（与 `deploy/ci/nacos-config-check.py:63-76` 同口径）。`spring.config` 必须删，否则本地再导入会 `ConverterNotFoundException`。

```python
# /tmp/xinfei-run/publish-nacos-configs.py（完整脚本，✅ 本次执行 11/11 成功）
import os, sys, urllib.parse, urllib.request
BASE='http://127.0.0.1:8848/nacos'; NS='1cb93ce4-dc0e-4730-b759-d35fd7ed93c3'; GROUP='xinfei-tms'
ROOT=os.environ.get('PROJECT_DIR','/workspace/itxinfei-logistics-0yoe3ypz')
SERVICES=[('gateway','itxinfei-logistics-gateway','yml'),('base','itxinfei-logistics-base','yml'),
 ('user','itxinfei-logistics-user','yml'),('oms','itxinfei-logistics-oms','yml'),
 ('work','itxinfei-logistics-work','yml'),('dispatch','itxinfei-logistics-dispatch','yml'),
 ('aggregation','itxinfei-logistics-aggregation','yml'),('netty','itxinfei-logistics-netty','yml'),
 ('file-server','itxinfei-logistics-file-server','yml'),('optimizer','itxinfei-logistics-optimizer','yml'),
 ('auth','itxinfei-logistics-auth','yaml')]

def strip_import(text):
    out, skip = [], False
    for line in text.splitlines():
        if line.rstrip() == '  config:': skip = True; continue
        if skip:
            if line.strip() == '' or (len(line) - len(line.lstrip())) >= 4: continue
            skip = False
        out.append(line)
    return '\n'.join(out)

for svc, module, ext in SERVICES:
    data_id = f'itxinfei-logistics-{svc}.{ext}'
    with open(os.path.join(ROOT, module, 'src/main/resources/application.yml'), encoding='utf-8') as fh:
        content = strip_import(fh.read())
    body = urllib.parse.urlencode({'dataId': data_id, 'groupName': GROUP, 'namespaceId': NS,
                                   'type': 'yaml', 'content': content}).encode()
    r = urllib.request.urlopen(urllib.request.Request(f'{BASE}/v3/admin/cs/config', data=body, method='POST'), timeout=15)
    print(data_id, r.read().decode()[:40])
```

回读校验：

```bash
curl -sS "http://127.0.0.1:8848/nacos/v3/admin/cs/config?dataId=itxinfei-logistics-gateway.yml&groupName=xinfei-tms&namespaceId=1cb93ce4-dc0e-4730-b759-d35fd7ed93c3" | head -c 200
# 仓库自带比对工具（需 PyYAML）
NACOS_BASE=http://127.0.0.1:8848/nacos python3 deploy/ci/nacos-config-check.py
```

> 注意：这样发布后，配置里的 `${MYSQL_HOST:192.168.20.88}` 仍由**运行时环境变量**解析，所以 §1.9 的变量必须注入到每个进程（或改成 `--spring.datasource.url=...` 命令行参数）。

---

## 4. 构建

### 4.1 Maven 出网（✅ 实测：必须配置，否则构建直接失败）

现象：`Non-resolvable parent POM ... Connect to maven.aliyun.com:443 ... Connect timed out`。
原因有三层，逐层解决：

1. 平台预置了 `MAVEN_ARGS=-gs /etc/trae-bot/.../maven-settings.xml`（指向内网/不可达镜像）→ `unset MAVEN_ARGS`；
2. JVM 不走 `http_proxy` 环境变量 → settings.xml 里配 `<proxies>`（Maven Resolver 只认 settings）；
3. 公网 Maven Central 单流约 2.7MB/s，Aliyun 约 24MB/s → 用 Aliyun 做镜像。

```xml
<!-- /tmp/xinfei-run/settings.xml（✅ 本次实际使用） -->
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">
  <localRepository>/tmp/xinfei-run/m2repository</localRepository>
  <proxies>
    <proxy>
      <id>sandbox-http-proxy</id><active>true</active><protocol>http</protocol>
      <host>127.0.0.1</host><port>18080</port>
      <nonProxyHosts>localhost|127.0.0.1</nonProxyHosts>
    </proxy>
  </proxies>
  <mirrors>
    <mirror><id>aliyun-public</id><mirrorOf>*</mirrorOf>
      <url>https://maven.aliyun.com/repository/public</url></mirror>
  </mirrors>
</settings>
```

> 无代理的服务器：删掉 `<proxies>` 整段即可；`localRepository` 建议改到 `/opt/xinfei/m2`。

### 4.2 模块顺序与最小构建集（✅ 实测，1 分 42 秒完成）

```bash
cd $PROJECT_DIR
unset MAVEN_ARGS
source /tmp/xinfei-run/env.sh
export MAVEN_OPTS="-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=18080 \
  -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=18080 \
  -Dhttp.nonProxyHosts=localhost|127.0.0.1 -Dhttps.nonProxyHosts=localhost|127.0.0.1 -Xmx2g"

mvn -B -s /tmp/xinfei-run/settings.xml -DskipTests \
  -pl itxinfei-logistics-auth,itxinfei-logistics-base,itxinfei-logistics-oms,itxinfei-logistics-work,\
itxinfei-logistics-dispatch,itxinfei-logistics-web/itxinfei-logistics-web-manager,itxinfei-logistics-gateway \
  -am install
```

完整模式加进 `-pl` 列表：`itxinfei-logistics-user`、`itxinfei-logistics-aggregation`、`itxinfei-logistics-netty`、`itxinfei-logistics-optimizer`、`itxinfei-logistics-file-server`、`itxinfei-logistics-web/itxinfei-logistics-web-driver`、`...-web-courier`、`...-web-customer`（📋 未整体验证）。

产物与命名（✅ 实测）：

```
itxinfei-logistics-<模块>/target/itxinfei-logistics-<模块>-1.0.0-exec.jar   # 运行这个
itxinfei-logistics-<模块>/target/itxinfei-logistics-<模块>-1.0.0.jar        # 库包，勿运行
```

### 4.3 ⚠️ 已知构建/依赖缺陷：oms 缺 loadbalancer（✅ 本次实测修复）

现象：oms 启动即失败

```
No Feign Client for loadBalancing defined. Did you forget to include spring-cloud-starter-loadbalancer?
  ← NotifyFeign (service-auth-api) → claimOverdueEscalationServiceImpl
```

原因：`itxinfei-logistics-oms` 用了 `service-auth-api` 里的 `NotifyFeign`，但 pom 未声明 `spring-cloud-starter-loadbalancer`（work/dispatch 都有）。补法（本次唯一一处仓库改动，未提交）：

```xml
<!-- itxinfei-logistics-oms/pom.xml，与 work/dispatch 对齐 -->
<dependency>
  <groupId>org.springframework.cloud</groupId>
  <artifactId>spring-cloud-starter-loadbalancer</artifactId>
</dependency>
```

> 若无权限改仓库，唯一替代是用 `-cp` 追加 jar（fat jar 不适用），实际仍建议按上面补 pom 并走 MR。

---

## 5. 启动

### 5.1 端口总表（✅ 实测；⚠️ 为本机被占用/需覆盖项）

| 服务 | 端口 | 备注 |
| --- | --- | --- |
| gateway | 8760 | 前端唯一入口 |
| auth | 9000 → **19000** ⚠️ | 本机 9000 被平台进程占用，覆盖后 Nacos 自动注册新端口，网关 `lb://` 无需改 |
| base | 8185（+XXL 执行器 9998） | |
| oms | 8186 | |
| work | 8187 | |
| dispatch | 8190（+XXL 执行器 8999） | |
| web-manager | 8161 | 管理端 BFF |
| user / aggregation / netty / optimizer / file-server | 8189 / 8191 / 8192+8194 / 8193 / 8195 | 完整模式 |
| web-driver / courier / customer | 8162 / 8163 / 8164 | 完整模式 |
| 管理端 dev | 5173 | 生产由 Nginx 80/443 承载 |
| MySQL / Redis / Nacos | 3306 / 6379 / 8848(+9848, 8080) | |

### 5.2 `start.sh`（✅ 实测，本次全部服务都用它拉起）

```bash
#!/bin/bash
# 用法：start.sh <服务短名> <jar 相对/绝对路径> [端口覆盖]
set -u
NAME=$1; JAR=$2
PORT_ARG=""; [ $# -ge 3 ] && PORT_ARG="--server.port=$3"

export JAVA_HOME=/opt/xinfei/jdk
export PATH=$JAVA_HOME/bin:$PATH
export MYSQL_HOST=127.0.0.1 MYSQL_PORT=3306 MYSQL_USERNAME=root MYSQL_PASSWORD=123456
export REDIS_HOST=127.0.0.1 REDIS_PORT=6379 REDIS_DATABASE=0 REDIS_PASSWORD=123456
export NACOS_ADDR=127.0.0.1:8848 NACOS_SERVER_ADDR=127.0.0.1:8848
export NACOS_USERNAME= NACOS_PASSWORD=
export SPRING_PROFILES_ACTIVE=dev
export XINFEI_REPORT_ENABLED=false            # 报表引擎未部署时关掉签票
export MANAGEMENT_HEALTH_RABBIT_ENABLED=false # 无 MQ 时别让健康检查报 DOWN
export XXL_JOB_ADMIN=http://127.0.0.1:8086
export RABBITMQ_HOST=127.0.0.1
export SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP=false   # 见 §8.4
export SPRING_RABBITMQ_LISTENER_DIRECT_AUTO_STARTUP=false

setsid -f bash -c "exec $JAVA_HOME/bin/java -Xms256m -Xmx768m -XX:+UseSerialGC \
  -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai \
  -jar '$JAR' $PORT_ARG > /tmp/xinfei-run/logs/$NAME.log 2>&1"
sleep 3
pgrep -f "jar $JAR" | head -1 > "/tmp/xinfei-run/pids/$NAME.pid"
echo "started $NAME pid=$(cat /tmp/xinfei-run/pids/$NAME.pid) log=/tmp/xinfei-run/logs/$NAME.log"
```

要点：
- **必须 `setsid -f`**：普通 `nohup ... &` 会随发起它的 shell 会话一起被回收（本次踩过，下载/启动都静默死掉）。
- `-Xms256m -Xmx768m -XX:+UseSerialGC`：小内存机够用；生产给 `-Xmx1g` 起。
- `-Duser.timezone=Asia/Shanghai`：MySQL 连接串用 `serverTimezone`，两边都对齐避免时间戳偏移。

### 5.3 启动顺序（✅ 实测）

```bash
source /tmp/xinfei-run/env.sh
cd $PROJECT_DIR
S=/tmp/xinfei-run/start.sh
$S auth        itxinfei-logistics-auth/target/itxinfei-logistics-auth-1.0.0-exec.jar 19000
$S base        itxinfei-logistics-base/target/itxinfei-logistics-base-1.0.0-exec.jar
$S oms         itxinfei-logistics-oms/target/itxinfei-logistics-oms-1.0.0-exec.jar
$S work        itxinfei-logistics-work/target/itxinfei-logistics-work-1.0.0-exec.jar
$S dispatch    itxinfei-logistics-dispatch/target/itxinfei-logistics-dispatch-1.0.0-exec.jar
$S web-manager itxinfei-logistics-web/itxinfei-logistics-web-manager/target/itxinfei-logistics-web-manager-1.0.0-exec.jar
$S gateway     itxinfei-logistics-gateway/target/itxinfei-logistics-gateway-1.0.0-exec.jar
# 每个之间 sleep 30，或轮询 health 直到 UP
```

实测启动耗时：auth 8.7s / base 8.8s / oms **129.8s**（无 MQ 时阻塞，见 §8.4）/ work 8.9s / dispatch 10.9s / web-manager 8.1s / gateway 5.7s。

### 5.4 日志与 PID 管理（✅ 实测）

```bash
ls /tmp/xinfei-run/logs/    # <name>.log
ls /tmp/xinfei-run/pids/    # <name>.pid
tail -f /tmp/xinfei-run/logs/oms.log
# 停服务：按 pid 文件杀，别用 pkill -f "<jar 名>"——命令行里带同样字符串会把当前 shell 一起杀掉
kill $(cat /tmp/xinfei-run/pids/dispatch.pid)
kill -9 $(cat /tmp/xinfei-run/pids/dispatch.pid)   # 优雅停机挂住时
grep -E "Started [A-Za-z]+Application in [0-9.]+ seconds" /tmp/xinfei-run/logs/*.log
```

⚠️ 踩坑：`pkill -f "xxx-exec.jar"` 会匹配到**执行这条命令的 bash 自身**（命令行里含同样字符串），表现为「命令莫名被杀」。要么用 pid 文件，要么把模式转义成 `pkill -f "xxx-1\.0\.0-exec\.jar"`。

---

## 6. 反向代理与前端

### 6.1 管理端构建（✅ 依赖安装实测，`pnpm build` 📋 未执行）

```bash
cd $PROJECT_DIR/itxinfei-logistics-admin-ui-vue3
export PATH=/opt/xinfei/node/bin:$PATH
pnpm install --reporter=append-only     # 本次 28s 完成
pnpm build                              # vue-tsc --noEmit && vite build → dist/
```

开发态必须补 `.env.development`（仓库里只有 `.env.demo`/`.env.production`，✅ 本次已补，被 `.gitignore:56 **/.env.*` 忽略）：

```dotenv
VITE_API_BASE=/prod-api
VITE_APP_PORT=5173
VITE_PROXY_TARGET=http://127.0.0.1:8760
VITE_PROXY_MANAGER_TARGET=http://127.0.0.1:8760
VITE_APP_TITLE=心飞物流TMS
VITE_TENANT_ENABLED=true
VITE_AI_ENABLED=false
VITE_MAP_POLL_INTERVAL_MS=10000
VITE_MAP_REPLAY_TOTAL_MS=30000
VITE_BIGSCREEN_REFRESH_INTERVAL_MS=30000
```

```bash
pnpm dev     # http://localhost:5173，实测渲染出「欢迎登录」
```

### 6.2 Nginx（本机化改写，✅ 规则来自 `deploy/apps/nginx/admin-h5.conf`，配置本身 📋 未在本机验证）

```nginx
# /etc/nginx/conf.d/xinfei-admin.conf
server {
    listen       80;
    server_name  tms.example.com;

    root  /opt/xinfei/www/admin;      # pnpm build 产物 dist/ 拷到这里
    index index.html;

    location / {
        try_files $uri $uri/ /index.html;     # SPA fallback
    }
    location = /index.html {
        add_header Cache-Control "no-cache, no-store, must-revalidate";
    }
    location ~* \.(js|css|png|jpg|jpeg|gif|svg|ico|webp|woff2?|ttf|eot)$ {
        add_header Cache-Control "public, max-age=31536000, immutable";
        try_files $uri =404;
    }

    # 关键：只剥 /prod-api，保留其后的 /api 段（网关再 StripPrefix=2）
    location /prod-api/ {
        rewrite ^/prod-api/(.*)$ /$1 break;
        proxy_pass http://127.0.0.1:8760;
        proxy_set_header Host              $host;
        proxy_set_header X-Real-IP         $remote_addr;
        proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_connect_timeout 60s;
        proxy_read_timeout    600s;      # 报表导出/长轮询给足
        proxy_send_timeout    600s;
    }

    # 轨迹推送（netty 起来后才有意义）
    location /ws {
        proxy_pass http://127.0.0.1:8760;
        proxy_http_version 1.1;
        proxy_set_header Upgrade    $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 600s;
    }
}
```

三条硬约束（写错必 404/401）：
1. `/prod-api/api/manager/**` → 网关 `/api/manager/**` → `StripPrefix=2` → BFF `/manager` 控制器**无 `/api` 前缀**；
2. 前端所有请求固定走 `/prod-api`，不要在 Nginx 里再补 `/api`；
3. 网关会剥离伪造的 `userid/tenantId/Same-Token` 再重新注入，反向代理不要自行透传这些头。

### 6.3 移动端三端（📋 未执行构建）

```bash
cd $PROJECT_DIR/itxinfei-logistics-mobile
export PATH=/opt/xinfei/node/bin:$PATH
pnpm install                     # pnpm workspace（customer / courier / driver + shared）
pnpm -F itxinfei-logistics-mobile-customer build:h5   # 产物 customer/dist/build/h5
pnpm -F itxinfei-logistics-mobile-courier  build:h5
pnpm -F itxinfei-logistics-mobile-driver   build:h5
# 小程序：build:mp-weixin 等，脚本见各子包 package.json
```

三端 H5 的接口前缀由各端 `.env.*` 决定（容器口径：`/prod-api/web-customer`、`/prod-api/web-courier`、`/prod-api/web-driver`，分别对应 BFF 8164/8163/8162）；需同时启动对应 `web-*` BFF 才可用。

---

## 7. 进程守护（systemd，📋 未验证，但参数与 §5.2 一致）

### 7.1 应用服务模板

```ini
# /etc/systemd/system/xinfei-gateway.service
[Unit]
Description=Xinfei TMS gateway
After=network-online.target xinfei-mysql.service xinfei-redis.service xinfei-nacos.service
Wants=network-online.target

[Service]
Type=simple
User=xinfei
WorkingDirectory=/opt/xinfei/app
EnvironmentFile=/etc/xinfei/xinfei.env
ExecStart=/opt/xinfei/jdk/bin/java -Xms256m -Xmx1024m -XX:+UseSerialGC \
  -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai \
  -jar /opt/xinfei/app/itxinfei-logistics-gateway-1.0.0-exec.jar
SuccessExitStatus=143
Restart=on-failure
RestartSec=10
StandardOutput=append:/var/log/xinfei/gateway.log
StandardError=append:/var/log/xinfei/gateway.log

[Install]
WantedBy=multi-user.target
```

`/etc/xinfei/xinfei.env`（与 §1.9 同内容，但口令走 `600` 权限文件，生产应换成密钥管理）：

```ini
MYSQL_HOST=127.0.0.1
MYSQL_PORT=3306
MYSQL_USERNAME=xinfei_app
MYSQL_PASSWORD=__CHANGE_ME__
REDIS_HOST=127.0.0.1
REDIS_PORT=6379
REDIS_PASSWORD=__CHANGE_ME__
NACOS_ADDR=127.0.0.1:8848
NACOS_SERVER_ADDR=127.0.0.1:8848
NACOS_USERNAME=nacos
NACOS_PASSWORD=__CHANGE_ME__
SPRING_PROFILES_ACTIVE=prod
RABBITMQ_HOST=127.0.0.1
XINFEI_REPORT_ENABLED=true
```

启动顺序用 `After=` 串起来（auth → base → oms → work → dispatch → web-manager → gateway），或统一用 `xinfei.target`：

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now xinfei-{mysql,redis,nacos,auth,base,oms,work,dispatch,web-manager,gateway}
```

### 7.2 中间件（生产建议用发行版/systemd 原生安装，而非本次的 /tmp 解包方式）

| 组件 | 建议 | 备注 |
| --- | --- | --- |
| MySQL | 官方 yum/apt repo 装 `mysql-community-server`，`systemctl enable mysqld` | 数据目录 `/var/lib/mysql`，备份用 `mysqldump --single-transaction` |
| Redis | `apt install redis-server` 或源码编译，`systemd` 管，`bind 127.0.0.1` + `requirepass` | 本次 8.0.2 满足功能 |
| Nacos | 保持 `standalone` 仅用于验证；生产用 `-m cluster` + 外置 MySQL（`conf/mysql-schema.sql`）+ 3 节点 | 📋 未验证 |

---

## 8. 健康检查与常见故障

### 8.1 健康检查脚本（✅ 实测可用）

```bash
for p in 19000:auth 8185:base 8186:oms 8187:work 8190:dispatch 8161:web-manager 8760:gateway; do
  port=${p%%:*}; name=${p##*:}
  printf "%-12s " "$name"
  curl -sS -m 6 "http://127.0.0.1:$port/actuator/health" -o /tmp/h.json -w "http=%{http_code} " && head -c 60 /tmp/h.json; echo
done
# 期望全部 http=200 / status UP

# 端到端（验证码 → 登录 → 业务接口）
KEY=probe$RANDOM
curl -sS -o /tmp/c.png "http://127.0.0.1:8760/api/auth/anno/captcha?key=$KEY"
CODE=$(redis-cli -a 123456 --no-auth-warning get "xinfei:captcha:$KEY")
TOKEN=$(curl -sS -X POST "http://127.0.0.1:8760/api/auth/anno/login" -H 'Content-Type: application/json' \
  -d "{\"tenantCode\":\"xinfei\",\"account\":\"admin\",\"password\":\"123456\",\"key\":\"$KEY\",\"code\":\"$CODE\"}" \
  | python3 -c "import sys,json;print(json.load(sys.stdin)['data']['token'])")
curl -sS "http://127.0.0.1:8760/api/manager/dashboard/overview" -H "token: $TOKEN"
```

### 8.2 故障速查表

| 现象 | 根因 | 处理 |
| --- | --- | --- |
| `BindException: 地址已在使用`（auth 9000） | 端口被别的进程占（本次是平台 `agent-tool-host`） | `--server.port=19000`；Nacos 注册自动带新端口，网关 `lb://` 不用改 |
| 启动即 `No Feign Client for loadBalancing defined` | oms 缺 `spring-cloud-starter-loadbalancer` | 补 pom（§4.3） |
| `Non-resolvable parent POM ... Connect timed out` | `MAVEN_ARGS` 指向不可达镜像；JVM 不走 `http_proxy` | `unset MAVEN_ARGS` + settings.xml 的 `<proxies>`（§4.1） |
| `Redis ... error while loading shared libraries: liblzf.so.1` | deb 解包后依赖库不在默认路径 | 启动前 `export LD_LIBRARY_PATH=/opt/xinfei/redis/usr/lib/x86_64-linux-gnu` |
| `mysqld: libaio.so.1 / mysql: libncurses.so.6 not found` | 官方 tar 缺系统库 | 解包 `libaio1`、`libncursesw6`、`libtinfo6` 到 `/opt/xinfei/mysql/usr/lib/...`（§1.6） |
| Nacos 启动卡在 `token.secret.key is missing` | 3.x 强制 JWT 密钥 | 填 Base64 密钥（§3.3） |
| 服务注册不上 / 所有接口 401 | namespace、group 写错，或 Nacos 开了鉴权但客户端没带账号 | 核对 `1cb93ce4…` + `xinfei-tms`；开鉴权时导 `NACOS_USERNAME/PASSWORD` |
| 管理端数据全是「0 条」/租户错乱 | **租户回落 0**：网关未注入 `tenantId`，或直连服务端口绕过了网关（非匿名头缺失时回落 `tenant_id=0`） | 一律经 8760 访问；检查 `ForwardSameTokenFilter` 是否被前置代理覆盖头 |
| 登录提示验证码错误 | 验证码 120s 过期、一次性消费，或 Redis 口令不一致导致取不到 | 重新取码；核对各进程 `REDIS_PASSWORD` 一致 |
| dispatch 起来了但 `/actuator/health` 503、`Started` 日志不出现 | 无 RabbitMQ 时 `SimpleMessageListenerContainer` 启动阻塞 60s，`ApplicationReadyEvent` 未触发 | `SPRING_RABBITMQ_LISTENER_*_AUTO_STARTUP=false`（§8.4）；oms 同理（本次 oms 因此启动 129.8s） |
| 日志刷 `8086/api/registry` 连接失败 | XXL-Job admin 未启动 | 可忽略；或起 admin（§10.2） |
| 账单页 500 `Unknown column 'void_by'` | dump 落后于实体 | 执行 §2.2 迁移 SQL |
| 附件上传 500 / 图片 404 | 未启 file-server 或 MinIO 不可达（默认 `storage-type=minio`） | 起 MinIO 或改 `--xinfei.file.storage-type=local` |
| `pkill -f "xxx-exec.jar"` 后命令自己被杀 | 模式匹配到执行它的 bash | 用 pid 文件；或转义 `xxx-1\.0\.0-exec\.jar` |
| `nohup ... &` 起的进程过一会消失 | 随父 shell 会话被回收 | 用 `setsid -f` |

### 8.3 租户回落 0 的具体链路（排查用）

网关注入顺序：剥离客户端伪造的 `userid/tenantId/Same-Token` → 校验 Sa-Token → 注入真实的 `tenantId`（来自登录态）→ 注入 `Same-Token` → 转发。所以：
- 直连 `8186/api/...` 会因为没有 `tenantId` 头而按 `tenant_id=0` 查询，表现为「有数据也查不到」；
- 网关重启后若 Redis 里 `token:var:same-token` 丢失，服务间 `Same-Token` 校验 401（所有 `token-name` 必须是 `token`，不是默认 `satoken`）。

### 8.4 无 MQ 时的启动阻塞（本次真实定位）

```
dispatch: Tomcat started on port 8190 ...（之后没有 Started 日志）
SimpleMessageListenerContainer: Consumer failed to start in 60000 milliseconds
actuator/health: {"status":"DOWN"}  livenessState=DOWN  readinessState=OUT_OF_SERVICE
```

开 `--management.endpoint.health.show-details=always` 才能看到 `livenessState/readinessState`（默认 `show-components=never` 时 components 是空的，容易误判成"没有健康指标"）。加 `SPRING_RABBITMQ_LISTENER_SIMPLE_AUTO_STARTUP=false` 后 dispatch 10.9s 正常 UP。✅ 实测。

---

## 9. 上线前安全清单

| # | 项 | 现状风险 | 要求 |
| --- | --- | --- | --- |
| 1 | 默认口令 | MySQL/Redis 均为 `123456`，`admin/123456` 可登录，Nacos 默认 `nacos` | 全部改强口令；`admin` 首次登录强制改密；DB 用最小权限账号 `xinfei_app`（不要 root） |
| 2 | Nacos 匿名访问 | 本次 `nacos.core.auth.enabled=false`，8848/8080 对全网开放 | 必须开鉴权 + 设 `identity.key/value` + 改 admin 口令；8848/9848/8080 只对应用网段开放（防火墙/systemd 绑定内网 IP） |
| 3 | Same-Token / 会话 | 各服务共用 Redis db0，`token-name` 必须是 `token`；网关负责剥离伪造头 | 只暴露网关端口，业务端口（81xx/19000）不对公网开；Redis 设 `requirepass` + `bind` 内网 |
| 4 | dump 里的 PII / 敏感数据 | `sys_user` 29 个账号（含手机号 `13800000003` 等）、`dict_area` 66 万行、演示订单/客户数据 | 生产库不要直接导入演示 dump：清洗手机号/身份证/地址，或只导结构与字典；dump 文件本身不要进制品仓/镜像 |
| 5 | 租户隔离 | 多租户靠网关注入 `tenantId` + MyBatis-Plus 租户插件，回落 0 会串数据 | 业务端口不对公网；回归用例覆盖「无 token/伪造 tenantId」两条；`sys_tenant` 只保留实际租户 |
| 6 | 附件与对象存储 | `xinfei.file.storage-type=minio`，默认 endpoint 指向 `192.168.20.88:9000` | MinIO 改强口令 + 私有桶；`/api/file/view/**` 是匿名放行，注意脱敏与防盗链 |
| 7 | 授权/许可 | 未激活按机器指纹给 7 天试用（`sys_license_usage`） | 正式环境导入授权码，并确认 `XINFEI_LICENSE_DIR` 可持久化 |
| 8 | 报表引擎 | 未部署时 `XINFEI_REPORT_ENABLED=false`；部署后票据 300s 有效 | 引擎侧回调地址与 `third-party.type` 必须与 auth 配置一致 |
| 9 | 网关安全开关 | dev 关闭限流（`xinfei.security.rate-limit.enabled=false`）、CORS 通配、CSP 空 | 生产经 Nacos `itxinfei-logistics-gateway.yml` 覆盖：限流开启并收紧、CORS 白名单、CSP 下发（下发前回归地图/大屏 WS/定位三条用例） |
| 10 | 运维面 | actuator 只暴露 `health`（已收敛） | 保持默认；如需 metrics 走内网独立端口 |

---

## 10. 完整模式补齐（📋 均为建议，本次未验证）

### 10.1 RabbitMQ

```bash
# 用发行版仓库或官方 tar；关键是把三处口径统一（仓库现状不一致）
#   oms/.../application.yml:85  默认 RABBITMQ_USERNAME=xf
#   deploy/mac/.env.infra       用户 admin
#   deploy/middleware/.env.example:68 注释为 xinfei
rabbitmqctl add_user xinfei '__CHANGE_ME__'
rabbitmqctl set_permissions -p / xinfei ".*" ".*" ".*"
```

起好后：去掉 `SPRING_RABBITMQ_LISTENER_*_AUTO_STARTUP=false`，oms 启动时间会从 129.8s 回到 ~10s，`ORDER_DELIVERED` 才能触发结算。

### 10.2 XXL-Job 3.5.0

1. 建库导表（§2.3）；
2. 启动 admin：端口 **8086、context path `/`**（带 `/xxl-job-admin` 会 404，`deploy/middleware/.env.example:64` 的 8090 是旧口径）；
3. 控制台建两个执行器分组：`xinfei-base`（端口 9998）、`xinfei-dispatch`（端口 8999），`accessToken` 用 `xxl.job.access-token` 同值（默认 `itxinfei_logistics_job_token_2026`）；
4. 任务：`licenseReminderScanTask`（base）、`scheduleExceptionRetryTask`（dispatch，已在代码里注册）。

### 10.3 file-server + MinIO

```bash
# MinIO 起 9000(API)/9001(控制台)，建桶 xinfei-attachment（私有）
# 启动 file-server 时覆盖：
#   --xinfei.file.storage-type=minio
#   --xinfei.file.minio-endpoint=http://127.0.0.1:9000
#   --xinfei.file.minio-access-key=... --xinfei.file.minio-secret-key=...
# 或本地磁盘模式：--xinfei.file.storage-type=local
```

### 10.4 其余服务

| 服务 | 端口 | 是否被依赖 | 说明 |
| --- | --- | --- | --- |
| user | 8189 | 移动端用户中心 | 与 auth 的 `sys_user` 是不同域 |
| aggregation | 8191 | 部分看板/聚合查询 | 不起则相关接口 503/降级 |
| netty | 8192(HTTP) + 8194(TCP) | 轨迹接入、回放 | 需要设备侧改指向 |
| optimizer | 8193 | 智能配载/排线 | 默认引擎本来就是 `RULE`，OR-Tools 可后置 |
| web-driver/courier/customer | 8162/8163/8164 | 移动三端 H5 | 与三端前端成对上线 |
| 报表引擎 SpringReport | 18085 | 报表中心 iframe | Boot2.7/JDK17 独立进程，不并入主栈 |

`itxinfei-logistics-monolith` **已停用**（`pom.xml:35`），任何情况下都不要部署。

---

## 附录 A：本次实测的完整操作序列（可直接照抄）

```bash
# 0) 目录
sudo mkdir -p /opt/xinfei && sudo chown -R "$USER":"$USER" /opt/xinfei
mkdir -p /tmp/xinfei-run/{dl,logs,pids,data}

# 1) 工具链（§1.3~1.5）→ java 25.0.5.1 / mvn 3.9.16 / node v24.16.0 / pnpm 10.12.4
# 2) 中间件（§1.6~1.8）→ MySQL 3306 / Redis 6379 / Nacos 8848+8080
# 3) 数据（§2.1）→ 94 表 / 665552 区划 / tenant=xinfei
# 4) Nacos（§3.2~3.4）→ namespace + 11 dataId
# 5) 构建（§4.2）→ 7 个 -exec.jar
# 6) 启动（§5.3）→ 7 进程 + 19000 覆盖
# 7) 前端（§6.1）→ pnpm dev :5173
# 8) 验证（§8.1）→ 全部 UP + 登录拿到 token + 业务接口 200
```

## 附录 B：本次运行快照（✅ 实测）

| 进程 | PID | 端口 | 状态 |
| --- | --- | --- | --- |
| mysqld | 30089 | 3306 | UP |
| redis-server 8.0.2 | 30206 | 6379 | PONG |
| nacos 3.3.1 | 109212 | 8848/9848/8080 | 7 服务注册、11 配置就绪 |
| auth | 755318 | 19000 | UP（8.7s） |
| base | 791975 | 8185 | UP（8.8s） |
| oms | 937551 | 8186 | UP（129.8s，缺 MQ 所致） |
| work | 974937 | 8187 | UP（8.9s） |
| dispatch | 1701422 | 8190 | UP（10.9s） |
| web-manager | 1054700 | 8161 | UP（8.1s） |
| gateway | 1092532 | 8760 | UP（5.7s） |
| admin-ui (vite) | 1155537 | 5173 | 登录页渲染正常 |

端到端实测结果：`/api/auth/anno/captcha` 200（PNG）→ `/api/auth/anno/login` 200（返回 token，`超级管理员`）→ `/api/v1/users` 200 → `/api/manager/dashboard/overview` 200（真实统计）→ `/api/manager/carrier/page` 200 → `/api/dispatch-service/message-template/page` 200；`/api/manager/freight-bill/page` 500（§2.2 结构漂移）。
