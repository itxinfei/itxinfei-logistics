#!/usr/bin/env bash
# ============================================
# 心飞物流TMS · Mac 测试环境一键脚本
#
# 设计目标：不改任何 88 的生产文件，不写死 IP，换 Wi-Fi 重跑即可。
#   - 中间件走 deploy/mac/docker-compose.infra.mac.yml（数据目录在 $HOME，不用 sudo）
#   - 应用走原 deploy/apps/docker-compose.app.yml（它的变量已全部参数化）
#   - DEPLOY_HOST 每次运行按 en0/en1 实测网卡注入
#
# 前置：
#   1. Docker Desktop 或 OrbStack 已启动
#   2. deploy/jars/ 下有 15 个 fat jar（从 88 拷，见 build 分支提示）
#   3. 数据：$HOME/xinfei-data/nacos 有 88 的 Nacos 配置、MySQL 里导入了 xinfei_tms
#
# 用法：
#   bash deploy/mac/up.sh infra     # 只起中间件并等健康
#   bash deploy/mac/up.sh build     # 只构建 19 个镜像（15 Java + 4 H5）
#   bash deploy/mac/up.sh app       # 只起应用
#   bash deploy/mac/up.sh all       # 三件套全走
#   bash deploy/mac/up.sh status    # 看运行状态
#   bash deploy/mac/up.sh down      # 停全部（数据保留）
# ============================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$REPO_ROOT"

MAC_DIR="$REPO_ROOT/deploy/mac"
DATA_DIR="${XINFEI_DATA_DIR:-$HOME/xinfei-data}"
INFRA_FILE="deploy/mac/docker-compose.infra.mac.yml"
APP_FILE="deploy/apps/docker-compose.app.yml"
# app.yml 没给容器注入 MYSQL_HOST（各服务 yml 里默认 192.168.20.88），这里补上
APP_OVERRIDE="deploy/mac/docker-compose.app.mac.yml"

red()  { printf '\033[31m%s\033[0m\n' "$*"; }
grn()  { printf '\033[32m%s\033[0m\n' "$*"; }
die()  { red "✗ $*"; exit 1; }

# ---------- 环境探测 ----------
prepare_env() {
  command -v docker >/dev/null 2>&1 || die "没找到 docker，先装 Docker Desktop 或 OrbStack"
  docker info >/dev/null 2>&1 || die "docker 守护进程没起来，先启动 Docker Desktop"

  local ip=""
  ip="$(ipconfig getifaddr en0 2>/dev/null || true)"
  [ -z "$ip" ] && ip="$(ipconfig getifaddr en1 2>/dev/null || true)"
  [ -z "$ip" ] && die "探测不到局域网 IP（en0/en1 都没有）。手动指定后重跑：export DEPLOY_HOST=192.168.x.x"

  export DEPLOY_HOST="$ip"
  export NACOS_DISCOVERY_IP="$ip"
  export XINFEI_DATA_DIR="$DATA_DIR"
  export XINFEI_JWT_HOST_DIR="$DATA_DIR/xinfei-jwt"

  mkdir -p "$DATA_DIR/mysql" "$DATA_DIR/redis" "$DATA_DIR/nacos" \
           "$DATA_DIR/nacos-logs" "$DATA_DIR/rabbitmq" "$DATA_DIR/xinfei-jwt"

  grn "→ 宿主 IP : $ip"
  grn "→ 数据目录: $DATA_DIR"
}

# ---------- 健康等待 ----------
wait_healthy() {
  local names="$*" deadline=$(( $(date +%s) + 300 )) st
  while [ "$(date +%s)" -lt "$deadline" ]; do
    local ok=1
    for n in $names; do
      st="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}nohealth{{end}}' "$n" 2>/dev/null || echo missing)"
      case "$st" in
        healthy|nohealth) ;;
        *) ok=0 ;;
      esac
    done
    [ "$ok" = "1" ] && { grn "→ 中间件全部健康"; return 0; }
    sleep 5
  done
  red "✗ 360s 内仍有容器未健康，逐个看：docker compose --env-file $MAC_DIR/.env.infra -f $INFRA_FILE ps"
  return 1
}

# ---------- 中间件 ----------
cmd_infra() {
  [ -f "$MAC_DIR/.env.infra" ] || die "缺 $MAC_DIR/.env.infra"
  echo "== 起中间件（mysql / redis / nacos / rabbitmq）=="
  docker compose --env-file "$MAC_DIR/.env.infra" -f "$INFRA_FILE" up -d
  wait_healthy mysql8 redis nacos rabbitmq

  local n
  n="$(ls -A "$DATA_DIR/nacos" 2>/dev/null | wc -l | tr -d ' ')"
  if [ "$n" = "0" ]; then
    red "！$DATA_DIR/nacos 是空的，Nacos 里没有任何配置，微服务会因为拉不到 dataId 起不来。"
    red "  从 88 拷配置：scp -r root@192.168.20.88:/data/nacos/. $DATA_DIR/nacos/"
    red "  拷完重启 nacos：docker restart nacos"
  else
    grn "→ Nacos 数据目录非空（$n 项）"
  fi
}

