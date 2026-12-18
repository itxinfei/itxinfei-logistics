#!/usr/bin/env bash
# ============================================================
# 心飞物流 TMS —— 后台管理端（Vue3）一键做成 Docker 容器
#
# 用法（在解压后的目录里执行，只需要这一条）：
#     bash build.sh
#
# 想换端口：  PORT=9090 bash build.sh
# 想换镜像名：IMG=myorg/admin:test bash build.sh
#
# 脚本做四件事：
#   1. 检查 Docker 是否装好并已启动
#   2. 用本目录的 Dockerfile 构建镜像（COPY 现成 dist，1 秒内完成）
#   3. 删掉同名旧容器，按「网关同网络」重新 run
#   4. 探活 + 探测验证码接口，打印访问地址
#
# 前提：后端网关（itxinfei-logistics-gateway）已经在跑。
#       没跑也能起容器，但页面登录会 502，脚本会明确告诉你是这个原因。
# ============================================================
set -euo pipefail
cd "$(dirname "$0")"

IMG="${IMG:-xinfei/itxinfei-logistics-admin-h5:latest}"
NAME="${NAME:-itxinfei-logistics-admin-h5}"
PORT="${PORT:-8081}"
HOST="${NGINX_HOST:-127.0.0.1}"
UPSTREAM="${DOCKER_REQUEST_DOMAIN_PREFIX:-http://itxinfei-logistics-gateway:8760}"

info() { printf '\033[1;36m== %s ==\033[0m\n' "$*"; }
ok()   { printf '   \033[1;32m✓\033[0m %s\n' "$*"; }
warn() { printf '   \033[1;33m!\033[0m %s\n' "$*"; }
die()  { printf '\n\033[1;31m[停] %s\033[0m\n\n' "$*" >&2; exit 1; }

# ---------- 1. 环境检查 ----------
info "1/4 环境检查"
command -v docker >/dev/null 2>&1 || die "没找到 docker 命令。先装 Docker Desktop，装完重开终端。"
docker info >/dev/null 2>&1 || die "Docker 没在运行。打开 Docker Desktop，等左上角鲸鱼图标不再转圈再重试。"
ok "docker $(docker version --format '{{.Server.Version}}' 2>/dev/null || echo '?')"

[ -f Dockerfile ] || die "当前目录没有 Dockerfile。请确认是在解压出来的目录里执行本脚本。"
[ -f nginx.conf ] || die "当前目录没有 nginx.conf。"
[ -f dist/index.html ] || die "缺少 dist/index.html。这是前端构建产物，请重新解压完整包。"
ok "前端产物 $(find dist -type f | wc -l | tr -d ' ') 个文件"

# 端口占用：只在自己容器没占着的时候才拦
if docker ps --format '{{.Names}}\t{{.Ports}}' | grep -q ":${PORT}->"; then
  OCCUPIER=$(docker ps --format '{{.Names}}\t{{.Ports}}' | grep ":${PORT}->" | cut -f1 | head -1)
  if [ "$OCCUPIER" != "$NAME" ]; then
    die "端口 ${PORT} 已被容器 ${OCCUPIER} 占用。换个端口：PORT=9090 bash build.sh"
  fi
fi

# ---------- 2. 选网络（要能解析网关容器名）----------
info "2/4 选择容器网络"
NET=""
for n in xinfei-apps_default xinfei-infra_default; do
  if docker network inspect "$n" >/dev/null 2>&1; then NET="$n"; break; fi
done

if [ -z "$NET" ]; then
  warn "没找到 xinfei-apps_default / xinfei-infra_default 网络"
  warn "说明整套后端还没起。容器会建在默认网桥上，页面能打开但登录会 502。"
  warn "先把后端起来：cd 到 Mac 部署包目录执行  bash up.sh infra && bash up.sh app"
else
  ok "使用网络 $NET"
  if docker network inspect "$NET" --format '{{range .Containers}}{{.Name}} {{end}}' | grep -q "itxinfei-logistics-gateway"; then
    ok "网关 itxinfei-logistics-gateway 在该网络内，/prod-api 反代可用"
  else
    warn "该网络里没看到 itxinfei-logistics-gateway，登录会 502（后端没起）"
  fi
fi

# ---------- 3. 构建镜像 ----------
info "3/4 构建镜像 $IMG"
docker build -t "$IMG" .
ok "镜像构建完成 $(docker image inspect "$IMG" --format '{{.Size}}' 2>/dev/null | awk '{printf "%.0f MB", $1/1024/1024}')"

# ---------- 4. 起容器 ----------
info "4/4 重建容器 $NAME"
if docker ps -a --format '{{.Names}}' | grep -qx "$NAME"; then
  docker rm -f "$NAME" >/dev/null
  ok "已移除同名旧容器"
fi

NET_ARG=""
[ -n "$NET" ] && NET_ARG="--network=$NET"

docker run -d \
  --name "$NAME" \
  --restart unless-stopped \
  --memory 128m \
  -p "${PORT}:80" \
  $NET_ARG \
  -e "NGINX_HOST=${HOST}" \
  -e "DOCKER_REQUEST_DOMAIN_PREFIX=${UPSTREAM}" \
  "$IMG" >/dev/null
ok "容器已启动"

# 探活
printf '   等待容器就绪'
for i in $(seq 1 30); do
  if curl -s -o /dev/null -m 2 "http://127.0.0.1:${PORT}/"; then printf ' ✓\n'; break; fi
  printf '.'
  sleep 1
  [ "$i" = "30" ] && { printf '\n'; die "容器 30 秒内没起来。看日志：docker logs --tail 100 ${NAME}"; }
done

# 后端链路探测
CODE=$(curl -s -o /dev/null -w '%{http_code}' -m 5 "http://127.0.0.1:${PORT}/prod-api/api/auth/anno/captcha" || echo "000")
printf '   验证码接口 /prod-api/api/auth/anno/captcha -> '
case "$CODE" in
  200) printf '\033[1;32m%s 链路通\033[0m\n' "$CODE" ;;
  000) printf '\033[1;31m连不上\033[0m\n'; warn "容器没监听或端口不对" ;;
  502|503|504) printf '\033[1;31m%s\033[0m\n' "$CODE"; warn "网关没起，或容器与网关不在同一网络。先执行 bash up.sh app" ;;
  *) printf '\033[1;33m%s\033[0m\n' "$CODE"; warn "接口有响应但非 200，确认后端 auth 服务状态" ;;
esac

echo
info "完成"
LANIP=$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || echo "")
echo "   本机访问：  http://localhost:${PORT}"
[ -n "$LANIP" ] && echo "   局域网访问：http://${LANIP}:${PORT}   （手机连同一个 Wi-Fi）"
echo "   账号：      admin / 123456"
echo
echo "   看日志：    docker logs -f ${NAME}"
echo "   停掉：      docker rm -f ${NAME}"
echo "   换页面：    覆盖 dist/ 后重跑  bash build.sh"
