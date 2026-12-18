#!/usr/bin/env bash
# ============================================================
# 心飞物流 TMS · 后台管理端 → 一键跑成 Docker 容器
#
# 用法（本目录下，就一条）：
#     bash admin-h5.sh
#
# 换端口：  PORT=9090 bash admin-h5.sh
# 换镜像：  NGINX_IMAGE=nginx:alpine bash admin-h5.sh
#
# 这个脚本不需要 Dockerfile、不需要 docker build、
# 不需要 Node、不需要联网构建：直接把 dist/ 挂进官方 nginx 容器，
# 容器起来就是后台管理页面，/prod-api 自动反代到后端网关。
#
# 前提：后端网关 itxinfei-logistics-gateway 已经在跑。
#       没跑也能起容器，页面能打开，登录会 502，脚本会明确报出来。
# ============================================================
set -euo pipefail
cd "$(dirname "$0")"

NAME="${NAME:-itxinfei-logistics-admin-h5}"
PORT="${PORT:-8081}"
IMG="${NGINX_IMAGE:-nginx:1.27-alpine}"
HOST_NAME="${NGINX_HOST:-127.0.0.1}"
UPSTREAM="${DOCKER_REQUEST_DOMAIN_PREFIX:-http://itxinfei-logistics-gateway:8760}"

cyan() { printf '\033[1;36m%s\033[0m\n' "$*"; }
ok()   { printf '  \033[1;32m✓\033[0m %s\n' "$*"; }
warn() { printf '  \033[1;33m!\033[0m %s\n' "$*"; }
die()  { printf '\n\033[1;31m[停] %s\033[0m\n\n' "$*" >&2; exit 1; }

cyan "[1/5] 检查 Docker"
command -v docker >/dev/null 2>&1 || die "没找到 docker 命令，先装 Docker Desktop 并重开终端"
docker info >/dev/null 2>&1 || die "Docker 没运行，先打开 Docker Desktop，等图标不再转圈"
ok "docker $(docker version --format '{{.Server.Version}}' 2>/dev/null || echo '?')"

cyan "[2/5] 检查页面文件"
[ -f dist/index.html ] || die "当前目录没有 dist/index.html。请在解压出来的目录里执行本脚本。"
ok "dist/ $(find dist -type f | wc -l | tr -d ' ') 个文件"

cyan "[3/5] 准备 nginx 配置"
TMPD="$(mktemp -d)"
trap 'rm -rf "$TMPD"' EXIT
cat > "$TMPD/default.conf.template" <<'NGINXCONF'
server {
    listen       80;
    server_name  ${NGINX_HOST};

    charset utf-8;
    client_max_body_size 50m;

    access_log /dev/stdout;
    error_log  /dev/stderr warn;

    gzip on;
    gzip_min_length 1k;
    gzip_comp_level 6;
    gzip_vary on;
    gzip_types text/plain text/css application/javascript application/json
               application/x-javascript text/javascript image/svg+xml;

    location / {
        root   /usr/share/nginx/html;
        index  index.html;
        try_files $uri $uri/ /index.html;

        location = /index.html {
            add_header Cache-Control "no-cache, no-store, must-revalidate";
            expires -1;
        }

        location ~* \.(js|css|png|jpg|jpeg|gif|svg|ico|webp|woff2?|ttf|eot)$ {
            add_header Cache-Control "public, max-age=31536000, immutable";
            expires 1y;
            try_files $uri =404;
        }
    }

    location = /version.json {
        root   /usr/share/nginx/html;
        add_header Cache-Control "no-cache, no-store, must-revalidate";
        expires -1;
    }

    location /prod-api/ {
        resolver 127.0.0.11 valid=10s ipv6=off;
        set $api_upstream ${DOCKER_REQUEST_DOMAIN_PREFIX};

        rewrite ^/prod-api/(.*)$ /$1 break;

        proxy_set_header   Host $host;
        proxy_set_header   X-Real-IP $remote_addr;
        proxy_set_header   X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header   X-Forwarded-Proto $scheme;
        proxy_redirect off;

        proxy_connect_timeout 60s;
        proxy_read_timeout 600s;
        proxy_send_timeout 600s;

        proxy_pass $api_upstream;
    }

    location /ws {
        resolver 127.0.0.11 valid=10s ipv6=off;
        set $ws_upstream ${DOCKER_REQUEST_DOMAIN_PREFIX};

        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;

        proxy_read_timeout 3600s;
        proxy_send_timeout 3600s;

        proxy_pass $ws_upstream$request_uri;
    }
}
NGINXCONF
ok "配置已生成（/prod-api 反代 → $UPSTREAM）"