# ---------- 镜像构建 ----------
cmd_build() {
  local skip_fe="${1:-}"
  echo "== 1/3 基础镜像 jre25-fontconfig:1（arm64 原生）=="
  docker build -f deploy/apps/Dockerfile.base -t xinfei/jre25-fontconfig:1 . \
    || die "基础镜像构建失败（apt 装了 fontconfig，需要外网）"

  echo "== 2/3 15 个 Java 服务 =="
  if [ ! -d deploy/jars ] || [ -z "$(ls -A deploy/jars/*.jar 2>/dev/null)" ]; then
    die "缺 deploy/jars/*.jar。二选一：
    (a) 从 88 拷现成产物：scp -r root@192.168.20.88:<88 仓库路径>/deploy/jars ./deploy
    (b) Mac 上自己编：先装 JDK 25 + Maven 3.9，然后 mvn -B -Dmaven.test.skip=true clean package，
        再把各模块 target 下的 jar 按 <服务名>.jar 放进 deploy/jars/"
  fi
  rm -rf .ctx && mkdir -p .ctx
  local jar svc d
  for jar in deploy/jars/*.jar; do
    svc="$(basename "$jar" .jar)"
    d=".ctx/$svc"
    mkdir -p "$d"
    cp "$jar" "$d/app.jar"
    echo "  -> xinfei/$svc:latest"
    docker build -f deploy/apps/Dockerfile -t "xinfei/$svc:latest" "$d" >/dev/null
  done
  rm -rf .ctx

  if [ "$skip_fe" = "--no-fe" ]; then
    echo "== 3/3 前端跳过（--no-fe）=="
    return 0
  fi

  echo "== 3/3 4 个 H5（node 24.16.0 构建 + nginx 托管，每个 2~5 分钟）=="
  docker build -f deploy/apps/Dockerfile.admin-h5 \
    --build-arg NGINX_HOST="$DEPLOY_HOST" \
    -t xinfei/itxinfei-logistics-admin-h5:latest . \
    || die "admin-h5 构建失败（多为 pnpm install 拉不到包）"

  local app
  for app in driver courier customer; do
    docker build -f deploy/apps/Dockerfile.mobile-h5 \
      --build-arg APP_SUBDIR="$app" \
      --build-arg APP_NAME="itxinfei-logistics-mobile-$app" \
      --build-arg NGINX_HOST="$DEPLOY_HOST" \
      -t "xinfei/itxinfei-logistics-$app-h5:latest" . \
      || die "$app-h5 构建失败"
  done
  grn "→ 19 个镜像就绪"
}

# ---------- 应用 ----------
cmd_app() {
  [ -f "$MAC_DIR/.env.apps" ] || die "缺 $MAC_DIR/.env.apps"
  echo "== 起应用（15 个 Java 服务 + 4 个 H5）=="
  docker compose --env-file "$MAC_DIR/.env.apps" -f "$APP_FILE" -f "$APP_OVERRIDE" up -d --remove-orphans
  echo
  grn "已提交启动。JVM 冷启动约 60~120 秒，用下面命令盯："
  echo "  docker compose --env-file $MAC_DIR/.env.apps -f $APP_FILE -f $APP_OVERRIDE ps"
  echo
  echo "访问入口（都是 http://$DEPLOY_HOST:端口）："
  echo "  8081  后台管理（Vue3）"
  echo "  8082  司机端 H5      8083  快递员端 H5      8084  客户 H5"
  echo "  8760  网关（直连调试用）"
  echo
  echo "演示账号：后台 admin / 123456（若登录失败先查 Nacos 配置是否已就位）"
}

cmd_status() {
  echo "== 中间件 =="
  docker compose --env-file "$MAC_DIR/.env.infra" -f "$INFRA_FILE" ps || true
  echo "== 应用 =="
  docker compose --env-file "$MAC_DIR/.env.apps" -f "$APP_FILE" -f "$APP_OVERRIDE" ps || true
}

cmd_down() {
  docker compose --env-file "$MAC_DIR/.env.apps" -f "$APP_FILE" -f "$APP_OVERRIDE" down || true
  docker compose --env-file "$MAC_DIR/.env.infra" -f "$INFRA_FILE" down || true
  grn "已停止，$DATA_DIR 里的数据保留"
}

case "${1:-all}" in
  infra)  prepare_env; cmd_infra ;;
  build)  prepare_env; cmd_build "${2:-}" ;;
  app)    prepare_env; cmd_app ;;
  all)    prepare_env; cmd_infra; cmd_build "${2:-}"; cmd_app ;;
  status) cmd_status ;;
  down)   cmd_down ;;
  *)      die "未知命令：$1（可用 infra / build / app / all / status / down）" ;;
esac