cyan "[4/5] 选网络 + 起容器"
NET=""
for n in xinfei-apps_default xinfei-infra_default; do
  if docker network inspect "$n" >/dev/null 2>&1; then NET="$n"; break; fi
done
if [ -z "$NET" ]; then
  warn "没找到 xinfei-apps_default / xinfei-infra_default，容器只能用默认网络，登录会 502"
  warn "先把整套后端起来：bash up.sh infra && bash up.sh app"
else
  ok "网络 $NET"
  if docker network inspect "$NET" --format '{{range .Containers}}{{.Name}} {{end}}' | grep -q itxinfei-logistics-gateway; then
    ok "网关在该网络内"
  else
    warn "网关不在该网络，登录会 502"
  fi
fi

if docker ps --format '{{.Names}} {{.Ports}}' | grep -q ":${PORT}->"; then
  OCC=$(docker ps --format '{{.Names}} {{.Ports}}' | grep ":${PORT}->" | cut -d' ' -f1 | head -1)
  if [ "$OCC" != "$NAME" ]; then
    die "端口 ${PORT} 被容器 ${OCC} 占用。换端口：PORT=9090 bash admin-h5.sh"
  fi
fi

docker rm -f "$NAME" >/dev/null 2>&1 || true

NET_ARG=""
[ -n "$NET" ] && NET_ARG="--network=$NET"

docker run -d \
  --name "$NAME" \
  --restart unless-stopped \
  --memory 128m \
  -p "${PORT}:80" \
  $NET_ARG \
  -e "NGINX_HOST=${HOST_NAME}" \
  -e "DOCKER_REQUEST_DOMAIN_PREFIX=${UPSTREAM}" \
  -v "$PWD/dist:/usr/share/nginx/html:ro" \
  -v "$TMPD/default.conf.template:/etc/nginx/templates/default.conf.template:ro" \
  "$IMG" >/dev/null
ok "容器 $NAME 已启动（镜像 $IMG）"

cyan "[5/5] 探活"
printf '  等待就绪'
for i in $(seq 1 30); do
  if curl -s -o /dev/null -m 2 "http://127.0.0.1:${PORT}/"; then printf ' ✓\n'; break; fi
  printf '.'; sleep 1
  [ "$i" = "30" ] && { printf '\n'; docker logs --tail 40 "$NAME" 2>&1 | tail -20; die "30 秒没起来，日志见上"; }
done

CODE=$(curl -s -o /dev/null -w '%{http_code}' -m 5 "http://127.0.0.1:${PORT}/prod-api/api/auth/anno/captcha" || echo 000)
printf '  验证码接口 -> '
case "$CODE" in
  200) printf '\033[1;32m%s 后端链路通\033[0m\n' "$CODE" ;;
  000) printf '\033[1;31m连不上\033[0m\n'; warn "容器没监听或端口冲突" ;;
  502|503|504) printf '\033[1;31m%s\033[0m\n' "$CODE"; warn "网关没起或不在同网络，先 bash up.sh app" ;;
  *) printf '\033[1;33m%s\033[0m\n' "$CODE"; warn "有响应但非 200，查 auth 服务状态" ;;
esac

LANIP="$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || true)"
echo
cyan "跑起来了"
echo "  本机：    http://localhost:${PORT}"
[ -n "$LANIP" ] && echo "  手机同网：http://${LANIP}:${PORT}"
echo "  账号：    admin / 123456"
echo
echo "  日志：docker logs -f ${NAME}"
echo "  停掉：docker rm -f ${NAME}"
echo "  换页面：覆盖 dist/ 后重跑 bash admin-h5.sh"
